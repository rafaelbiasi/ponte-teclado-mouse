package br.com.rafaelbiasi.kvm.loopback;

import static org.junit.jupiter.api.Assertions.fail;

import br.com.rafaelbiasi.kvm.adapter.ActiveLinkFile;
import br.com.rafaelbiasi.kvm.adapter.AdapterLink;
import br.com.rafaelbiasi.kvm.adapter.ConnectionManager;
import br.com.rafaelbiasi.kvm.adapter.LocalChannel;
import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.clipboard.ClipboardSync;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.core.ControlState;
import br.com.rafaelbiasi.kvm.core.Controller;
import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Point;
import br.com.rafaelbiasi.kvm.core.RemoteInfo;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import br.com.rafaelbiasi.kvm.core.Side;
import br.com.rafaelbiasi.kvm.files.FileTransfer;
import br.com.rafaelbiasi.kvm.remote.RemoteAgent;
import br.com.rafaelbiasi.kvm.windows.WindowsHidPort;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Uma montagem completa para um teste em laço: as regras, a conexão e o canal da aplicação, com a
 * porta real, e, do outro lado do cabo, o programa do computador remoto, com o HID real e o {@link
 * VirtualRemote}. Só o que o usuário faria no computador local é simulado ({@link LocalSide}). As
 * regras rodam em uma thread de captura própria, como na aplicação.
 */
final class Rig implements AutoCloseable {
    private static final long MILLI = 1_000_000L;

    final Loop loop;
    final Settings settings = new Settings(null);
    final EventLog log = new EventLog();
    final LocalSide local = new LocalSide();
    final Controller controller;
    final ConnectionManager connection;
    final VirtualRemote remote;
    final List<Glow> localGlows = Collections.synchronizedList(new ArrayList<>());

    // Programa do computador remoto, se o canal for usado.
    final Settings remoteSettings = new Settings(null);
    final EventLog remoteLog = new EventLog();
    final FakeClipboard localClipboard = new FakeClipboard();
    final FakeClipboard remoteClipboard = new FakeClipboard();
    final ClipboardSync localSync;
    final ClipboardSync remoteSync;
    final RemoteAgent agent;

    // Envio de arquivos, permitido nos dois sentidos no computador local, cada lado com a sua
    // pasta.
    final Path localFolder;
    final Path remoteFolder;
    final FileTransfer localFiles;
    final FileTransfer remoteFiles;

    private final ExecutorService capture =
            Executors.newSingleThreadExecutor(
                    r -> Thread.ofPlatform().daemon().name("captura").unstarted(r));
    private final ScheduledExecutorService watch =
            Executors.newSingleThreadScheduledExecutor(
                    r -> Thread.ofPlatform().daemon().name("vigia").unstarted(r));
    private volatile LocalChannel channel;

    /**
     * {@code screens}: telas do computador remoto, informadas pelo programa dele ou, sem o canal,
     * configuradas. {@code changes}: pares de configuração e valor, para os dois lados.
     */
    Rig(Loop loop, boolean withChannel, ScreenLayout screens, Object... changes) throws Exception {
        this.loop = loop;
        set(settings, SettingDefs.PORT, loop.port);
        set(settings, SettingDefs.BAUD, loop.baud);
        set(settings, SettingDefs.ADDRESS, loop.address);
        set(settings, SettingDefs.AUTO_LOCATE, false); // nenhuma outra porta é aberta
        set(settings, SettingDefs.ADAPTER_SEEN, true);
        set(settings, SettingDefs.RECONNECT_SECONDS, 1);
        set(settings, SettingDefs.CHANNEL_ENABLED, withChannel);
        set(settings, SettingDefs.SCREENS, screens);
        set(settings, SettingDefs.CLIPBOARD_TO_REMOTE, true);
        set(settings, SettingDefs.CLIPBOARD_FROM_REMOTE, true);
        for (int i = 0; i < changes.length; i += 2) {
            set(settings, changes[i], changes[i + 1]);
            set(remoteSettings, changes[i], changes[i + 1]);
        }
        localFolder = Files.createDirectories(loop.directory.resolve("recebidos-local"));
        remoteFolder = Files.createDirectories(loop.directory.resolve("recebidos-remoto"));
        set(settings, SettingDefs.FILES_TO_REMOTE, true);
        set(settings, SettingDefs.FILES_FROM_REMOTE, true);
        set(settings, SettingDefs.FILES_FOLDER, localFolder.toString());
        set(remoteSettings, SettingDefs.FILES_FOLDER, remoteFolder.toString());
        remote = new VirtualRemote(screens);
        loop.remote = remote;
        local.setLocks(Shield.locks()); // as travas do computador remoto são as deste
        controller = new Controller(local, settings, log);
        call(() -> {
            local.bind(controller);
            return null;
        });
        controller.onGlow((g, look) -> localGlows.add(g));
        connection =
                loop.plug.manager(
                        settings,
                        log,
                        controller,
                        new ConnectionManager.Capture() {
                            @Override
                            public void ensureRunning() {}

                            @Override
                            public void post(Runnable task) {
                                Rig.this.post(task);
                            }
                        },
                        new ActiveLinkFile(loop.directory));
        controller.onFailure(reason -> connection.recover(reason, true));
        localSync = new ClipboardSync(settings, log, localClipboard, false);
        localFiles = new FileTransfer(settings, log, false);
        connection.useChannels(this::newChannel);
        if (withChannel) {
            localSync.start();
            localFiles.start();
            remoteSync =
                    new ClipboardSync(remoteSettings, remoteLog, remoteClipboard, true).start();
            remoteFiles = new FileTransfer(remoteSettings, remoteLog, true).start();
            agent =
                    new RemoteAgent(
                                    new WindowsHidPort(),
                                    remote,
                                    remoteLog,
                                    settings.get(SettingDefs.CHANNEL_ABSENCE) * 1_000_000_000L,
                                    loop.remotePairing,
                                    remoteSync,
                                    remoteFiles)
                            .start();
        } else {
            remoteSync = null;
            remoteFiles = null;
            agent = null;
        }
        watch.scheduleAtFixedRate(() -> post(controller::tick), 100, 100, TimeUnit.MILLISECONDS);
    }

    @SuppressWarnings("unchecked")
    static void set(Settings s, Object setting, Object value) {
        try {
            s.set((Setting<Object>) setting, value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Como a aplicação: um canal novo a cada conexão com o adaptador. */
    private LocalChannel newChannel(int baud) {
        if (!settings.get(SettingDefs.CHANNEL_ENABLED)) {
            channel = null;
            return null;
        }
        LocalChannel c =
                new LocalChannel(
                        log,
                        new LocalChannel.Listener() {
                            @Override
                            public void changed(LocalChannel ch, RemoteInfo info) {
                                post(() -> controller.channelChanged(ch, info));
                            }

                            @Override
                            public void position(
                                    LocalChannel ch, Point p, int placeId, boolean available) {
                                post(() -> controller.remotePosition(ch, p, placeId, available));
                            }
                        },
                        baud,
                        settings.get(SettingDefs.CHANNEL_BLOCK),
                        settings.get(SettingDefs.CHANNEL_ABSENCE) * 1_000_000_000L,
                        loop.localPairing,
                        localSync,
                        localFiles);
        channel = c;
        return c;
    }

    LocalChannel channel() {
        return channel;
    }

    AdapterLink link() {
        return connection.link();
    }

    // ---------------------------------------------------------------- threads

    void post(Runnable task) {
        capture.execute(task);
    }

    /** Executa na thread de captura e espera o resultado. */
    <T> T call(Callable<T> task) throws Exception {
        loop.shield.check();
        Future<T> f = capture.submit(task);
        try {
            return f.get(2, TimeUnit.SECONDS);
        } finally {
            loop.shield.check();
        }
    }

    /** Espera a condição, conferindo o cancelamento. */
    void await(BooleanSupplier condition, long millis, String what) throws InterruptedException {
        long end = System.nanoTime() + millis * MILLI;
        while (!condition.getAsBoolean()) {
            loop.shield.check();
            if (System.nanoTime() > end) {
                fail("Sem " + what + " em " + millis + " ms.\n" + logs());
            }
            Thread.sleep(5);
        }
    }

    String logs() {
        return "--- registro local ---\n"
                + log.text()
                + (agent == null ? "" : "--- registro remoto ---\n" + remoteLog.text());
    }

    // ---------------------------------------------------------------- passos

    /** Conecta e espera os portais armados (CA-01). */
    void connect() throws Exception {
        connection.connect(connection.remembered());
        await(
                () ->
                        connection.phase() == ConnectionManager.Phase.CONNECTED
                                && controller.state() == ControlState.LOCAL
                                && controller.armed(),
                8_000,
                "conexão com os portais armados");
        // As travas do computador remoto são as deste; o adaptador informa as luzes dele.
        int leds = link().leds();
        call(() -> {
            local.setLocks(leds);
            return null;
        });
        // O estado neutro da conexão não entra no que os testes conferem.
        drain();
        loop.shield.clearKeys();
        loop.shield.clearMouse();
    }

    /** Espera o canal conectado, confirmando o pareamento se ele for pedido. */
    void awaitChannel() throws Exception {
        long end = System.nanoTime() + 15_000 * MILLI;
        while (true) {
            loop.shield.check();
            LocalChannel c = channel;
            if (c != null
                    && c.status() == LocalChannel.Status.CONNECTED
                    && agent.state() == RemoteAgent.State.CONNECTED
                    && controller.remoteInfo() != null) {
                return;
            }
            if (c != null && c.pairingRequest() != null && agent.pairingRequest() != null) {
                c.confirmPairing(c.pairingRequest().code(), true);
                agent.confirmPairing(agent.pairingRequest().code(), true);
            }
            if (System.nanoTime() > end) {
                fail("O canal não conectou.\n" + logs());
            }
            Thread.sleep(20);
        }
    }

    /** Espera o envio ao adaptador e a chegada dos últimos eventos. */
    Point drain() throws Exception {
        await(
                () -> {
                    AdapterLink l = link();
                    return l != null && l.pending() == 0 && l.relativeBacklog() == 0;
                },
                5_000,
                "fila do adaptador vazia");
        return remote.settle(60, 2_000);
    }

    /** Movimento do mouse local, em passos. */
    void move(int dx, int dy, int steps) throws Exception {
        for (int i = 0; i < steps; i++) {
            call(() -> local.move(dx, dy));
        }
    }

    /**
     * Passo dos movimentos até as bordas. Curto, porque o excesso continua do outro lado (CA-76).
     */
    static final int STEP = 5;

    /** Vai ao computador remoto pelo meio da borda do lado configurado. */
    void cross() throws Exception {
        Side side = settings.get(SettingDefs.SIDE);
        call(() -> {
            local.place(LocalSide.MONITOR.center());
            return null;
        });
        for (int i = 0; i < 1_000 && !controller.capturing(); i++) {
            call(() -> local.move(side.dx * STEP, side.dy * STEP));
        }
        if (!controller.capturing()) {
            fail("Não atravessou para o computador remoto.\n" + logs());
        }
    }

    /** Volta pela borda de retorno do computador remoto. */
    void comeBack() throws Exception {
        Side side = settings.get(SettingDefs.SIDE);
        Side back = side.opposite();
        // A volta só se arma depois de o ponteiro se afastar da borda de retorno (READY_DISTANCE).
        int away = settings.get(SettingDefs.READY_DISTANCE) / STEP + 2;
        for (int i = 0; i < away && controller.capturing(); i++) {
            call(() -> local.move(side.dx * STEP, side.dy * STEP));
        }
        for (int i = 0; i < 2_000 && controller.capturing(); i++) {
            call(() -> local.move(back.dx * STEP, back.dy * STEP));
        }
        if (controller.capturing()) {
            AdapterLink l = link();
            fail(
                    String.format(
                            "Não voltou ao computador local. Posição calculada %s, real %s,"
                                    + " posição real em uso %s, fila %s, relativos %s, canal %s%n%s",
                            controller.pointer().position(),
                            remote.position(),
                            controller.pointer().tracking(),
                            l == null ? "-" : l.pending(),
                            l == null ? "-" : l.relativeBacklog(),
                            channel() == null ? "-" : channel().status(),
                            logs()));
        }
    }

    /** Tecla física do computador local, durante o controle do remoto. */
    void tap(int vk, int scan, boolean extended) throws Exception {
        call(() -> local.key(vk, scan, extended, true));
        call(() -> local.key(vk, scan, extended, false));
    }

    @Override
    public void close() {
        watch.shutdownNow();
        if (agent != null) {
            agent.stop();
        }
        localSync.stop();
        localFiles.stop();
        if (remoteSync != null) {
            remoteSync.stop();
            remoteFiles.stop();
        }
        connection.shutdown();
        capture.shutdownNow();
        if (loop.remote == remote) {
            loop.remote = null;
        }
    }
}
