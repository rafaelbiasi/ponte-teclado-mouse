package br.com.rafaelbiasi.kvm.local;

import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.adapter.ActiveLinkFile;
import br.com.rafaelbiasi.kvm.adapter.ConnectionManager;
import br.com.rafaelbiasi.kvm.adapter.LocalChannel;
import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.base.LogFile;
import br.com.rafaelbiasi.kvm.base.StoredData;
import br.com.rafaelbiasi.kvm.base.Version;
import br.com.rafaelbiasi.kvm.channel.Pairing;
import br.com.rafaelbiasi.kvm.clipboard.ClipboardSync;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.Controller;
import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Point;
import br.com.rafaelbiasi.kvm.core.RemoteInfo;
import br.com.rafaelbiasi.kvm.core.Side;
import br.com.rafaelbiasi.kvm.files.FileTransfer;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import br.com.rafaelbiasi.kvm.ui.MainWindow;
import br.com.rafaelbiasi.kvm.windows.EdgeGlowWindow;
import br.com.rafaelbiasi.kvm.windows.Guard;
import br.com.rafaelbiasi.kvm.windows.JavaCommand;
import br.com.rafaelbiasi.kvm.windows.SingleInstance;
import br.com.rafaelbiasi.kvm.windows.SystemCursor;
import br.com.rafaelbiasi.kvm.windows.WindowsClipboard;
import br.com.rafaelbiasi.kvm.windows.WindowsInput;
import br.com.rafaelbiasi.kvm.windows.WindowsVault;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;

/** Reúne captura, regras, conexão e interface, e cuida do início e do encerramento. */
public final class Application {
    /** Arquivo da identidade do canal, na pasta de configurações (RF-143). */
    public static final String VAULT = "canal.chave";

    public final Settings settings;
    public final EventLog log = new EventLog();
    public final Controller controller;
    public final ConnectionManager connection;

    /** Copiar e colar com o computador remoto, pelo canal (RF-134). */
    public final ClipboardSync clipboard;

    /** Envio de arquivos com o computador remoto, pelo canal (RF-158). */
    public final FileTransfer files;

    private final Path directory;
    private final ActiveLinkFile marker;

    /** Cópia do registro em arquivo, se ativada (RF-147). */
    private final LogFile logFile;

    /** Identidade deste computador no canal e a do computador remoto pareado (RF-142). */
    private final Pairing pairing;

    private final WindowsInput input;
    private boolean exited;
    private volatile MainWindow window;
    private volatile boolean startWithWindows;
    private volatile LocalChannel channel;

    /** Apagar os dados deste computador ao encerrar (RF-148). */
    private volatile boolean erase;

    public Application(Path directory) {
        this.directory = directory;
        settings = new Settings(directory.resolve("configuracoes.properties"));
        // Antes de tudo, para que os avisos da inicialização também cheguem ao arquivo.
        logFile = new LogFile(directory, log);
        applyLogFile();
        log.info(Texts.get("app.version", Version.full()));
        marker = new ActiveLinkFile(directory);
        input = new WindowsInput(new SystemEvents());
        controller = new Controller(input, settings, log);
        clipboard = new ClipboardSync(settings, log, new WindowsClipboard(), false);
        files = new FileTransfer(settings, log, false);
        pairing = Pairing.load(new WindowsVault(directory.resolve(VAULT)), log::warn);
        input.bind(controller);
        EdgeGlowWindow glow = new EdgeGlowWindow(log::warn);
        controller.onGlow(
                new Controller.GlowDisplay() {
                    @Override
                    public void glow(Glow g, Glow.Look look) {
                        glow.show(g, look);
                    }

                    @Override
                    public void arrived(Side side, Box screen, Point at, int rgb) {
                        glow.arrival(side, screen, at, rgb);
                    }
                });
        connection =
                new ConnectionManager(
                        settings,
                        log,
                        controller,
                        new ConnectionManager.Capture() {
                            @Override
                            public void ensureRunning() throws IOException {
                                input.ensureRunning(settings.get(SettingDefs.CAPTURE_START));
                            }

                            @Override
                            public void post(Runnable task) {
                                input.post(task);
                            }
                        },
                        marker,
                        options -> window.chooseAdapter(options));
        controller.onFailure(reason -> connection.recover(reason, true));
        connection.useChannels(this::newChannel);
    }

    /** Canal com o programa do computador remoto da conexão atual; nulo se desligado. */
    public LocalChannel channel() {
        return settings.get(SettingDefs.CHANNEL_ENABLED) ? channel : null;
    }

    /** Chamado pela thread de conexão a cada nova conexão com o adaptador. */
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
                                input.post(() -> controller.channelChanged(ch, info));
                            }

                            @Override
                            public void position(
                                    LocalChannel ch, Point p, int placeId, boolean available) {
                                input.post(
                                        () -> controller.remotePosition(ch, p, placeId, available));
                            }
                        },
                        baud,
                        settings.get(SettingDefs.CHANNEL_BLOCK),
                        settings.get(SettingDefs.CHANNEL_ABSENCE) * 1_000_000_000L,
                        pairing,
                        clipboard,
                        files);
        channel = c;
        return c;
    }

    public void start() throws Exception {
        log.limit(settings.get(SettingDefs.LOG_SIZE));
        settings.warnings().forEach(log::warn);
        boolean unclean = marker.exists();
        if (unclean) {
            SystemCursor.restore();
            log.warn(Texts.get("app.unclean"));
        }
        input.ensureRunning(settings.get(SettingDefs.CAPTURE_START));
        Runtime.getRuntime().addShutdownHook(new Thread(this::cleanUp, "encerramento"));
        Executors.newSingleThreadScheduledExecutor(
                        r -> Thread.ofPlatform().daemon().name("vigia").unstarted(r))
                .scheduleAtFixedRate(this::watch, 100, 100, TimeUnit.MILLISECONDS);
        try {
            Guard.launch(directory);
        } catch (IOException e) {
            log.warn(Texts.get("app.guardFailed", e.getMessage()));
        }
        clipboard.start();
        files.start();
        startWithWindows = settings.get(SettingDefs.START_WITH_WINDOWS);
        settings.onChange(this::settingsChanged);
        SwingUtilities.invokeAndWait(() -> window = new MainWindow(this));
        if (settings.get(SettingDefs.JIGGLE_ON_START)) {
            control(() -> controller.jiggle(true)); // espera a conexão, se preciso (RF-169)
        }
        if (settings.get(SettingDefs.CONNECT_ON_START)) {
            connection.connect(connection.remembered());
        } else if (unclean && marker.release()) {
            log.info(Texts.get("app.remoteNeutral"));
        }
    }

    /** Executa na thread de captura. */
    public void control(Runnable task) {
        input.post(task);
    }

    private void settingsChanged() {
        input.post(controller::settingsChanged);
        log.limit(settings.get(SettingDefs.LOG_SIZE));
        applyLogFile();
        boolean wanted = settings.get(SettingDefs.START_WITH_WINDOWS);
        if (wanted != startWithWindows) {
            startWithWindows = wanted;
            try {
                JavaCommand.startWithWindows(Main.class, wanted);
            } catch (IOException e) {
                log.warn(Texts.get("app.startupFailed", e.getMessage()));
            }
        }
    }

    /** Detecta a captura sem reação durante o controle do computador remoto (RF-73). */
    private void watch() {
        try {
            long silence = input.pulse();
            if (controller.capturing() && silence > settings.get(SettingDefs.CAPTURE_STALL) * 1e9) {
                connection.fail(Texts.get("app.captureStalled"), false);
            }
        } catch (RuntimeException e) {
            log.warn(Texts.get("app.watchError", e));
        }
    }

    /** Encerra a aplicação; pode ser chamado de qualquer thread. */
    public void exit() {
        Thread.ofPlatform().name("saida").start(() -> System.exit(0));
    }

    /** Pasta das configurações e dos demais dados da aplicação. */
    public Path directory() {
        return directory;
    }

    /**
     * Encerra e apaga tudo o que a aplicação gravou neste computador (RF-148). Pode ser chamado de
     * qualquer thread.
     */
    public void eraseAndExit() {
        settings.stopSaving();
        erase = true;
        log.info(Texts.get("app.erasing"));
        exit();
    }

    /**
     * Devolve o controle, leva o computador remoto ao estado neutro, libera a porta e encerra
     * (RF-80). No fim da sessão, duas threads podem chegar aqui; a segunda espera a primeira
     * terminar.
     */
    private synchronized void cleanUp() {
        if (exited) {
            return;
        }
        exited = true;
        // Se a captura não reagir, o encerramento continua: os ganchos acabam com o processo.
        CountDownLatch released = new CountDownLatch(1);
        input.post(() -> {
            controller.detach(false);
            released.countDown();
        });
        try {
            if (!released.await(300, TimeUnit.MILLISECONDS)) {
                input.showCursor();
            }
        } catch (InterruptedException e) {
            input.showCursor();
        }
        connection.shutdown();
        input.stop();
        SingleInstance.release();
        logFile.close();
        if (erase) {
            eraseData(directory);
        }
    }

    /**
     * Depois de devolvido o controle e levado o computador remoto ao estado neutro (RF-80), apaga
     * os dados, o início com o Windows e, depois do fim do processo, a biblioteca extraída pelo JNA
     * (RF-148). Nos dois papéis.
     */
    public static void eraseData(Path directory) {
        try {
            JavaCommand.dontStartWithWindows();
        } catch (IOException e) {
            // Sem como avisar: a aplicação está encerrando.
        }
        try {
            Guard.eraseAfterExit(directory);
        } catch (IOException e) {
            // Os dados ainda são apagados abaixo; só a biblioteca do JNA fica.
        }
        StoredData.erase(directory);
    }

    private final class SystemEvents implements WindowsInput.Events {
        @Override
        public void captureFailed(String reason) {
            connection.fail(reason, false);
        }

        @Override
        public void suspending() {
            controller.detach(true);
            connection.suspend();
        }

        @Override
        public void resumed() {
            connection.resume();
        }

        @Override
        public void showRequested() {
            SwingUtilities.invokeLater(() -> {
                if (window != null) {
                    window.open();
                }
            });
        }

        @Override
        public void sessionEnding() {
            // Já na thread de captura: devolve o controle aqui e conclui antes que o Windows
            // encerre o processo.
            controller.detach(false);
            cleanUp();
        }
    }

    /** Aplica as configurações do registro em arquivo (RF-147). */
    private void applyLogFile() {
        logFile.configure(
                settings.get(SettingDefs.LOG_FILE),
                settings.get(SettingDefs.LOG_FILE_SIZE) * 1024L,
                settings.get(SettingDefs.LOG_FILE_KEEP));
    }
}
