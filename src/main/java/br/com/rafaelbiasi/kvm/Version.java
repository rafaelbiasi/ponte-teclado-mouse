package br.com.rafaelbiasi.kvm;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Versão desta execução (RF-146). O build grava em {@code versao.properties} a versão do projeto e
 * o commit de origem; o que ele não conseguir preencher, como o commit fora de um repositório Git,
 * fica de fora.
 */
public final class Version {
    /** Número da versão, como {@code 1.0.0}. */
    public static final String NUMBER;

    /** Número e commit, como {@code 1.0.0 (33f78ce)}; é o que identifica o arquivo gerado. */
    public static final String FULL;

    static {
        Properties p = new Properties();
        try (InputStream in = Version.class.getResourceAsStream("versao.properties")) {
            if (in != null) {
                p.load(in);
            }
        } catch (IOException e) {
            // Sem o arquivo, a versão é desconhecida.
        }
        NUMBER = number(p);
        FULL = full(p);
    }

    private Version() {}

    static String number(Properties p) {
        String v = value(p, "versao");
        return v != null ? v : "desconhecida";
    }

    static String full(Properties p) {
        String commit = value(p, "commit");
        if (commit == null) {
            return number(p);
        }
        boolean changed = "true".equals(value(p, "alterado"));
        return number(p) + " (" + commit + (changed ? ", com alterações" : "") + ")";
    }

    /** Nulo se vazio ou não preenchido pelo build, quando ainda tem a forma {@code ${...}}. */
    private static String value(Properties p, String key) {
        String v = p.getProperty(key, "").strip();
        return v.isEmpty() || v.contains("${") ? null : v;
    }
}
