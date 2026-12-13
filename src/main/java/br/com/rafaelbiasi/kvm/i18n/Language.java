package br.com.rafaelbiasi.kvm.i18n;

import java.util.Locale;

/** Idioma da interface (RF-149). */
public enum Language implements Labeled {
    /** O do Windows, se for um dos disponíveis; senão, o inglês. */
    SYSTEM(Locale.ROOT, ""), // sem uso: resolve() e label() não leem os dele
    EN_US(Locale.of("en", "US"), "English (US)"),
    ES_MX(Locale.of("es", "MX"), "Español (México)"),
    PT_BR(Locale.of("pt", "BR"), "Português (Brasil)");

    /** O idioma do Windows, lido antes de a aplicação trocar o padrão do Java. */
    private static final Locale SYSTEM_LOCALE = Locale.getDefault(Locale.Category.DISPLAY);

    private final Locale locale;

    /** Cada idioma aparece com o próprio nome, para ser reconhecido por quem o lê. */
    private final String name;

    Language(Locale locale, String name) {
        this.locale = locale;
        this.name = name;
    }

    @Override
    public String label() {
        return this == SYSTEM ? Labeled.super.label() : name;
    }

    /** O idioma em uso: o escolhido ou, em {@link #SYSTEM}, o do Windows. */
    public Language resolve() {
        return this == SYSTEM ? of(SYSTEM_LOCALE) : this;
    }

    /**
     * Português e espanhol de qualquer país usam o do Brasil e o do México; os demais, o inglês.
     */
    public static Language of(Locale locale) {
        return switch (locale.getLanguage()) {
            case "pt" -> PT_BR;
            case "es" -> ES_MX;
            default -> EN_US;
        };
    }

    public Locale locale() {
        return resolve().locale;
    }

    /** Sufixo do arquivo de textos, como {@code pt_BR}. */
    String tag() {
        return locale().toString();
    }
}
