package br.com.rafaelbiasi.kvm;

import br.com.rafaelbiasi.kvm.adapter.LocalProbe;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.remote.RemoteApplication;
import br.com.rafaelbiasi.kvm.remote.RemoteProbe;
import br.com.rafaelbiasi.kvm.ui.RemoteWindow;
import br.com.rafaelbiasi.kvm.windows.JavaCommand;
import br.com.rafaelbiasi.kvm.windows.SingleInstance;
import br.com.rafaelbiasi.kvm.windows.WindowsClipboard;
import br.com.rafaelbiasi.kvm.windows.WindowsHidPort;
import br.com.rafaelbiasi.kvm.windows.WindowsRemoteDesktop;
import br.com.rafaelbiasi.kvm.windows.WindowsVault;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Ponto de entrada da Ponte de Teclado e Mouse. O mesmo arquivo serve aos dois computadores; o
 * papel é memorizado e pode ser escolhido por {@code --papel=local} ou {@code --papel=remoto}
 * (RF-110).
 */
public final class Main {
    public static final String TITLE = "Ponte de Teclado e Mouse";
    private static final String USAGE =
            """
            Opções:
              --papel=local | --papel=remoto   escolhe e memoriza o papel deste computador
              --versao                         mostra a versão e encerra
              --teste-canal[=segundos]         testa o canal do adaptador, no papel memorizado, e mostra o resultado
              --porta=COM3 --velocidade=9600   no teste do computador local, em vez dos parâmetros memorizados\
            """;

    private Main() {}

    public static void main(String[] args) throws Exception {
        if (java.util.List.of(args).contains("--versao")) {
            System.out.println(TITLE + " " + Version.FULL);
            return;
        }
        Map<String, String> options = new HashMap<>();
        for (String a : args) {
            if (!a.startsWith("--")) {
                usage("Opção desconhecida: " + a);
            }
            int eq = a.indexOf('=');
            options.put(
                    eq < 0 ? a.substring(2) : a.substring(2, eq),
                    eq < 0 ? "" : a.substring(eq + 1));
        }
        String home = System.getProperty("kvm.home");
        Path directory =
                (home != null
                                ? Path.of(home)
                                : Path.of(System.getenv("APPDATA"), "PonteTecladoMouse"))
                        .toAbsolutePath();
        Settings settings = new Settings(directory.resolve("configuracoes.properties"));
        String role = options.remove("papel");
        if (role != null) {
            settings.set(
                    Settings.ROLE,
                    (Settings.Role)
                            switch (role) {
                                case "local" -> Settings.Role.LOCAL;
                                case "remoto" -> Settings.Role.REMOTE;
                                default -> usage("Papel inválido: " + role + ".");
                            });
        }
        if (options.containsKey("teste-canal")) {
            System.exit(probe(settings, options) ? 0 : 1);
        }
        boolean restarted = options.remove("reinicio") != null;
        options.keySet().removeAll(java.util.List.of("porta", "velocidade"));
        if (!options.isEmpty()) {
            usage("Opção desconhecida: --" + options.keySet().iterator().next());
        }

        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            // A aparência padrão do Java também serve.
        }
        if (!acquire(restarted)) {
            if (!SingleInstance.showExisting()) {
                message(
                        "A aplicação já está em execução, possivelmente por outro usuário deste computador.",
                        JOptionPane.INFORMATION_MESSAGE);
            }
            System.exit(0);
        }
        try {
            if (settings.get(Settings.ROLE) == Settings.Role.REMOTE) {
                RemoteApplication app =
                        new RemoteApplication(
                                directory,
                                settings,
                                new WindowsHidPort(),
                                new WindowsRemoteDesktop(),
                                new WindowsClipboard(),
                                new WindowsVault(directory.resolve(Application.VAULT)),
                                Main::restart,
                                Application::eraseData);
                app.start();
                SwingUtilities.invokeAndWait(
                        () -> new RemoteWindow(app, settings.get(Settings.START_MINIMIZED)));
            } else {
                new Application(directory).start();
            }
        } catch (Exception e) {
            message(
                    e.getMessage() == null ? e.toString() : e.getMessage(),
                    JOptionPane.ERROR_MESSAGE);
            System.exit(1);
        }
    }

    /** Ao reabrir, a execução anterior ainda pode estar terminando. */
    private static boolean acquire(boolean restarted) throws InterruptedException {
        for (int i = 0; i < (restarted ? 100 : 1); i++) {
            if (SingleInstance.acquire()) {
                return true;
            }
            Thread.sleep(100);
        }
        return false;
    }

    /**
     * Reabre a aplicação, que passa a usar o papel memorizado. Pode ser chamado de qualquer thread.
     */
    public static void restart() {
        Thread.ofPlatform()
                .name("reinicio")
                .start(() -> {
                    try {
                        JavaCommand.launch(Main.class, "--reinicio");
                    } catch (IOException e) {
                        // Sem a nova execução, a atual continua aberta.
                        return;
                    }
                    System.exit(0);
                });
    }

    /** Teste do canal (RF-132), no console. */
    private static boolean probe(Settings settings, Map<String, String> options) {
        int seconds = 20;
        String text = options.get("teste-canal");
        try {
            if (!text.isEmpty()) {
                seconds = Math.clamp(Integer.parseInt(text), 1, 3600);
            }
            if (settings.get(Settings.ROLE) == Settings.Role.REMOTE) {
                return RemoteProbe.run(new WindowsHidPort(), seconds, System.out);
            }
            String port =
                    options.containsKey("porta")
                            ? Settings.PORT.parse(options.get("porta"))
                            : settings.get(Settings.PORT);
            int baud =
                    options.containsKey("velocidade")
                            ? Settings.BAUD.parse(options.get("velocidade"))
                            : settings.get(Settings.BAUD);
            return LocalProbe.run(port, baud, settings.get(Settings.ADDRESS), seconds, System.out);
        } catch (IllegalArgumentException e) {
            System.out.println(e.getMessage() == null ? "Valor inválido." : e.getMessage());
            System.out.println(USAGE);
            return false;
        }
    }

    private static <T> T usage(String problem) {
        System.err.println(problem);
        System.err.println(USAGE);
        System.exit(2);
        return null;
    }

    private static void message(String text, int type) throws Exception {
        SwingUtilities.invokeAndWait(() -> JOptionPane.showMessageDialog(null, text, TITLE, type));
    }
}
