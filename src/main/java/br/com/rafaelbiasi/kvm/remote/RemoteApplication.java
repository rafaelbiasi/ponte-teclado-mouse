package br.com.rafaelbiasi.kvm.remote;

import br.com.rafaelbiasi.kvm.EventLog;
import br.com.rafaelbiasi.kvm.LogFile;
import br.com.rafaelbiasi.kvm.Version;
import br.com.rafaelbiasi.kvm.channel.Pairing;
import br.com.rafaelbiasi.kvm.clipboard.ClipboardSync;
import br.com.rafaelbiasi.kvm.config.Settings;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * A aplicação no papel de computador remoto (RF-110 e RF-111). Não captura teclado e mouse, não usa
 * portas seriais e roda como usuário comum.
 */
public final class RemoteApplication {
    public final EventLog log = new EventLog();
    public final Settings settings;
    public final RemoteAgent agent;

    /** Copiar e colar com o computador local, pelo canal (RF-134). */
    public final ClipboardSync clipboard;

    private final Runnable restart;
    private final Path directory;

    /** Apaga os dados deste computador, recebendo a pasta (RF-148). */
    private final Consumer<Path> eraser;

    /** Apagar os dados ao encerrar (RF-148). */
    private volatile boolean erase;

    /** Cópia do registro em arquivo, se ativada (RF-147). */
    private final LogFile logFile;

    /**
     * {@code directory}: pasta das configurações, onde fica o registro em arquivo. {@code vault}:
     * onde fica a identidade deste computador no canal (RF-143). {@code restart} reabre a
     * aplicação, que passa a usar o papel memorizado. {@code eraser} apaga, no encerramento, tudo o
     * que a aplicação gravou neste computador, se pedido (RF-148).
     */
    public RemoteApplication(
            Path directory,
            Settings settings,
            RemoteAgent.Port port,
            RemoteAgent.Desktop desktop,
            ClipboardSync.SystemClipboard systemClipboard,
            Pairing.Vault vault,
            Runnable restart,
            Consumer<Path> eraser) {
        this.directory = directory;
        this.settings = settings;
        this.restart = restart;
        this.eraser = eraser;
        // Antes de tudo, para que os avisos da inicialização também cheguem ao arquivo.
        logFile = new LogFile(directory, log);
        logFile.apply(settings);
        log.info("Versão " + Version.FULL + ".");
        clipboard = new ClipboardSync(settings, log, systemClipboard);
        agent =
                new RemoteAgent(
                        port,
                        desktop,
                        log,
                        settings.get(Settings.CHANNEL_ABSENCE) * 1_000_000_000L,
                        Pairing.load(vault, log::warn),
                        clipboard);
    }

    public void start() {
        log.limit(settings.get(Settings.LOG_SIZE));
        settings.warnings().forEach(log::warn);
        log.info("Papel: computador remoto. Teclado e mouse deste computador não são capturados.");
        clipboard.start();
        agent.start();
        Runtime.getRuntime().addShutdownHook(new Thread(this::stop, "encerramento"));
    }

    private void stop() {
        agent.stop();
        logFile.close();
        if (erase) {
            eraser.accept(directory);
        }
    }

    /** Passa ao papel de computador local e reabre a aplicação. */
    public void becomeLocal() {
        try {
            settings.set(Settings.ROLE, Settings.Role.LOCAL);
        } catch (IOException e) {
            log.warn("O papel não pôde ser gravado: " + e.getMessage());
            return;
        }
        agent.stop();
        restart.run();
    }

    public void exit() {
        Thread.ofPlatform().name("saida").start(() -> System.exit(0));
    }

    /** Pasta das configurações e dos demais dados da aplicação. */
    public Path directory() {
        return directory;
    }

    /** Encerra e apaga tudo o que a aplicação gravou neste computador (RF-148). */
    public void eraseAndExit() {
        settings.stopSaving();
        erase = true;
        log.info("Os dados da aplicação neste computador serão apagados no encerramento.");
        exit();
    }
}
