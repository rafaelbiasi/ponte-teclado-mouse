package br.com.rafaelbiasi.kvm;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Dependências entre os pacotes do código principal (seção Estrutura do AGENTS.md). Cada pacote só
 * usa os das camadas abaixo dele. Na mesma camada, só dois pares usam um ao outro: {@code core} e
 * {@code config}, porque as configurações guardam tipos do {@code core}; e {@code ui}, {@code
 * local} e a raiz, porque as janelas recebem a {@code Application}, que as cria e usa o {@code
 * Main}, e o {@code Main} a inicia. Conta qualquer menção a outro pacote, inclusive em nomes
 * completos e em {@code {@link}}.
 */
class ArchitectureTest {
    private static final Path SOURCES = Path.of("src/main/java");
    private static final String ROOT = "br.com.rafaelbiasi.kvm";

    /** Camada de cada pacote; a raiz, que liga as partes, fica na mais alta, com as janelas. */
    private static final Map<String, Integer> LAYERS =
            Map.ofEntries(
                    Map.entry("i18n", 0),
                    Map.entry("base", 1),
                    Map.entry("core", 2),
                    Map.entry("config", 2),
                    Map.entry("channel", 3),
                    Map.entry("clipboard", 4),
                    Map.entry("files", 4),
                    Map.entry("adapter", 5),
                    Map.entry("remote", 6),
                    Map.entry("windows", 7),
                    Map.entry("ui", 8),
                    Map.entry("local", 8),
                    Map.entry("", 8));

    /** Na mesma camada, os únicos pares que podem usar um ao outro. */
    private static final Set<Set<String>> SAME_LAYER =
            Set.of(
                    Set.of("core", "config"),
                    Set.of("ui", "local"),
                    Set.of("local", ""),
                    Set.of("ui", ""));

    /** Bibliotecas e onde podem ser usadas; fora destas, nenhuma. */
    private static final Map<String, Set<String>> LIBRARIES =
            Map.of(
                    // JNA: o Windows, e a lista das portas seriais, lida no registro.
                    "com.sun.jna", Set.of("windows", "adapter"),
                    "com.fazecast", Set.of("adapter"),
                    "javax.swing", Set.of("ui", "windows", "local", ""),
                    "java.awt", Set.of("ui", "windows", "local", ""),
                    "com.formdev", Set.of("ui"),
                    // A aplicação não usa a rede.
                    "java.net", Set.of());

    private static final Pattern PACKAGE = Pattern.compile("(?m)^package ([\\w.]+);");

    /** Um tipo de outro pacote; sem o grupo, um tipo da raiz. */
    private static final Pattern MENTION =
            Pattern.compile("\\b" + Pattern.quote(ROOT) + "\\.(?:([a-z][a-z0-9]*)\\.)?[A-Z*]");

    private static final Pattern IMPORT = Pattern.compile("(?m)^import (?:static )?([\\w.]+)");

    private record Source(Path path, String pkg, String text) {}

    private static List<Source> sources;

    @BeforeAll
    static void read() throws IOException {
        sources = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String text = Files.readString(p, StandardCharsets.UTF_8);
                Matcher m = PACKAGE.matcher(text);
                assertTrue(m.find(), "sem package: " + p);
                String full = m.group(1);
                String pkg = full.equals(ROOT) ? "" : full.substring(ROOT.length() + 1);
                sources.add(new Source(p, pkg, text.substring(m.end())));
            }
        }
        assertFalse(sources.isEmpty(), "nenhum arquivo em " + SOURCES.toAbsolutePath());
    }

    /** O pacote de primeiro nível abaixo da raiz; vazio na própria raiz. */
    private static String top(String pkg) {
        int dot = pkg.indexOf('.');
        return dot < 0 ? pkg : pkg.substring(0, dot);
    }

    @Test
    void everyPackageHasALayer() {
        Set<String> missing = new TreeSet<>();
        for (Source s : sources) {
            if (!LAYERS.containsKey(top(s.pkg()))) {
                missing.add(s.pkg());
            }
        }
        assertEquals(Set.of(), missing, "inclua os pacotes novos em LAYERS");
    }

    @Test
    void packagesOnlyUseTheLayersBelow() {
        List<String> wrong = new ArrayList<>();
        for (Source s : sources) {
            String from = top(s.pkg());
            Matcher m = MENTION.matcher(s.text());
            Set<String> used = new TreeSet<>();
            while (m.find()) {
                used.add(m.group(1) == null ? "" : m.group(1));
            }
            used.remove(from);
            for (String to : used) {
                Integer a = LAYERS.get(from);
                Integer b = LAYERS.get(to);
                boolean allowed =
                        a != null && b != null && (b < a || SAME_LAYER.contains(Set.of(from, to)));
                if (!allowed) {
                    wrong.add(SOURCES.relativize(s.path()) + " usa " + to);
                }
            }
        }
        assertEquals(List.of(), wrong);
    }

    @Test
    void librariesStayWhereTheyBelong() { // core sem Windows nem porta serial; sem rede
        List<String> wrong = new ArrayList<>();
        for (Source s : sources) {
            Matcher m = IMPORT.matcher(s.text());
            while (m.find()) {
                String name = m.group(1);
                for (var lib : LIBRARIES.entrySet()) {
                    if ((name + ".").startsWith(lib.getKey() + ".")
                            && !lib.getValue().contains(top(s.pkg()))) {
                        wrong.add(SOURCES.relativize(s.path()) + " usa " + name);
                    }
                }
            }
        }
        assertEquals(List.of(), wrong);
    }
}
