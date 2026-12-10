package br.com.rafaelbiasi.kvm.remote;

import br.com.rafaelbiasi.kvm.EventLog;
import br.com.rafaelbiasi.kvm.config.Settings;
import java.io.IOException;

/**
 * A aplicação no papel de computador remoto (EV-01 e EV-02). Não captura teclado e mouse, não usa
 * portas seriais e roda como usuário comum.
 */
public final class RemoteApplication {
    public final EventLog log = new EventLog();
    public final Settings settings;
    public final RemoteAgent agent;
    private final Runnable restart;

    /** {@code restart} reabre a aplicação, que passa a usar o papel memorizado. */
    public RemoteApplication(
            Settings settings,
            RemoteAgent.Port port,
            RemoteAgent.Desktop desktop,
            Runnable restart) {
        this.settings = settings;
        this.restart = restart;
        agent =
                new RemoteAgent(
                        port,
                        desktop,
                        log,
                        settings.get(Settings.CHANNEL_ABSENCE) * 1_000_000_000L);
    }

    public void start() {
        log.limit(settings.get(Settings.LOG_SIZE));
        settings.warnings().forEach(log::warn);
        log.info("Papel: computador remoto. Teclado e mouse deste computador não são capturados.");
        agent.start();
        Runtime.getRuntime().addShutdownHook(new Thread(agent::stop, "encerramento"));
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
}
