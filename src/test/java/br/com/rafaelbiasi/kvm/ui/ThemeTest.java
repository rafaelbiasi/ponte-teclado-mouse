package br.com.rafaelbiasi.kvm.ui;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Theme;
import br.com.rafaelbiasi.kvm.core.ControlState;
import com.formdev.flatlaf.FlatLaf;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.UIDefaults;
import org.junit.jupiter.api.Test;

class ThemeTest {
    private static List<Theme> fixed() {
        return Arrays.stream(Theme.values()).filter(t -> t != Theme.SYSTEM).toList();
    }

    @Test
    void theAutomaticThemeFollowsWindowsAndIsTheDefault() { // RF-157
        assertEquals(Theme.SYSTEM, SettingDefs.THEME.defaultValue);
        assertNull(Palette.of(Theme.SYSTEM));
        assertEquals(Theme.LIGHT, Theme.SYSTEM.resolve(false, false));
        assertEquals(Theme.DARK, Theme.SYSTEM.resolve(true, false));
        assertEquals(Theme.HIGH_CONTRAST, Theme.SYSTEM.resolve(false, true));
        assertEquals(Theme.HIGH_CONTRAST, Theme.SYSTEM.resolve(true, true));
        for (Theme t : fixed()) {
            assertEquals(t, t.resolve(true, true), t.name());
        }
    }

    @Test
    void everyThemeKeepsTheTextReadable() { // RF-157
        List<String> problems = new ArrayList<>();
        for (Theme t : fixed()) {
            Palette p = Palette.of(t);
            double text = t == Theme.HIGH_CONTRAST ? 7 : 4.5;
            check(problems, t, "texto sobre a janela", p.foreground(), p.background(), text);
            check(problems, t, "texto sobre os cartões", p.foreground(), p.surface(), text);
            check(problems, t, "texto secundário", p.muted(), p.surface(), 4.5);
            check(problems, t, "texto secundário sobre a janela", p.muted(), p.background(), 4.5);
            check(problems, t, "mensagem de falha", p.error(), p.surface(), 4.5);
            check(problems, t, "texto sobre o destaque", p.onAccent(), p.accent(), 4.5);
            // O estado aparece em letras grandes, em negrito.
            for (ControlState s : ControlState.values()) {
                check(problems, t, "estado " + s, p.state(s), p.surface(), 3);
            }
            check(problems, t, "espera", p.warning(), p.surface(), 3);
            check(problems, t, "botão de destaque", p.accent(), p.surface(), 1.5);
            for (Color fill : List.of(p.canvasLocal(), p.canvasRemote(), p.canvasSelected())) {
                check(problems, t, "nome da tela no editor", p.foreground(), fill, 3);
            }
        }
        assertEquals(List.of(), problems);
    }

    @Test
    void eachThemeInstallsItsColors() { // RF-157
        for (Theme t : fixed()) {
            Palette p = Palette.of(t);
            FlatLaf laf = Appearance.lookAndFeel(t);
            UIDefaults d = laf.getDefaults();
            assertEquals(p.dark(), laf.isDark(), t.name());
            assertEquals(rgb(p.background()), rgb(d.getColor("Panel.background")), t.name());
            assertEquals(rgb(p.foreground()), rgb(d.getColor("Label.foreground")), t.name());
            assertEquals(rgb(p.surface()), rgb(d.getColor(Appearance.SURFACE)), t.name());
            assertEquals(rgb(p.muted()), rgb(d.getColor(Appearance.MUTED)), t.name());
            assertEquals(rgb(p.accent()), rgb(d.getColor("Button.default.background")), t.name());
        }
    }

    @Test
    void theHighContrastThemeDrawsWhiteOutlines() { // RF-157
        UIDefaults d = Appearance.lookAndFeel(Theme.HIGH_CONTRAST).getDefaults();
        assertEquals(0xFFFFFF, rgb(d.getColor("Component.borderColor")));
        assertEquals(2, d.getInt("Component.focusWidth"));
    }

    private static void check(
            List<String> problems, Theme t, String what, Color a, Color b, double minimum) {
        double contrast = Palette.contrast(a, b);
        if (contrast < minimum) {
            problems.add(String.format("%s, %s: %.2f (mínimo %.1f)", t, what, contrast, minimum));
        }
    }

    private static int rgb(Color c) {
        return c == null ? -1 : c.getRGB() & 0xFFFFFF;
    }
}
