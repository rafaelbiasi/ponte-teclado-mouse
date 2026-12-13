package br.com.rafaelbiasi.kvm.adapter;

import br.com.rafaelbiasi.kvm.EventLog;
import br.com.rafaelbiasi.kvm.core.MotionTimes;
import br.com.rafaelbiasi.kvm.core.RemoteSink;
import br.com.rafaelbiasi.kvm.core.Report;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Conexão com o adaptador. Uma única thread usa a porta; as demais apenas enfileiram e nunca
 * esperam por ela.
 */
public final class AdapterLink implements RemoteSink {
    public record Options(
            int address, int replyMillis, int healthMillis, int maxPending, int maxRelative) {}

    /** Chamado pela thread da conexão, depois de estabelecida, quando ela é perdida. */
    public interface FailureListener {
        void failed(AdapterLink link, String reason);
    }

    /**
     * Canal de dados com o programa do computador remoto (RF-116 a RF-122). Chamado só pela thread
     * da conexão; nenhum método pode esperar.
     */
    public interface DataChannel {
        /** Dados recebidos do computador remoto. */
        void received(byte[] data);

        /** Próximo bloco a enviar, ou {@code null}. */
        byte[] outgoing(long now);

        /** Com a outra ponta presente, a entrada é lida com frequência. */
        boolean active();

        /** O adaptador recusou o envio de dados; o canal deixa de ser usado nesta conexão. */
        void refused(String reason);

        /** A conexão com o adaptador terminou. */
        void closed();
    }

    private record Request(int command, byte[] data, CompletableFuture<byte[]> reply) {}

    /** Espera por soltura depois que uma delas falha; basta para ida e volta mesmo a 1200. */
    private static final int SHORT_RELEASE_MILLIS = 200;

    /** Intervalo de leitura do canal sem comandos a enviar, com e sem a outra ponta presente. */
    private static final int CHANNEL_POLL_MILLIS = 2;

    private static final int CHANNEL_IDLE_MILLIS = 100;

    /**
     * Com teclado e mouse em uso, o canal ainda envia um bloco a cada intervalo, para não parar
     * (RF-118).
     */
    private static final long CHANNEL_SHARE_NANOS = 50_000_000L;

    /**
     * Blocos do canal enviados sem esperar a resposta, sem teclado e mouse na fila: um no fio e
     * outro logo atrás, para que a porta não fique parada entre a resposta de um e o envio do
     * seguinte (Anexo A.9). Com teclado e mouse na fila, um só.
     */
    static final int CHANNEL_DEPTH = 2;

    private final Transport transport;
    private final Options options;
    private final List<Report> initial;
    private final EventLog log;
    private final FailureListener listener;
    private final Exchange exchange;

    /** Nulo se o canal não for usado. Só a thread da conexão o altera. */
    private volatile DataChannel channel;

    private long lastChannelSend;

    private final Object lock = new Object();

    /** Contém {@link Report} e {@link Request}. */
    private final ArrayDeque<Object> queue = new ArrayDeque<>();

    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private final CompletableFuture<Void> finished = new CompletableFuture<>();

    private volatile boolean healthy;
    private volatile boolean closing;
    private volatile long confirmed;
    private volatile int leds;
    private int relativeBacklog;

    // O que foi de fato enviado, para soltar tudo mesmo após uma falha (RF-74). Usado só pela
    // thread da conexão.
    private Report.Absolute lastAbsolute;
    private boolean mediaHeld;
    private boolean mediaWarned;

    // Intervalos entre movimentos com o mouse em uso contínuo (RF-133). Usados só pela thread da
    // conexão, exceto o resumo.
    private final MotionTimes motionTimes = new MotionTimes();
    private long lastMotionStart;
    private boolean motionWaiting;

    /**
     * Sem isso, o equipamento na porta pode ser outro e só recebe a consulta de situação (RF-11).
     */
    private boolean answered;

    public AdapterLink(
            Transport transport,
            Options options,
            List<Report> initial,
            EventLog log,
            FailureListener listener) {
        this(transport, options, initial, log, listener, null);
    }

    /** {@code channel} pode ser nulo. */
    public AdapterLink(
            Transport transport,
            Options options,
            List<Report> initial,
            EventLog log,
            FailureListener listener,
            DataChannel channel) {
        this.transport = transport;
        this.options = options;
        this.initial = initial;
        this.log = log;
        this.listener = listener;
        this.channel = channel;
        this.exchange =
                new Exchange(
                        transport,
                        options.address(),
                        options.replyMillis(),
                        info -> leds = info[2] & 7,
                        this::channelData);
    }

    private void channelData(byte[] data) {
        DataChannel c = channel;
        if (c != null) {
            c.received(data);
        }
    }

    public AdapterLink start() {
        Thread t = new Thread(this::run, "adaptador");
        t.setDaemon(true);
        t.setPriority(Thread.MAX_PRIORITY - 1);
        t.start();
        return this;
    }

    /** Concluído quando o adaptador, o USB e o estado neutro forem confirmados (RF-03). */
    public CompletableFuture<Void> ready() {
        return ready;
    }

    /** Concluído quando a porta for liberada. */
    public CompletableFuture<Void> finished() {
        return finished;
    }

    /** Pede o encerramento, com estado neutro, sem esperar por ele. */
    public void close() {
        healthy = false;
        closing = true;
        synchronized (lock) {
            lock.notifyAll();
        }
    }

    @Override
    public boolean healthy() {
        return healthy;
    }

    public long confirmed() {
        return confirmed;
    }

    @Override
    public int leds() {
        return leds;
    }

    public int pending() {
        synchronized (lock) {
            return queue.size();
        }
    }

    @Override
    public int relativeBacklog() {
        synchronized (lock) {
            return relativeBacklog;
        }
    }

    @Override
    public MotionTimes.Summary takeMotionTimes() {
        return motionTimes.take();
    }

    @Override
    public boolean send(List<? extends Report> reports) {
        synchronized (lock) {
            if (!healthy) {
                return false;
            }
            for (Report r : reports) {
                Report merged = queue.peekLast() instanceof Report last ? merge(last, r) : null;
                if (merged != null) {
                    relativeBacklog -= chunks(queue.removeLast());
                    queue.addLast(merged);
                    relativeBacklog += chunks(merged);
                } else {
                    queue.addLast(r);
                    relativeBacklog += chunks(r);
                }
            }
            lock.notifyAll();
            return true;
        }
    }

    /** Comando de configuração, executado em ordem com os demais. */
    public CompletableFuture<byte[]> request(int command, byte... data) {
        Request r = new Request(command, data, new CompletableFuture<>());
        synchronized (lock) {
            if (healthy) {
                queue.addLast(r);
                lock.notifyAll();
                return r.reply();
            }
        }
        r.reply()
                .completeExceptionally(
                        new AdapterException(
                                AdapterException.Cause.OTHER, Texts.get("link.unhealthy")));
        return r.reply();
    }

    /**
     * Reúne movimentos contínuos: vale a última posição absoluta e a soma dos deslocamentos. Passos
     * da roda no mesmo lugar e sentido também são somados. Nada mais é reunido (RF-41).
     */
    static Report merge(Report last, Report next) {
        if (last instanceof Report.Absolute(int x, int y, int buttons2, int wheel2, boolean motion2)
                && next instanceof Report.Absolute b
                && buttons2 == b.buttons()) {
            if (motion2 && b.motion()) {
                return b;
            }
            if (x == b.x() && y == b.y() && sameWheel(wheel2, b.wheel())) {
                return new Report.Absolute(x, y, buttons2, wheel2 + b.wheel(), false);
            }
        }
        if (last instanceof Report.Relative(int dx, int dy, int buttons, int wheel, boolean motion)
                && next
                        instanceof
                        Report.Relative(int dx1, int dy1, int buttons1, int wheel1, boolean motion1)
                && buttons == buttons1) {
            if (motion && motion1) {
                return new Report.Relative(dx + dx1, dy + dy1, buttons, 0, true);
            }
            if ((dx | dy | dx1 | dy1) == 0 && sameWheel(wheel, wheel1)) {
                return new Report.Relative(0, 0, buttons, wheel + wheel1, false);
            }
        }
        return null;
    }

    private static boolean sameWheel(int a, int b) {
        return a != 0 && b != 0 && a > 0 == b > 0;
    }

    private int chunks(Object item) {
        return item instanceof Report.Relative r
                ? Math.ceilDiv(Math.max(Math.abs(r.dx()), Math.abs(r.dy())), options.maxRelative())
                : 0;
    }

    /** Retira o próximo item; de deslocamentos e rodas grandes, somente uma parte. */
    private Object next() {
        Object item = queue.pollFirst();
        relativeBacklog -= chunks(item);
        if (item instanceof Report.Relative r) {
            int parts = Math.max(chunks(r), Math.ceilDiv(Math.abs(r.wheel()), 127));
            if (parts > 1) {
                int dx = r.dx() / parts;
                int dy = r.dy() / parts;
                int wheel = r.wheel() / parts;
                Report rest =
                        new Report.Relative(
                                r.dx() - dx,
                                r.dy() - dy,
                                r.buttons(),
                                r.wheel() - wheel,
                                r.motion());
                queue.addFirst(rest);
                relativeBacklog += chunks(rest);
                return new Report.Relative(dx, dy, r.buttons(), wheel, r.motion());
            }
        } else if (item instanceof Report.Absolute a && Math.abs(a.wheel()) > 127) {
            int wheel = Math.clamp(a.wheel(), -127, 127);
            queue.addFirst(
                    new Report.Absolute(a.x(), a.y(), a.buttons(), a.wheel() - wheel, false));
            return new Report.Absolute(a.x(), a.y(), a.buttons(), wheel, false);
        }
        return item;
    }

    private void run() {
        try {
            transport.open();
            transport.discardInput();
            checkHealth();
            for (Report r : initial) {
                transmit(r);
            }
            synchronized (lock) {
                healthy = !closing;
            }
            ready.complete(null);
            loop();
        } catch (Throwable e) {
            healthy = false;
            String reason =
                    e instanceof AdapterException ? e.getMessage() : Texts.get("link.error", e);
            if (!ready.completeExceptionally(e) && !closing) {
                listener.failed(this, reason);
            }
        } finally {
            healthy = false;
            discardQueue();
            if (answered) {
                releaseEverything();
            }
            DataChannel c = channel;
            channel = null;
            try {
                transport.close();
            } finally {
                if (c != null) {
                    c.closed();
                }
                finished.complete(null);
            }
        }
    }

    private void loop() throws Exception {
        long period = options.healthMillis() * 1_000_000L;
        long nextHealth = System.nanoTime() + period;
        while (!closing) {
            Object item;
            DataChannel c = channel;
            long limit =
                    c == null
                            ? Long.MAX_VALUE
                            : c.active() ? CHANNEL_POLL_MILLIS : CHANNEL_IDLE_MILLIS;
            synchronized (lock) {
                if (queue.size() > options.maxPending()) {
                    throw new AdapterException(
                            AdapterException.Cause.OTHER,
                            Texts.get("link.queueFull", options.maxPending()));
                }
                long wait = Math.min(limit, (nextHealth - System.nanoTime()) / 1_000_000);
                if (queue.isEmpty() && wait > 0 && !closing) {
                    lock.wait(wait);
                }
                item = next();
            }
            if (closing) {
                if (item instanceof Request r) {
                    r.reply().cancel(false);
                }
                return;
            }
            switch (item) {
                case Report r -> transmitTimed(r);
                case Request r -> execute(r);
                case null, default -> {}
            }
            if (c != null) {
                serviceChannel(c, item == null);
            }
            if (System.nanoTime() >= nextHealth) {
                checkHealth();
                nextHealth = System.nanoTime() + period;
            }
        }
    }

    /**
     * Lê o que chegou e envia blocos do canal, sem esperar cada resposta. Teclado e mouse vêm antes
     * (RF-118): com a fila ocupada, o canal só envia um bloco depois de um intervalo.
     */
    private void serviceChannel(DataChannel c, boolean idle) throws IOException {
        exchange.pump();
        if (refused(c)) {
            return;
        }
        long now = System.nanoTime();
        if (!idle && now - lastChannelSend < CHANNEL_SHARE_NANOS) {
            return;
        }
        int depth = idle ? CHANNEL_DEPTH : 1;
        while (exchange.posted() < depth) {
            byte[] segment = c.outgoing(now);
            if (segment == null) {
                return;
            }
            lastChannelSend = now;
            exchange.post(Ch9329.CHANNEL_SEND, segment);
            now = System.nanoTime();
        }
        if (idle && !exchange.awaitPosted()) {
            // Sem a resposta no prazo, o adaptador é conferido: calado, é falha como qualquer
            // outro comando sem resposta; senão, a resposta se perdeu e o canal reenvia o bloco.
            checkHealth();
        }
        refused(c);
    }

    /** O adaptador recusou um bloco: o canal deixa de ser usado nesta conexão (RF-121). */
    private boolean refused(DataChannel c) {
        AdapterException e = exchange.takePostRefusal();
        if (e == null) {
            return false;
        }
        channel = null;
        c.refused(e.getMessage());
        return true;
    }

    /**
     * Mede o intervalo desde o movimento anterior quando outro já esperava na fila ao fim dele: o
     * mouse estava em uso contínuo, e o intervalo inclui o que o adaptador fez entre os dois, como
     * o canal (RF-133).
     */
    private void transmitTimed(Report r) throws IOException {
        boolean motion =
                r instanceof Report.Absolute a && a.motion()
                        || r instanceof Report.Relative d && d.motion();
        if (!motion) {
            transmit(r);
            return;
        }
        long start = System.nanoTime();
        if (motionWaiting) {
            motionTimes.add(start - lastMotionStart);
        }
        transmit(r);
        lastMotionStart = start;
        synchronized (lock) {
            motionWaiting =
                    queue.stream()
                            .anyMatch(o ->
                                    o instanceof Report.Absolute a && a.motion()
                                            || o instanceof Report.Relative d && d.motion());
        }
    }

    private void transmit(Report r) throws IOException {
        // Anotado antes do envio: um comando sem resposta pode ter sido executado.
        switch (r) {
            case Report.Absolute a -> lastAbsolute = a;
            case Report.Relative ignored -> {}
            case Report.Media m -> mediaHeld = m.bits() != 0;
            case Report.Keyboard ignored -> {}
        }
        try {
            exchange.call(Ch9329.command(r), Ch9329.data(r));
            confirmed++;
        } catch (AdapterException e) {
            if (!(r instanceof Report.Media) || e.cause != AdapterException.Cause.REFUSED) {
                throw e;
            }
            mediaHeld = false;
            if (!mediaWarned) {
                mediaWarned = true;
                log.warn(Texts.get("link.noMedia"));
            }
        }
    }

    private void execute(Request r) throws IOException {
        try {
            r.reply().complete(exchange.call(r.command(), r.data()));
            confirmed++;
        } catch (AdapterException e) {
            r.reply().completeExceptionally(e);
            if (e.cause != AdapterException.Cause.REFUSED && r.command() != Ch9329.RESET) {
                throw e;
            }
        }
    }

    private void checkHealth() throws IOException {
        byte[] info = exchange.call(Ch9329.GET_INFO);
        answered = true;
        leds = info[2] & 7;
        if (info[1] != 1) {
            throw new AdapterException(AdapterException.Cause.NO_USB, Texts.get("link.noUsb"));
        }
    }

    private void discardQueue() {
        synchronized (lock) {
            for (Object o : queue) {
                if (o instanceof Request r) {
                    r.reply().cancel(false);
                }
            }
            queue.clear();
            relativeBacklog = 0;
        }
    }

    /**
     * Solta o que foi de fato pressionado, sem levar o ponteiro de volta à tela principal sem
     * necessidade. Cada soltura é tentada mesmo que outra não seja confirmada (RF-76).
     */
    private void releaseEverything() {
        List<Report> releases = new ArrayList<>(List.of(Report.Keyboard.NEUTRAL));
        if (mediaHeld) {
            releases.add(Report.Media.NEUTRAL);
        }
        if (lastAbsolute != null && lastAbsolute.buttons() != 0) {
            releases.add(new Report.Absolute(lastAbsolute.x(), lastAbsolute.y(), 0, 0, false));
        }
        releases.add(new Report.Relative(0, 0, 0, 0, false));
        int timeout = options.replyMillis();
        boolean released = true;
        for (Report r : releases) {
            try {
                exchange.release(Ch9329.command(r), timeout, Ch9329.data(r));
            } catch (IOException | RuntimeException e) {
                released = false;
                // Um adaptador mudo não deve atrasar a liberação da porta.
                timeout = Math.min(timeout, SHORT_RELEASE_MILLIS);
            }
        }
        if (!released && ready.isDone() && !ready.isCompletedExceptionally()) {
            log.warn(Texts.get("link.releaseUnconfirmed"));
        }
    }
}
