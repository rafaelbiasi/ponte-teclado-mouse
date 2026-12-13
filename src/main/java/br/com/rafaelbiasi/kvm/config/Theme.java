package br.com.rafaelbiasi.kvm.config;

import br.com.rafaelbiasi.kvm.i18n.Labeled;

/**
 * Tema das janelas (RF-157). As cores de cada um ficam na interface, em {@code ui.Palette}; o ícone
 * da bandeja e o brilho na borda não mudam com ele.
 */
public enum Theme implements Labeled {
    /** O claro ou o escuro, conforme o Windows, e o alto contraste, se ligado no Windows. */
    SYSTEM,
    LIGHT,
    DARK,
    SOLARIZED_LIGHT,
    SOLARIZED_DARK,
    HIGH_CONTRAST,
    SOFT,
    SEPIA,
    OLED,
    MONOCHROME,
    SYNTHWAVE,
    CYBERPUNK,
    TERMINAL,
    NORD,
    DRACULA,
    GRUVBOX;

    /** O tema em uso: o escolhido ou, em {@link #SYSTEM}, o que o Windows indica. */
    public Theme resolve(boolean systemDark, boolean systemHighContrast) {
        if (this != SYSTEM) {
            return this;
        }
        return systemHighContrast ? HIGH_CONTRAST : systemDark ? DARK : LIGHT;
    }
}
