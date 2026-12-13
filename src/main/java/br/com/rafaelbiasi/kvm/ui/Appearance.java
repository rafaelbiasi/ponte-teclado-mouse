package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.config.Theme;
import br.com.rafaelbiasi.kvm.windows.SystemTheme;
import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.util.HashMap;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;

/**
 * Aplica o tema às janelas (RF-157), com o FlatLaf, e reúne os elementos comuns da aparência:
 * cartões, títulos, textos secundários e botões de destaque. As cores vêm do tema em uso no momento
 * do desenho, para que a troca de tema valha nas janelas abertas.
 */
public final class Appearance {
    /** Cores próprias da aplicação, guardadas no {@link UIManager} para os estilos do FlatLaf. */
    static final String SURFACE = "Kvm.surface";

    static final String BORDER = "Kvm.border";
    static final String MUTED = "Kvm.muted";
    static final String ACCENT = "Kvm.accent";
    static final String ON_ACCENT = "Kvm.onAccent";
    static final String DANGER = "Kvm.danger";

    private static Theme applied;
    private static Palette palette = Palette.of(Theme.LIGHT);

    private Appearance() {}

    /**
     * Passa a usar o tema, inclusive nas janelas abertas. Antes de haver janelas, pode ser chamado
     * de qualquer thread; depois, só na EDT.
     */
    public static synchronized void apply(Theme chosen) {
        Theme theme = resolve(chosen);
        if (theme == applied) {
            return;
        }
        try {
            UIManager.setLookAndFeel(lookAndFeel(theme));
        } catch (UnsupportedLookAndFeelException e) {
            // A aparência anterior continua valendo.
            return;
        }
        applied = theme;
        palette = Palette.of(theme);
        FlatLaf.updateUI();
    }

    /** O tema em uso, já resolvido; nulo antes do primeiro {@link #apply}. */
    static synchronized Theme applied() {
        return applied;
    }

    /** As cores do tema em uso. */
    static synchronized Palette palette() {
        return palette;
    }

    static Theme resolve(Theme chosen) {
        return chosen == Theme.SYSTEM ? chosen.resolve(SystemTheme.dark(), highContrast()) : chosen;
    }

    private static boolean highContrast() {
        try {
            return SystemTheme.highContrast();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** O FlatLaf claro ou escuro, com as cores do tema. */
    static FlatLaf lookAndFeel(Theme theme) {
        Palette p = Palette.of(theme);
        FlatLaf laf = p.dark() ? new FlatDarkLaf() : new FlatLightLaf();
        laf.setExtraDefaults(defaults(p));
        return laf;
    }

    static Map<String, String> defaults(Palette p) {
        Map<String, String> d = new HashMap<>();
        d.put("@background", hex(p.background()));
        d.put("@foreground", hex(p.foreground()));
        // Cor fixa por tema, em vez da cor de destaque do Windows: o tema fica igual em todo lugar.
        d.put("@accentColor", hex(p.accent()));
        d.put("@accentBaseColor", hex(p.accent()));
        d.put("@componentBackground", hex(p.dark() ? p.background() : p.surface()));
        d.put("@buttonBackground", hex(Palette.mix(p.surface(), p.foreground(), 0.04)));
        d.put("Button.default.background", hex(p.accent()));
        d.put("Button.default.foreground", hex(p.onAccent()));
        d.put("Button.default.borderColor", hex(p.accent()));
        d.put("Button.default.focusedBorderColor", hex(p.foreground()));
        d.put("Component.arc", "8");
        d.put("Button.arc", "8");
        d.put("TextComponent.arc", "6");
        d.put("CheckBox.arc", "4");
        d.put("ScrollBar.thumbArc", "999");
        d.put("ScrollBar.thumbInsets", "2,2,2,2");
        d.put("ScrollBar.width", "12");
        d.put("TabbedPane.selectedBackground", hex(p.surface()));
        d.put("TabbedPane.underlineColor", hex(p.accent()));
        d.put("TabbedPane.inactiveUnderlineColor", hex(p.muted()));
        d.put("TitledBorder.titleColor", hex(p.muted()));
        d.put("ToolTip.background", hex(p.surface()));
        d.put("ToolTip.foreground", hex(p.foreground()));
        d.put(SURFACE, hex(p.surface()));
        d.put(BORDER, hex(p.border()));
        d.put(MUTED, hex(p.muted()));
        d.put(ACCENT, hex(p.accent()));
        d.put(ON_ACCENT, hex(p.onAccent()));
        d.put(DANGER, hex(p.error()));
        d.putAll(p.extra());
        return d;
    }

    private static String hex(Color c) {
        return String.format("#%06X", c.getRGB() & 0xFFFFFF);
    }

    // ---------------------------------------------------------------- elementos

    /** Cartão com título: fundo próprio, cantos arredondados e contorno discreto. */
    static Card card(String title, JComponent body) {
        Card c = new Card(new BorderLayout(0, 8));
        if (title != null) {
            c.add(title(title), BorderLayout.NORTH);
        }
        c.add(body, BorderLayout.CENTER);
        return c;
    }

    static JLabel title(String text) {
        JLabel l = new JLabel(text);
        l.putClientProperty(FlatClientProperties.STYLE_CLASS, "h4");
        return l;
    }

    /** Texto secundário, como os nomes dos campos. */
    static JLabel muted(String text) {
        JLabel l = new JLabel(text);
        l.putClientProperty(FlatClientProperties.STYLE, "foreground: $" + MUTED);
        return l;
    }

    /** Botão principal de uma área, na cor de destaque. */
    static JButton primary(JButton b) {
        b.putClientProperty(
                FlatClientProperties.STYLE,
                "background: $"
                        + ACCENT
                        + "; foreground: $"
                        + ON_ACCENT
                        + "; borderColor: $"
                        + ACCENT
                        + "; font: bold");
        return b;
    }

    /** Botão de uma ação que apaga ou encerra. */
    static JButton danger(JButton b) {
        b.putClientProperty(FlatClientProperties.STYLE, "foreground: $" + DANGER);
        return b;
    }

    /** Painel sem fundo, para ficar dentro de um cartão. */
    static JPanel clear(LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);
        return p;
    }

    /** Fundo arredondado na cor dos cartões; o conteúdo deve ser transparente. */
    static final class Card extends JPanel {
        private static final int ARC = 14;

        Card(LayoutManager layout) {
            super(layout);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(12, 14, 14, 14));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Palette p = palette();
            g.setColor(p.surface());
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, ARC, ARC);
            g.setColor(p.border());
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, ARC, ARC);
            g.dispose();
        }
    }
}
