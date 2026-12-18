package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.Main;
import br.com.rafaelbiasi.kvm.base.Version;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Theme;
import br.com.rafaelbiasi.kvm.i18n.Language;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Textos que as imagens de {@code docs/imagens/<idioma>} mostram, sem abrir nenhuma janela: o
 * título, as configurações de cada aba e os textos que o código das janelas usa, no idioma das
 * imagens. O gerador ({@link DocumentationImages}) os grava em {@link #FILE} junto com as imagens,
 * e {@code DocumentationImagesCurrentTest} avisa quando eles mudam sem as imagens.
 *
 * <p>Só o que vem do código entra aqui: o registro, os monitores e as portas, que dependem do
 * computador e do momento, ficam de fora.
 */
final class DocumentationTexts {
    static final String FILE = "textos.txt";

    /** Idiomas das imagens: o do LEIAME e o do README (RF-149). */
    static final List<Language> LANGUAGES = List.of(Language.PT_BR, Language.EN_US);

    /** Janelas cujos textos aparecem nas imagens. */
    private static final List<String> SOURCES =
            List.of(
                    "MainWindow",
                    "RemoteWindow",
                    "SettingsDialog",
                    "LayoutEditor",
                    "TransfersPanel",
                    "FolderField");

    private static final Path SOURCE_DIR = Path.of("src/main/java/br/com/rafaelbiasi/kvm/ui");

    private static final String HEADER =
            """
            # Textos mostrados nas imagens desta pasta, gravados junto com elas pelo gerador:
            #   ./mvnw test -Dtest=DocumentationImages -Dkvm.capturas=true
            # Se o código passar a mostrar outros, os testes avisam que as imagens estão desatualizadas.
            """;

    private DocumentationTexts() {}

    /** Pasta das imagens de um idioma, como {@code docs/imagens/pt-BR}. */
    static Path folder(Path images, Language language) {
        return images.resolve(language.locale().toLanguageTag());
    }

    /** Os textos no idioma; depois, volta ao idioma que estava em uso. */
    static List<String> current(Language language) throws IOException {
        Language before = Texts.language();
        Texts.use(language);
        try {
            return current();
        } finally {
            Texts.use(before);
        }
    }

    private static List<String> current() throws IOException {
        List<String> out = new ArrayList<>();
        out.add("Título: " + Main.title() + " " + Version.number());
        String group = null;
        for (Setting<?> s : SettingDefs.ALL) {
            if (!s.group().equals(group)) {
                group = s.group();
                out.add("");
                out.add("[Configurações: " + group + "]");
            }
            if (s.kind != Setting.Kind.SCREENS) {
                out.add(s.label());
            }
        }
        for (String name : SOURCES) {
            out.add("");
            out.add("[" + name + "]");
            for (String literal : literals(Files.readString(SOURCE_DIR.resolve(name + ".java")))) {
                // Uma chave aparece como o texto no idioma, uma linha por linha do texto.
                String text = Texts.has(literal) ? Texts.get(literal) : literal;
                out.addAll(text.lines().map(String::strip).filter(l -> !l.isEmpty()).toList());
            }
        }
        // A galeria mostra cada tema pelo nome e pelas cores (RF-157).
        out.add("");
        out.add("[Temas]");
        for (Theme t : Theme.values()) {
            if (Palette.of(t) != null) {
                Palette p = Palette.of(t);
                out.add(
                        t.label()
                                + ": "
                                + Stream.of(
                                                p.background(),
                                                p.surface(),
                                                p.foreground(),
                                                p.muted(),
                                                p.accent(),
                                                p.ok(),
                                                p.info(),
                                                p.warning(),
                                                p.error(),
                                                p.idle())
                                        .map(c -> String.format("%06X", c.getRGB() & 0xFFFFFF))
                                        .collect(Collectors.joining(" ")));
            }
        }
        return out;
    }

    /** Textos entre aspas, na ordem e sem repetição, fora dos comentários. */
    static List<String> literals(String source) {
        Set<String> found = new LinkedHashSet<>();
        for (String line : source.split("\\R")) {
            String code = line.strip();
            if (code.startsWith("//")
                    || code.startsWith("*")
                    || code.startsWith("/*")
                    || code.startsWith("@")) {
                continue;
            }
            int i = 0;
            while (i < code.length()) {
                char c = code.charAt(i);
                if (c == '/' && code.startsWith("//", i)) {
                    break; // comentário no fim da linha
                }
                if (c == '\'') {
                    i += code.startsWith("\\", i + 1) ? 4 : 3; // caractere, como '"'
                    continue;
                }
                if (c != '"') {
                    i++;
                    continue;
                }
                int end = i + 1;
                while (end < code.length() && code.charAt(end) != '"') {
                    end += code.charAt(end) == '\\' ? 2 : 1;
                }
                // Sem os espaços das pontas, que um editor poderia apagar do arquivo gravado.
                String text = code.substring(i + 1, Math.min(end, code.length())).strip();
                if (text.replaceAll("\\\\.", "").codePoints().anyMatch(Character::isLetter)) {
                    found.add(text);
                }
                i = end + 1;
            }
        }
        return List.copyOf(found);
    }

    static void write(Path directory, Language language) throws IOException {
        Files.writeString(
                directory.resolve(FILE),
                HEADER + String.join("\n", current(language)) + "\n",
                StandardCharsets.UTF_8);
    }

    /** Os textos gravados, sem os comentários; vazio se o arquivo não existir. */
    static List<String> recorded(Path directory) throws IOException {
        Path file = directory.resolve(FILE);
        if (!Files.exists(file)) {
            return List.of();
        }
        return Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                .filter(l -> !l.startsWith("#"))
                .toList();
    }
}
