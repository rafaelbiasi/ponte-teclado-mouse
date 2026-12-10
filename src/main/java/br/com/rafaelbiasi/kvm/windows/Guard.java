package br.com.rafaelbiasi.kvm.windows;

import br.com.rafaelbiasi.kvm.adapter.ActiveLinkFile;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Processo auxiliar que espera o fim da aplicação. Se ela for encerrada à força, mostra o ponteiro
 * local e tenta levar o computador remoto ao estado neutro (RF-82).
 */
public final class Guard {
    private Guard() {}

    /**
     * Inicia o processo por um intermediário que termina em seguida. Assim, se a aplicação for
     * finalizada, o auxiliar ainda restaura o ponteiro e solta as teclas, e então termina.
     */
    public static void launch(Path directory) throws IOException {
        start("iniciar", String.valueOf(ProcessHandle.current().pid()), directory.toString());
    }

    private static void start(String... arguments) throws IOException {
        List<String> command =
                new ArrayList<>(
                        JavaCommand.of(
                                Guard.class,
                                "-Xmx24m",
                                "-XX:+UseSerialGC",
                                "-XX:TieredStopAtLevel=1",
                                "-XX:ReservedCodeCacheSize=16m"));
        command.addAll(List.of(arguments));
        new ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
                .getOutputStream()
                .close();
    }

    public static void main(String[] args) throws Exception {
        if (args[0].equals("iniciar")) {
            start("vigiar", args[1], args[2]);
            return;
        }
        ProcessHandle.of(Long.parseLong(args[1])).ifPresent(p -> p.onExit().join());
        ActiveLinkFile marker = new ActiveLinkFile(Path.of(args[2]));
        if (!marker.exists()) {
            return; // encerramento normal
        }
        SystemCursor.restore();
        for (int i = 0; i < 5 && marker.exists() && !marker.release(); i++) {
            Thread.sleep(500);
        }
    }
}
