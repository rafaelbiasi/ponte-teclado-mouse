package br.com.rafaelbiasi.kvm.ui;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.ControlState;
import br.com.rafaelbiasi.kvm.i18n.Language;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * Confere se as imagens de {@code docs/imagens} acompanham a interface: os textos que as janelas
 * mostram em cada idioma ({@link DocumentationTexts}) e os ícones. Não falha: as imagens são
 * refeitas depois do commit da mudança, para mostrarem a versão sem alterações. Se estiverem
 * desatualizadas, grava {@link #WARNING} na pasta do build, que o hook de commit e o CI mostram
 * como aviso.
 */
class DocumentationImagesCurrentTest {
    static final String WARNING = "imagens-desatualizadas.txt";

    private static final Path IMAGES = Path.of("docs/imagens");

    /** Diferença média aceita por canal: o desenho pode variar um pouco entre versões do Java. */
    private static final double ICON_TOLERANCE = 2.0;

    private static Path warningFile() {
        return Path.of(System.getProperty("kvm.saida", "target")).resolve(WARNING);
    }

    @Test
    void imagesFollowTheInterface() throws IOException {
        List<String> problems = new ArrayList<>();
        textDifferences(problems);
        iconDifferences(problems);
        Path warning = warningFile();
        if (problems.isEmpty()) {
            Files.deleteIfExists(warning);
            return;
        }
        String text =
                "As imagens do README e do LEIAME (docs/imagens) estão desatualizadas. Depois do commit, refaça-as"
                        + " com:\n  ./mvnw test -Dtest=DocumentationImages -Dkvm.capturas=true\n"
                        + String.join("\n", problems)
                        + "\n";
        Files.createDirectories(warning.getParent());
        Files.writeString(warning, text, StandardCharsets.UTF_8);
        System.out.println(text);
    }

    private static void textDifferences(List<String> problems) throws IOException {
        for (Language language : DocumentationTexts.LANGUAGES) {
            textDifferences(problems, language);
        }
    }

    private static void textDifferences(List<String> problems, Language language)
            throws IOException {
        List<String> now = DocumentationTexts.current(language);
        List<String> then =
                DocumentationTexts.recorded(DocumentationTexts.folder(IMAGES, language));
        if (now.equals(then)) {
            return;
        }
        String tag = language.locale().toLanguageTag();
        Set<String> added = new LinkedHashSet<>(now);
        then.forEach(added::remove);
        Set<String> removed = new LinkedHashSet<>(then);
        now.forEach(removed::remove);
        added.remove("");
        removed.remove("");
        if (added.isEmpty() && removed.isEmpty()) {
            problems.add("- textos (" + tag + "): mudaram de ordem");
        }
        added.stream().limit(10).forEach(l -> problems.add("- texto novo (" + tag + "): " + l));
        removed.stream()
                .limit(10)
                .forEach(l -> problems.add("- texto que saiu (" + tag + "): " + l));
    }

    private static void iconDifferences(List<String> problems) throws IOException {
        record Icon(String file, ControlState state, boolean armed) {}
        for (Icon i :
                List.of(
                        new Icon("icone-desconectado", ControlState.DISCONNECTED, false),
                        new Icon("icone-local", ControlState.LOCAL, false),
                        new Icon("icone-local-armado", ControlState.LOCAL, true),
                        new Icon("icone-remoto", ControlState.REMOTE, false),
                        new Icon("icone-falha", ControlState.FAILED, false))) {
            Path file = IMAGES.resolve(i.file() + ".png");
            BufferedImage drawn = StateIcon.draw(i.state(), i.armed(), 64);
            BufferedImage saved = Files.exists(file) ? ImageIO.read(file.toFile()) : null;
            if (saved == null || difference(drawn, saved) > ICON_TOLERANCE) {
                problems.add("- ícone: " + i.file() + ".png");
            }
        }
    }

    /** Diferença média por canal, de 0 a 255, contando a transparência. */
    static double difference(BufferedImage a, BufferedImage b) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            return 255;
        }
        long total = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                int p = a.getRGB(x, y);
                int q = b.getRGB(x, y);
                for (int shift = 0; shift < 32; shift += 8) {
                    total += Math.abs((p >>> shift & 0xFF) - (q >>> shift & 0xFF));
                }
            }
        }
        return total / (4.0 * a.getWidth() * a.getHeight());
    }

    @Test
    void literalsSkipCommentsAndTextWithoutLetters() {
        String source =
                """
                // "comentário"
                /** "documentação" */
                @SuppressWarnings("unchecked")
                label = new JLabel("Situação"); // "fim"
                format("%d ms ", x, " ", "\\n", "Situação", '"', "Num ");
                """;
        assertEquals(List.of("Situação", "%d ms", "Num"), DocumentationTexts.literals(source));
    }
}
