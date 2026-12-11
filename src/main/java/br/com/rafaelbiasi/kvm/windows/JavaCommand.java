package br.com.rafaelbiasi.kvm.windows;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** Comando que executa esta mesma aplicação, e seu registro para iniciar com o Windows (RF-79). */
public final class JavaCommand {
    private static final String RUN = "Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    private static final String NAME = "PonteTecladoMouse";

    private JavaCommand() {}

    static List<String> of(Class<?> main, String... options) {
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        Path javaw = bin.resolve("javaw.exe");
        List<String> command = new ArrayList<>();
        command.add((Files.exists(javaw) ? javaw : bin.resolve("java.exe")).toString());
        command.add("--enable-native-access=ALL-UNNAMED");
        command.addAll(List.of(options));
        command.add("-cp");
        command.add(
                Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                        .map(p -> Path.of(p).toAbsolutePath().toString())
                        .collect(Collectors.joining(File.pathSeparator)));
        command.add(main.getName());
        return command;
    }

    /** {@code home}: pasta de configurações em uso, se não for a padrão. */
    static String startCommand(Class<?> main, String home) {
        // Ao entrar no Windows, a pasta atual é outra: o caminho precisa ser completo.
        String[] options =
                home == null
                        ? new String[0]
                        : new String[] {"-Dkvm.home=" + Path.of(home).toAbsolutePath()};
        return of(main, options).stream()
                .map(s -> s.contains(" ") ? '"' + s + '"' : s)
                .collect(Collectors.joining(" "));
    }

    /**
     * Inicia outra execução desta aplicação, com a mesma pasta de configurações e os argumentos
     * indicados.
     */
    public static void launch(Class<?> main, String... arguments) throws IOException {
        String home = System.getProperty("kvm.home");
        List<String> command =
                new ArrayList<>(
                        home == null
                                ? of(main)
                                : of(main, "-Dkvm.home=" + Path.of(home).toAbsolutePath()));
        command.addAll(List.of(arguments));
        new ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
                .getOutputStream()
                .close();
    }

    public static void startWithWindows(Class<?> main, boolean on) throws IOException {
        if (!on) {
            dontStartWithWindows();
            return;
        }
        try {
            String command = startCommand(main, System.getProperty("kvm.home"));
            if (command.length() > 260) {
                throw new IOException(
                        "o comando é longo demais; execute a aplicação pelo arquivo .jar, "
                                + "em uma pasta de caminho mais curto");
            }
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, RUN, NAME, command);
        } catch (RuntimeException e) {
            throw new IOException("o registro do Windows recusou a alteração", e);
        }
    }

    /** Retira o início com o Windows, se houver, em qualquer papel (RF-79 e RF-148). */
    public static void dontStartWithWindows() throws IOException {
        try {
            if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN, NAME)) {
                Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, RUN, NAME);
            }
        } catch (RuntimeException e) {
            throw new IOException("o registro do Windows recusou a alteração", e);
        }
    }
}
