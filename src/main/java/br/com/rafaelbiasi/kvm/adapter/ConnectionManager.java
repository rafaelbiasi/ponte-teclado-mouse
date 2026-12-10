package br.com.rafaelbiasi.kvm.adapter;

import br.com.rafaelbiasi.kvm.EventLog;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.core.ButtonMode;
import br.com.rafaelbiasi.kvm.core.Controller;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/**
 * Conexão, busca, reconexão e velocidade do adaptador (seções 4.1 a 4.4). As operações rodam em uma
 * única thread própria; os métodos públicos não esperam por elas, salvo {@link #shutdown}.
 */
public final class ConnectionManager {
    public enum Phase {
        IDLE,
        CONNECTING,
        SEARCHING,
        CONNECTED,
        RECONNECTING,
        CONFIGURING
    }

    public record Parameters(String port, int baud, int address) {}

    /** Acesso à thread de captura. */
    public interface Capture {
        /** Garante a captura em funcionamento, reiniciando-a se preciso (RF-17). */
        void ensureRunning() throws IOException;

        void post(Runnable task);
    }

    /** Cada pedido do usuário invalida os anteriores. */
    private static final class Token {
        volatile boolean cancelled;
    }

    private final Settings settings;
    private final EventLog log;
    private final Controller controller;
    private final Capture capture;
    private final ActiveLinkFile marker;
    private final Function<List<String>, Integer> chooser;
    private final Supplier<List<String>> ports;
    private final BiFunction<String, Integer, Transport> transports;
    private final ScheduledExecutorService executor =
            Executors.newSingleThreadScheduledExecutor(
                    r -> Thread.ofPlatform().daemon().name("conexao").unstarted(r));

    /** Parâmetros em uso ou em tentativa; só são memorizados depois do sucesso (RF-02). */
    private volatile Parameters target;

    private Parameters known;
    private volatile Token token = new Token();
    private volatile Phase phase = Phase.IDLE;
    private volatile String progress = "";
    private volatile AdapterLink link;
    private volatile boolean shutdown;
    private List<String> searchedPorts = List.of();
    private List<String> triedPorts = List.of();

    /** O último pedido do usuário foi desconectar. */
    private volatile boolean stopped;

    private String lastReason = "";
    private boolean resumeAfterSuspend;

    /** Cria o canal de cada conexão, conforme a velocidade; pode devolver nulo. */
    private volatile IntFunction<AdapterLink.DataChannel> channels = baud -> null;

    /**
     * {@code chooser} apresenta os adaptadores encontrados e devolve o índice escolhido, ou nulo.
     */
    public ConnectionManager(
            Settings settings,
            EventLog log,
            Controller controller,
            Capture capture,
            ActiveLinkFile marker,
            Function<List<String>, Integer> chooser) {
        this(
                settings,
                log,
                controller,
                capture,
                marker,
                chooser,
                SerialTransport::available,
                SerialTransport::new);
    }

    /** Permite simular as portas nos testes. */
    ConnectionManager(
            Settings settings,
            EventLog log,
            Controller controller,
            Capture capture,
            ActiveLinkFile marker,
            Function<List<String>, Integer> chooser,
            Supplier<List<String>> ports,
            BiFunction<String, Integer, Transport> transports) {
        this.ports = ports;
        this.transports = transports;
        this.settings = settings;
        this.log = log;
        this.controller = controller;
        this.capture = capture;
        this.marker = marker;
        this.chooser = chooser;
        known = remembered();
        target = known;
        settings.onChange(() -> {
            if (link == null) {
                adoptSettings();
            }
        });
    }

    /** Canal com o programa do computador remoto, criado a cada conexão (seção 4.18). */
    public void useChannels(IntFunction<AdapterLink.DataChannel> factory) {
        channels = factory;
    }

    public Phase phase() {
        return phase;
    }

    public String progress() {
        return progress;
    }

    public AdapterLink link() {
        return link;
    }

    // ---------------------------------------------------------------- pedidos

    /** Parâmetros da última conexão bem-sucedida ou definidos nas configurações. */
    public Parameters remembered() {
        return new Parameters(
                settings.get(Settings.PORT),
                settings.get(Settings.BAUD),
                settings.get(Settings.ADDRESS));
    }

    /** Parâmetros alterados nas configurações valem na próxima conexão (RF-84). */
    private synchronized void adoptSettings() {
        Parameters now = remembered();
        if (!now.equals(known)) {
            known = now;
            target = now;
        }
    }

    public Parameters target() {
        return target;
    }

    public void connect(Parameters parameters) {
        Token t = request(false);
        target = parameters;
        phase = Phase.CONNECTING;
        submit(() -> attempt(t, false));
    }

    public void locate(Parameters parameters) {
        Token t = request(false);
        target = parameters;
        phase = Phase.SEARCHING;
        submit(() -> {
            lastReason = "";
            if (!t.cancelled && prepare()) {
                search(t);
            }
        });
    }

    public void disconnect() {
        request(true);
        submit(() -> {
            boolean active = link != null;
            closeLink(() -> controller.detach(false));
            phase = Phase.IDLE;
            progress = "";
            log.info(active ? "Desconectado." : "Conexão cancelada.");
        });
    }

    /**
     * Suspensão do computador: libera a porta e lembra se deve reconectar (RF-68). Espera até um
     * segundo pelo estado neutro, pois o Windows pode suspender assim que o aviso for respondido.
     */
    public void suspend() {
        boolean wanted = phase != Phase.IDLE;
        renew();
        AdapterLink l = link;
        if (l != null) {
            l.close();
            try {
                l.finished().get(1, TimeUnit.SECONDS);
            } catch (Exception e) {
                log.warn("O adaptador não confirmou o estado neutro antes da suspensão.");
            }
        }
        submit(() -> {
            resumeAfterSuspend |= wanted;
            closeLink(() -> controller.detach(true));
            phase = Phase.IDLE;
            progress = "";
            log.info("Computador em suspensão; porta liberada.");
        });
    }

    public void resume() {
        submit(() -> {
            if (resumeAfterSuspend) {
                resumeAfterSuspend = false;
                log.info("Computador retomado.");
                if (settings.get(Settings.AUTO_RECONNECT)) {
                    lastReason = "";
                    attempt(renew(), true);
                }
            }
        });
    }

    /**
     * Perda da conexão em uso ou da captura. Devolve o controle antes de qualquer outra coisa.
     * Somente falhas de captura não são recuperadas automaticamente (RF-17).
     */
    public void fail(String reason, boolean recoverable) {
        controller.fail(reason);
        recover(reason, recoverable);
    }

    /** Continuação de uma falha que a própria regra de controle já sinalizou. */
    public void recover(String reason, boolean recoverable) {
        Token t = renew();
        submit(() -> {
            if (recoverable && stopped) {
                // A conexão caiu enquanto o usuário desconectava: prevalece o pedido dele (RF-07).
                closeLink(() -> controller.detach(false));
                phase = Phase.IDLE;
                progress = "";
                return;
            }
            closeLink(controller::afterFailure);
            lastReason = reason;
            if (recoverable) {
                scheduleRetry(t);
            } else {
                phase = Phase.IDLE;
                progress = "Use Conectar para reiniciar a captura.";
            }
        });
    }

    /**
     * Devolve o controle e encerra, esperando pelo adaptador no máximo o tempo configurado (RF-80).
     */
    public void shutdown() {
        shutdown = true;
        renew();
        AdapterLink l = link;
        if (l != null) {
            l.close();
            try {
                l.finished().get(settings.get(Settings.EXIT_TIMEOUT), TimeUnit.SECONDS);
                marker.clear();
            } catch (Exception e) {
                log.warn("O adaptador não confirmou o encerramento a tempo.");
            }
        }
        executor.shutdownNow();
    }

    // ---------------------------------------------------------------- conexão

    private synchronized Token request(boolean stop) {
        stopped = stop;
        return renew();
    }

    private synchronized Token renew() {
        token.cancelled = true;
        return token = new Token();
    }

    private void submit(Runnable task) {
        if (!shutdown) {
            executor.execute(guarded(task));
        }
    }

    private Runnable guarded(Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                log.failure("Erro inesperado na conexão: " + e);
                phase = Phase.IDLE;
            }
        };
    }

    /** Falso se a captura não puder funcionar; nesse caso não há novas tentativas (RF-17). */
    private boolean prepare() {
        closeLink(null);
        triedPorts = ports.get();
        try {
            capture.ensureRunning();
            return true;
        } catch (IOException e) {
            fail(e.getMessage(), false);
            return false;
        }
    }

    private void attempt(Token t, boolean automatic) {
        if (t.cancelled) {
            return;
        }
        if (automatic && !settings.get(Settings.ADAPTER_SEEN) && ports.get().equals(triedPorts)) {
            scheduleRetry(t); // a porta pode ser de outro equipamento (RF-109)
            return;
        }
        if (!automatic) {
            lastReason = "";
        }
        phase = automatic ? Phase.RECONNECTING : Phase.CONNECTING;
        Parameters p = target;
        progress = "Conectando a " + p.port() + "…";
        if (!prepare()) {
            return;
        }
        try {
            open(t, p);
        } catch (AdapterException e) {
            boolean changed = !ports.get().equals(searchedPorts);
            if (!t.cancelled
                    && e.cause == AdapterException.Cause.NO_RESPONSE
                    && settings.get(Settings.AUTO_LOCATE)
                    && (!automatic || changed)) {
                search(t);
            } else {
                failed(t, e);
            }
        } catch (IOException e) {
            failed(t, e);
        }
    }

    private void open(Token t, Parameters p) throws IOException {
        AdapterLink.Options options =
                new AdapterLink.Options(
                        p.address(),
                        settings.get(Settings.REPLY_TIMEOUT),
                        settings.get(Settings.HEALTH_INTERVAL),
                        settings.get(Settings.MAX_PENDING),
                        settings.get(Settings.MAX_RELATIVE));
        AdapterLink l =
                new AdapterLink(
                                transports.apply(p.port(), p.baud()),
                                options,
                                Controller.initialReports(settings),
                                log,
                                this::linkFailed,
                                channels.apply(p.baud()))
                        .start();
        long deadline =
                System.nanoTime()
                        + TimeUnit.SECONDS.toNanos(settings.get(Settings.CONNECT_TIMEOUT));
        while (true) {
            try {
                l.ready().get(50, TimeUnit.MILLISECONDS);
                break;
            } catch (TimeoutException e) {
                if (t.cancelled || System.nanoTime() > deadline) {
                    l.close();
                    throw new AdapterException(
                            AdapterException.Cause.NO_RESPONSE,
                            "A tentativa de conexão a " + p.port() + " passou do tempo limite.");
                }
            } catch (ExecutionException e) {
                await(l);
                throw e.getCause() instanceof AdapterException a
                        ? a
                        : new AdapterException(
                                AdapterException.Cause.OTHER,
                                "Erro na comunicação: " + e.getCause());
            } catch (InterruptedException e) {
                l.close();
                throw new AdapterException(AdapterException.Cause.OTHER, "Conexão interrompida.");
            }
        }
        if (t.cancelled) {
            l.close();
            await(l);
            return;
        }
        boolean several =
                !settings.get(Settings.SCREENS).single()
                        && settings.get(Settings.ABSOLUTE_REACH) == Settings.Reach.PRIMARY;
        boolean absoluteButtons =
                settings.get(Settings.BUTTON_MODE) == ButtonMode.ABSOLUTE
                        || settings.get(Settings.BUTTON_MODE) == ButtonMode.AUTO && !several;
        try {
            marker.write(p.port(), p.baud(), p.address(), absoluteButtons);
        } catch (IOException e) {
            log.warn("Não foi possível gravar o arquivo de recuperação: " + e.getMessage());
        }
        link = l;
        target = p;
        lastReason = "";
        phase = Phase.CONNECTED;
        progress = "";
        log.info(
                "Conectado a "
                        + p.port()
                        + ", velocidade "
                        + p.baud()
                        + ". Estado neutro confirmado.");
        synchronized (this) {
            known = p;
        }
        save(p);
        capture.post(() -> {
            if (link == l) {
                controller.attach(l);
            }
        });
        if (!l.healthy() && !t.cancelled) {
            linkFailed(l, "A conexão foi perdida logo após ser estabelecida.");
        }
    }

    private void save(Parameters p) {
        if (!p.equals(remembered()) || !settings.get(Settings.ADAPTER_SEEN)) {
            store(
                    Map.of(
                            Settings.PORT,
                            p.port(),
                            Settings.BAUD,
                            p.baud(),
                            Settings.ADDRESS,
                            p.address(),
                            Settings.ADAPTER_SEEN,
                            true));
        }
    }

    private void store(Map<Setting<?>, ?> changes) {
        try {
            settings.update(changes);
        } catch (IOException e) {
            log.warn("Não foi possível gravar as configurações: " + e.getMessage());
        }
    }

    /** Chamado pela thread da conexão perdida. */
    private void linkFailed(AdapterLink l, String reason) {
        if (link == l || link == null) {
            fail(reason, true);
        }
    }

    private void failed(Token t, IOException e) {
        if (t.cancelled) {
            return;
        }
        if (e instanceof AdapterException a
                && !settings.get(Settings.ADAPTER_SEEN)
                && (a.cause == AdapterException.Cause.NO_USB
                        || a.cause == AdapterException.Cause.REFUSED)) {
            store(Map.of(Settings.ADAPTER_SEEN, true)); // não conectou, mas respondeu
        }
        // A mesma causa não é registrada a cada nova tentativa.
        if (!e.getMessage().equals(lastReason)) {
            lastReason = e.getMessage();
            controller.fail(lastReason);
            capture.post(controller::afterFailure);
        }
        scheduleRetry(t);
    }

    private void scheduleRetry(Token t) {
        if (t.cancelled || shutdown) {
            return;
        }
        if (!settings.get(Settings.AUTO_RECONNECT)) {
            phase = Phase.IDLE;
            progress = "";
            return;
        }
        int seconds = settings.get(Settings.RECONNECT_SECONDS);
        phase = Phase.RECONNECTING;
        progress =
                settings.get(Settings.ADAPTER_SEEN)
                        ? "Nova tentativa a cada " + seconds + " s."
                        : "Ligue o adaptador ou use Conectar.";
        executor.schedule(guarded(() -> attempt(t, true)), seconds, TimeUnit.SECONDS);
    }

    /** Encerra a conexão atual; {@code task} roda antes, na thread de captura. */
    private void closeLink(Runnable task) {
        AdapterLink l = link;
        if (task != null) {
            CompletableFuture<Void> done = new CompletableFuture<>();
            capture.post(() -> {
                try {
                    task.run();
                } finally {
                    done.complete(null);
                }
            });
            try {
                done.get(1, TimeUnit.SECONDS);
            } catch (Exception e) {
                // A captura não reagiu; o encerramento da conexão não depende dela.
            }
        }
        link = null;
        adoptSettings();
        if (l != null) {
            l.close();
            if (await(l)) {
                marker.clear();
            }
        }
    }

    private boolean await(AdapterLink l) {
        try {
            l.finished().get(3, TimeUnit.SECONDS);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- busca

    private void search(Token t) {
        phase = Phase.SEARCHING;
        searchedPorts = ports.get();
        Parameters wanted = target;
        log.info("Procurando o adaptador nas portas disponíveis.");
        List<AdapterFinder.Found> found =
                AdapterFinder.search(wanted, settings, () -> t.cancelled, s -> progress = s);
        progress = "";
        if (t.cancelled) {
            return;
        }
        try {
            if (found.isEmpty()) {
                throw new AdapterException(
                        AdapterException.Cause.NO_RESPONSE, "Nenhum adaptador foi encontrado.");
            }
            AdapterFinder.Found chosen = found.getFirst();
            if (found.size() > 1) {
                progress = "Escolha um dos adaptadores encontrados.";
                Integer index = chooser.apply(found.stream().map(Object::toString).toList());
                progress = "";
                if (t.cancelled) {
                    return;
                }
                if (index == null) {
                    phase = Phase.IDLE;
                    capture.post(() -> controller.detach(false));
                    log.info("Nenhum adaptador foi escolhido.");
                    return;
                }
                chosen = found.get(index);
            }
            log.info("Adaptador encontrado em " + chosen + ".");
            if (chosen.baud() != wanted.baud()) {
                log.warn(
                        "O adaptador estava na velocidade "
                                + chosen.baud()
                                + ", e não em "
                                + wanted.baud()
                                + ".");
            }
            open(t, new Parameters(chosen.port(), chosen.baud(), wanted.address()));
        } catch (IOException e) {
            failed(t, e);
        }
    }

    // ---------------------------------------------------------------- velocidade do adaptador

    /** Consulta a velocidade gravada no adaptador. */
    public CompletableFuture<Integer> readBaud() {
        AdapterLink l = link;
        return l == null
                ? CompletableFuture.failedFuture(new IOException("Não há conexão."))
                : l.request(Ch9329.GET_CONFIG).thenApply(Ch9329::baudOf);
    }

    /** Altera a velocidade gravada, reinicia o adaptador e reconecta (RF-19 e RF-20). */
    public void changeBaud(int baud, Consumer<String> result) {
        submit(() -> {
            AdapterLink l = link;
            if (l == null || !l.healthy() || controller.capturing()) {
                result.accept("A alteração exige conexão saudável e controle local.");
                return;
            }
            Token t = token;
            int previous = target.baud();
            phase = Phase.CONFIGURING;
            progress = "Gravando a velocidade " + baud + "…";
            try {
                byte[] config = l.request(Ch9329.GET_CONFIG).get(3, TimeUnit.SECONDS);
                l.request(Ch9329.SET_CONFIG, Ch9329.withBaud(config, baud))
                        .get(3, TimeUnit.SECONDS);
            } catch (Exception e) {
                Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
                if (!t.cancelled) {
                    phase = Phase.CONNECTED;
                    progress = "";
                }
                String message =
                        "A velocidade não foi alterada. "
                                + (cause instanceof AdapterException
                                        ? cause.getMessage()
                                        : "A conexão foi interrompida ou o adaptador não respondeu a tempo.");
                log.warn(message);
                result.accept(message);
                return;
            }
            try {
                l.request(Ch9329.RESET).get(2, TimeUnit.SECONDS);
            } catch (Exception e) {
                // O adaptador pode reiniciar antes de responder.
            }
            // Encerrada já, para que o silêncio durante o reinício não seja tratado como falha.
            l.close();
            Token next = renew();
            closeLink(() -> controller.detach(true));
            phase = Phase.CONFIGURING;
            String message;
            if (reopen(next, baud, 12)) {
                message = "Adaptador reconectado na velocidade " + baud + ".";
            } else if (reopen(next, previous, 6)) {
                message =
                        "A velocidade "
                                + baud
                                + " não funcionou. Reconectado na anterior, "
                                + previous
                                + ".";
            } else if (!next.cancelled) {
                search(next);
                message =
                        link != null
                                ? "Adaptador reencontrado na velocidade " + target.baud() + "."
                                : "O adaptador não foi reencontrado após a alteração.";
            } else {
                message = "Alteração interrompida; confira a velocidade do adaptador.";
            }
            log.info(message);
            result.accept(message);
        });
    }

    /** Insiste enquanto o adaptador reinicia e o computador remoto volta a reconhecê-lo. */
    private boolean reopen(Token t, int baud, int seconds) {
        progress = "Reconectando na velocidade " + baud + "…";
        long start = System.nanoTime();
        boolean answered = false;
        while (!t.cancelled) {
            try {
                Thread.sleep(500);
                open(t, new Parameters(target.port(), baud, target.address()));
                return link != null;
            } catch (AdapterException e) {
                answered |= e.cause == AdapterException.Cause.NO_USB;
            } catch (IOException e) {
                // Nova tentativa até o limite.
            } catch (InterruptedException e) {
                return false;
            }
            long elapsed = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start);
            if (elapsed >= seconds || !answered && elapsed >= 5) {
                return false;
            }
        }
        return false;
    }
}
