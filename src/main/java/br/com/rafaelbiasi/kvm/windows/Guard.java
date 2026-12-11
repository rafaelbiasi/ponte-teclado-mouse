package br.com.rafaelbiasi.kvm.windows;

import br.com.rafaelbiasi.kvm.StoredData;
import br.com.rafaelbiasi.kvm.adapter.ActiveLinkFile;
import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Processo auxiliar que espera o fim da aplicação. Se ela for encerrada à força, mostra o ponteiro
 * local e tenta levar o computador remoto ao estado neutro (RF-82). Também apaga, depois do
 * encerramento, o que a aplicação não consegue apagar enquanto roda (RF-148).
 */
public final class Guard {
    /** Nome que o JNA dá à biblioteca que extrai na pasta temporária. */
    private static final Pattern EXTRACTED = Pattern.compile("jna\\d+\\.dll");

    private Guard() {}

    /**
     * Inicia o processo por um intermediário que termina em seguida. Assim, se a aplicação for
     * finalizada, o auxiliar ainda restaura o ponteiro e solta as teclas, e então termina.
     */
    public static void launch(Path directory) throws IOException {
        start("iniciar", "vigiar", pid(), directory.toString());
    }

    /**
     * Ao fim desta execução, apaga de novo os dados da pasta, caso algo tenha sido gravado durante
     * o encerramento, e a biblioteca que o JNA extraiu na pasta temporária, presa enquanto a
     * aplicação roda (RF-148). O auxiliar não usa o JNA, para não extrair outra.
     */
    public static void eraseAfterExit(Path directory) throws IOException {
        String jna = System.getProperty("jnidispatch.path", "");
        start("iniciar", "apagar", pid(), directory.toString(), jna);
    }

    private static String pid() {
        return String.valueOf(ProcessHandle.current().pid());
    }

    private static void start(String... arguments) throws IOException {
        List<String> command =
                new ArrayList<>(
                        JavaCommand.of(
                                Guard.class,
                                "-Xmx24m",
                                "-XX:+UseSerialGC",
                                "-XX:TieredStopAtLevel=1",
                                "-XX:ReservedCodeCacheSize=16m",
                                "-XX:-UsePerfData"));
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
            start(List.of(args).subList(1, args.length).toArray(String[]::new));
            return;
        }
        ProcessHandle.of(Long.parseLong(args[1])).ifPresent(p -> p.onExit().join());
        Path directory = Path.of(args[2]);
        if (args[0].equals("apagar")) {
            erase(directory, args.length > 3 ? args[3] : "");
            return;
        }
        ActiveLinkFile marker = new ActiveLinkFile(directory);
        if (!marker.exists()) {
            return; // encerramento normal
        }
        SystemCursor.restore();
        for (int i = 0; i < 5 && marker.exists() && !marker.release(); i++) {
            Thread.sleep(500);
        }
    }

    /** Tenta por alguns segundos: o Windows pode demorar a liberar os arquivos. */
    private static void erase(Path directory, String jna) throws InterruptedException {
        for (int i = 0; i < 20; i++) {
            boolean data = StoredData.erase(directory).isEmpty();
            if (eraseExtracted(jna) && data) {
                return;
            }
            Thread.sleep(250);
        }
    }

    /**
     * Apaga a biblioteca extraída e a marca {@code .x} que o JNA cria ao lado dela. Uma biblioteca
     * que não foi extraída por ele, instalada no sistema, nunca é apagada.
     */
    static boolean eraseExtracted(String jna) {
        if (jna.isEmpty()) {
            return true;
        }
        Path library = Path.of(jna);
        if (!EXTRACTED.matcher(library.getFileName().toString()).matches()) {
            return true;
        }
        try {
            Files.deleteIfExists(library);
            Files.deleteIfExists(library.resolveSibling(library.getFileName() + ".x"));
        } catch (IOException e) {
            return false;
        }
        Path folder = library.getParent();
        if (folder != null && folder.getFileName().toString().startsWith("jna-")) {
            try {
                Files.deleteIfExists(folder);
            } catch (DirectoryNotEmptyException e) {
                // Usada também por outros programas.
            } catch (IOException e) {
                return false;
            }
        }
        return true;
    }
}
