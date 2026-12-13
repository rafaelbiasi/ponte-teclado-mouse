package br.com.rafaelbiasi.kvm.windows;

import br.com.rafaelbiasi.kvm.adapter.ActiveLinkFile;
import br.com.rafaelbiasi.kvm.base.StoredData;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.Kernel32Util;
import com.sun.jna.platform.win32.Tlhelp32;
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

    /** Nome que o FlatLaf dá à biblioteca que extrai, na pasta {@link #FLATLAF_FOLDER}. */
    private static final Pattern FLATLAF = Pattern.compile("flatlaf-windows-[a-z0-9_]+-\\d+\\.dll");

    private static final String FLATLAF_FOLDER = "flatlaf.temp";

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
     * o encerramento, e as bibliotecas que o JNA e o FlatLaf extraíram na pasta temporária, presas
     * enquanto a aplicação roda (RF-148). O auxiliar não usa o JNA, para não extrair outra.
     */
    public static void eraseAfterExit(Path directory) throws IOException {
        String jna = System.getProperty("jnidispatch.path", "");
        start("iniciar", "apagar", pid(), directory.toString(), jna, loadedFlatLaf());
    }

    /**
     * A biblioteca que o FlatLaf extraiu para esta execução, entre as carregadas por ela; vazio se
     * não houver. O nome muda a cada execução, e o FlatLaf não o informa.
     */
    private static String loadedFlatLaf() {
        try {
            for (Tlhelp32.MODULEENTRY32W m :
                    Kernel32Util.getModules(Kernel32.INSTANCE.GetCurrentProcessId())) {
                Path file = Path.of(m.szExePath());
                if (extractedByFlatLaf(file)) {
                    return file.toString();
                }
            }
        } catch (RuntimeException e) {
            // Sem a lista, a biblioteca fica; o FlatLaf a apaga ao ser usado de novo.
        }
        return "";
    }

    static boolean extractedByFlatLaf(Path file) {
        Path folder = file.getParent();
        return FLATLAF.matcher(file.getFileName().toString()).matches()
                && folder != null
                && folder.getFileName().toString().equals(FLATLAF_FOLDER);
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
            erase(directory, args.length > 3 ? args[3] : "", args.length > 4 ? args[4] : "");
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
    private static void erase(Path directory, String jna, String flatLaf)
            throws InterruptedException {
        for (int i = 0; i < 20; i++) {
            boolean data = StoredData.erase(directory).isEmpty();
            boolean libraries = eraseExtracted(jna) & eraseFlatLaf(flatLaf);
            if (libraries && data) {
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

    /**
     * Apaga a biblioteca extraída pelo FlatLaf, a marca {@code .delete} que ele cria ao lado dela e
     * a pasta, se ficar vazia. Outra biblioteca nunca é apagada.
     */
    static boolean eraseFlatLaf(String flatLaf) {
        if (flatLaf.isEmpty() || !extractedByFlatLaf(Path.of(flatLaf))) {
            return true;
        }
        Path library = Path.of(flatLaf);
        try {
            Files.deleteIfExists(library);
            Files.deleteIfExists(library.resolveSibling(library.getFileName() + ".delete"));
        } catch (IOException e) {
            return false;
        }
        try {
            Files.deleteIfExists(library.getParent());
        } catch (DirectoryNotEmptyException e) {
            // Usada também por outros programas com o FlatLaf.
        } catch (IOException e) {
            return false;
        }
        return true;
    }
}
