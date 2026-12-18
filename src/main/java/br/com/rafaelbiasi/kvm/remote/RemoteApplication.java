package br.com.rafaelbiasi.kvm.remote;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.base.LogFile;
import br.com.rafaelbiasi.kvm.base.Version;
import br.com.rafaelbiasi.kvm.channel.Pairing;
import br.com.rafaelbiasi.kvm.clipboard.ClipboardSync;
import br.com.rafaelbiasi.kvm.config.Role;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.files.FileTransfer;
import br.com.rafaelbiasi.kvm.i18n.Texts;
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

    /** Envio de arquivos com o computador local, pelo canal (RF-158). */
    public final FileTransfer files;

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
        applyLogFile();
        log.info(Texts.get("app.version", Version.full()));
        clipboard = new ClipboardSync(settings, log, systemClipboard, true);
        files = new FileTransfer(settings, log, true);
        agent =
                new RemoteAgent(
                        port,
                        desktop,
                        log,
                        settings.get(SettingDefs.CHANNEL_ABSENCE) * 1_000_000_000L,
                        Pairing.load(vault, log::warn),
                        clipboard,
                        files);
    }

    public void start() {
        log.limit(settings.get(SettingDefs.LOG_SIZE));
        settings.warnings().forEach(log::warn);
        log.info(Texts.get("remoteApp.role"));
        clipboard.start();
        files.start();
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
            settings.set(SettingDefs.ROLE, Role.LOCAL);
        } catch (IOException e) {
            log.warn(Texts.get("remoteApp.roleNotSaved", e.getMessage()));
            return;
        }
        reopen();
    }

    /** Reabre a aplicação, que passa a usar o papel e o idioma memorizados (RF-149). */
    public void reopen() {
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
        log.info(Texts.get("app.erasing"));
        exit();
    }

    /** Aplica as configurações do registro em arquivo (RF-147). */
    private void applyLogFile() {
        logFile.configure(
                settings.get(SettingDefs.LOG_FILE),
                settings.get(SettingDefs.LOG_FILE_SIZE) * 1024L,
                settings.get(SettingDefs.LOG_FILE_KEEP));
    }
}
