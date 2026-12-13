package br.com.rafaelbiasi.kvm.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import org.jspecify.annotations.Nullable;

/**
 * Textos da interface, das mensagens e do registro no idioma em uso (RF-149), lidos de {@code
 * textos_<idioma>.properties}. O idioma é escolhido ao abrir a aplicação, antes da primeira janela,
 * e vale até ela ser reaberta. Pode ser usado de qualquer thread.
 */
public final class Texts {
    private static volatile Language language = Language.SYSTEM.resolve();
    private static volatile Map<String, String> texts = load(language);

    private Texts() {}

    /**
     * Passa a usar o idioma. Também vira o padrão do Java, para que os botões das caixas de diálogo
     * e os números acompanhem.
     */
    public static void use(Language chosen) {
        Language resolved = chosen.resolve();
        texts = load(resolved);
        language = resolved;
        Locale.setDefault(resolved.locale());
    }

    /** O idioma em uso, nunca {@link Language#SYSTEM}. */
    public static Language language() {
        return language;
    }

    public static Locale locale() {
        return language.locale();
    }

    /**
     * O texto da chave. Com argumentos, ele passa por {@link String#format}: {@code %s} marca cada
     * argumento, e {@code %%}, o símbolo de porcentagem. Uma chave ausente volta como o próprio
     * nome, para que a falta de um texto nunca interrompa a aplicação.
     */
    public static String get(String key, @Nullable Object... args) {
        String text = texts.get(key);
        if (text == null) {
            return key;
        }
        return args.length == 0 ? text : String.format(language.locale(), text, args);
    }

    public static boolean has(String key) {
        return texts.containsKey(key);
    }

    /** Chave do texto de uma constante, como {@code Side.LEFT} ou {@code Settings.Role.LOCAL}. */
    public static String key(Enum<?> e) {
        Class<?> type = e.getDeclaringClass();
        String name = type.getSimpleName();
        for (Class<?> outer = type.getEnclosingClass();
                outer != null;
                outer = outer.getEnclosingClass()) {
            name = outer.getSimpleName() + "." + name;
        }
        return name + "." + e.name();
    }

    /** Todos os textos de um idioma, para os testes. */
    static Map<String, String> all(Language l) {
        return load(l.resolve());
    }

    private static Map<String, String> load(Language l) {
        String file = "textos_" + l.tag() + ".properties";
        Properties p = new Properties();
        try (InputStream in = Texts.class.getResourceAsStream(file)) {
            if (in == null) {
                throw new IllegalStateException("Arquivo de textos ausente: " + file);
            }
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<String, String> map = new HashMap<>();
        p.stringPropertyNames().forEach(k -> map.put(k, p.getProperty(k)));
        return Map.copyOf(map);
    }
}
