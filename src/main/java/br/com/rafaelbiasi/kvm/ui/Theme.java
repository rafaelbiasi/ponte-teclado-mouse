package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.core.ControlState;
import br.com.rafaelbiasi.kvm.core.Labeled;
import java.awt.Color;
import java.util.Map;

/**
 * Tema das janelas (RF-155). Cada um tem a sua paleta; o ícone da bandeja e o brilho na borda não
 * mudam com ele.
 */
public enum Theme implements Labeled {
    /** O claro ou o escuro, conforme o Windows, e o alto contraste, se ligado no Windows. */
    SYSTEM(null),
    LIGHT(
            palette(
                    false, 0xEEF1F5, 0xFFFFFF, 0x1F2937, 0x5B6472, 0x2563EB, 0x15803D, 0x1D4ED8,
                    0xB45309, 0xB91C1C, 0x6B7280)),
    DARK(
            palette(
                    true, 0x1B1D21, 0x25282D, 0xE3E5E8, 0xA2A8B1, 0x4D8DF7, 0x4ADE80, 0x6AA8FF,
                    0xFBBF24, 0xF87171, 0x9CA3AF)),
    SOLARIZED_LIGHT(
            palette(
                    false, 0xEEE8D5, 0xFDF6E3, 0x3E5158, 0x526870, 0x268BD2, 0x5F7000, 0x1E6FA8,
                    0x9A5A00, 0xC0281F, 0x657B83)),
    SOLARIZED_DARK(
            palette(
                    true, 0x002B36, 0x073642, 0xB4C0C0, 0x93A1A1, 0x268BD2, 0xA3B517, 0x4FA6E6,
                    0xD9A520, 0xF57A73, 0x8A9A9C)),
    HIGH_CONTRAST(
            new Palette(
                    true,
                    new Color(0x000000),
                    new Color(0x000000),
                    new Color(0xFFFFFF),
                    new Color(0xF0F0F0),
                    new Color(0xFFD700),
                    new Color(0x4CFF4C),
                    new Color(0x5CCBFF),
                    new Color(0xFFD700),
                    new Color(0xFF7070),
                    new Color(0xD8D8D8),
                    // Contornos brancos e foco largo, como no alto contraste do Windows.
                    Map.of(
                            "Component.borderColor", "#FFFFFF",
                            "Component.disabledBorderColor", "#A0A0A0",
                            "Component.focusedBorderColor", "#FFD700",
                            "Component.focusColor", "#FFD700",
                            "Component.focusWidth", "2",
                            "Button.borderColor", "#FFFFFF",
                            "Button.borderWidth", "2",
                            "Separator.foreground", "#FFFFFF",
                            "@disabledForeground", "#B8B8B8"))),
    SOFT(
            palette(
                    false, 0xE3E6EA, 0xECEEF1, 0x4C5360, 0x5C6370, 0x6D88AE, 0x3F7A52, 0x45699A,
                    0x8A6326, 0xA4473F, 0x6B717C)),
    SEPIA(
            palette(
                    false, 0xEADFC8, 0xF6EEDC, 0x43342A, 0x6B5845, 0x9A5B2E, 0x4D7326, 0x3B6585,
                    0x985A14, 0xA3362A, 0x76675A)),
    OLED(
            palette(
                    true, 0x000000, 0x0A0A0A, 0xE8E8E8, 0xA0A0A0, 0x3B82F6, 0x4ADE80, 0x60A5FA,
                    0xFBBF24, 0xF87171, 0x909090)),
    MONOCHROME(
            palette(
                    false, 0xEBEBEB, 0xFAFAFA, 0x111111, 0x4D4D4D, 0x2B2B2B, 0x1A1A1A, 0x1A1A1A,
                    0x3A3A3A, 0x000000, 0x5E5E5E)),
    SYNTHWAVE(
            palette(
                    true, 0x1A1028, 0x241736, 0xF4ECFF, 0xBBA9DA, 0xFF3EA5, 0x3CF5C6, 0x36D7FF,
                    0xFFD166, 0xFF6B95, 0xA291C4)),
    CYBERPUNK(
            palette(
                    true, 0x08080F, 0x11111B, 0xF2F2F2, 0xA3ABBF, 0xFCEE0A, 0x39FF14, 0x00E5FF,
                    0xFCEE0A, 0xFF3B7B, 0x9097A8)),
    TERMINAL(
            palette(
                    true, 0x030803, 0x081208, 0x3DFF6E, 0x26C24E, 0x3DFF6E, 0x3DFF6E, 0x7DFFD0,
                    0xFFB000, 0xFF5F5F, 0x2A9E46)),
    NORD(
            palette(
                    true, 0x2E3440, 0x3B4252, 0xECEFF4, 0xC2C9D6, 0x88C0D0, 0xA3BE8C, 0x90A8C8,
                    0xEBCB8B, 0xEC9AA0, 0xAAB2C0)),
    DRACULA(
            palette(
                    true, 0x21222C, 0x282A36, 0xF8F8F2, 0xB9BCD0, 0xBD93F9, 0x50FA7B, 0x8BE9FD,
                    0xFFB86C, 0xFF6E6E, 0xA3A7C2)),
    GRUVBOX(
            palette(
                    true, 0x1D2021, 0x282828, 0xEBDBB2, 0xBDAE93, 0xFABD2F, 0xB8BB26, 0x83A598,
                    0xFABD2F, 0xFB6550, 0xA89984));

    /**
     * Cores de um tema. {@code background} é o fundo da janela; {@code surface}, o dos cartões e
     * campos. {@code ok}, {@code info}, {@code warning}, {@code error} e {@code idle} são as cores
     * dos estados (local, remoto, espera, falha e desconectado). {@code extra} são valores do
     * FlatLaf próprios do tema.
     */
    public record Palette(
            boolean dark,
            Color background,
            Color surface,
            Color foreground,
            Color muted,
            Color accent,
            Color ok,
            Color info,
            Color warning,
            Color error,
            Color idle,
            Map<String, String> extra) {

        /** Contorno dos cartões e das telas no editor. */
        public Color border() {
            return mix(surface, foreground, dark ? 0.2 : 0.16);
        }

        /** Texto sobre a cor de destaque: preto ou branco, o que tiver mais contraste. */
        public Color onAccent() {
            return contrast(accent, Color.BLACK) >= contrast(accent, Color.WHITE)
                    ? Color.BLACK
                    : Color.WHITE;
        }

        public Color state(ControlState s) {
            return switch (s) {
                case DISCONNECTED -> idle;
                case LOCAL -> ok;
                case REMOTE -> info;
                case FAILED -> error;
            };
        }

        /** Monitores locais no editor de posição. */
        public Color canvasLocal() {
            return mix(surface, foreground, 0.14);
        }

        /** Telas do computador remoto no editor. */
        public Color canvasRemote() {
            return mix(surface, info, 0.3);
        }

        /** Tela selecionada no editor. */
        public Color canvasSelected() {
            return mix(surface, accent, 0.5);
        }

        /** Contraste entre duas cores, de 1 a 21, como no WCAG 2. */
        public static double contrast(Color a, Color b) {
            double la = luminance(a);
            double lb = luminance(b);
            return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
        }

        private static double luminance(Color c) {
            return 0.2126 * linear(c.getRed())
                    + 0.7152 * linear(c.getGreen())
                    + 0.0722 * linear(c.getBlue());
        }

        private static double linear(int channel) {
            double v = channel / 255.0;
            return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }

        /** {@code amount} de {@code b} sobre {@code a}. */
        static Color mix(Color a, Color b, double amount) {
            return new Color(
                    (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * amount),
                    (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * amount),
                    (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * amount));
        }
    }

    private final Palette palette;

    Theme(Palette palette) {
        this.palette = palette;
    }

    /** Nulo em {@link #SYSTEM}, que precisa de {@link #resolve} antes. */
    public Palette palette() {
        return palette;
    }

    /** O tema em uso: o escolhido ou, em {@link #SYSTEM}, o que o Windows indica. */
    public Theme resolve(boolean systemDark, boolean systemHighContrast) {
        if (this != SYSTEM) {
            return this;
        }
        return systemHighContrast ? HIGH_CONTRAST : systemDark ? DARK : LIGHT;
    }

    private static Palette palette(boolean dark, int... rgb) {
        Color[] c = new Color[rgb.length];
        for (int i = 0; i < rgb.length; i++) {
            c[i] = new Color(rgb[i]);
        }
        return new Palette(
                dark, c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7], c[8], c[9], Map.of());
    }
}
