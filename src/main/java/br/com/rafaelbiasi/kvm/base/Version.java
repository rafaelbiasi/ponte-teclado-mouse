package br.com.rafaelbiasi.kvm.base;

import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import org.jspecify.annotations.Nullable;

/**
 * Versão desta execução (RF-146). O build grava em {@code versao.properties} a versão do projeto e
 * o commit de origem; o que ele não conseguir preencher, como o commit fora de um repositório Git,
 * fica de fora.
 */
public final class Version {
    private static final Properties BUILD = new Properties();

    static {
        try (InputStream in = Version.class.getResourceAsStream("versao.properties")) {
            if (in != null) {
                BUILD.load(in);
            }
        } catch (IOException e) {
            // Sem o arquivo, a versão é desconhecida.
        }
    }

    private Version() {}

    /** Número da versão, como {@code 1.0.0}. */
    public static String number() {
        return number(BUILD);
    }

    /**
     * Número e commit, como {@code 1.0.0 (33f78ce)}; é o que identifica o arquivo gerado. As
     * palavras seguem o idioma em uso (RF-149).
     */
    public static String full() {
        return full(BUILD);
    }

    static String number(Properties p) {
        String v = value(p, "versao");
        return v != null ? v : Texts.get("version.unknown");
    }

    static String full(Properties p) {
        String commit = value(p, "commit");
        if (commit == null) {
            return number(p);
        }
        boolean changed = "true".equals(value(p, "alterado"));
        return Texts.get(changed ? "version.changed" : "version.commit", number(p), commit);
    }

    /** Nulo se vazio ou não preenchido pelo build, quando ainda tem a forma {@code ${...}}. */
    private static @Nullable String value(Properties p, String key) {
        String v = p.getProperty(key, "").strip();
        return v.isEmpty() || v.contains("${") ? null : v;
    }
}
