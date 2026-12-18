package br.com.rafaelbiasi.kvm.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Theme;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.LookAndFeel;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;

class SettingsDialogTest {
    @Test
    void countsOnlyTheAdvancedOptionsOutsideTheirDefault() { // RF-164
        assertEquals(0, SettingsDialog.changedAdvanced(Map.of()));
        assertEquals(
                0,
                SettingsDialog.changedAdvanced(
                        Map.of(
                                SettingDefs.READY_DISTANCE,
                                SettingDefs.READY_DISTANCE.defaultValue)));
        assertEquals(
                2,
                SettingsDialog.changedAdvanced(
                        Map.of(
                                SettingDefs.READY_DISTANCE, 40,
                                SettingDefs.REPLY_TIMEOUT, 800,
                                SettingDefs.SENSITIVITY, 2.0,
                                SettingDefs.CONNECT_TIMEOUT, 5)));
    }

    @Test
    void anInvalidHiddenValueCountsAsChanged() { // RF-164
        assertEquals(
                1,
                SettingsDialog.changedAdvanced(
                        Map.of(SettingDefs.CORNER, new IllegalArgumentException("inválido"))));
    }

    @Test
    void theHelpOfAnAdvancedOptionSaysSo() { // RF-164
        String note = Texts.get("settingsDialog.advancedHelp");
        assertTrue(SettingsDialog.helpText(SettingDefs.READY_DISTANCE).endsWith(note));
        assertTrue(SettingsDialog.helpText(SettingDefs.SIDE_BUTTONS).endsWith(note));
        assertFalse(SettingsDialog.helpText(SettingDefs.PORT).contains(note));
    }

    @Test
    void theTabsFitInOneColumnAtTheMeasuredHeight() throws Exception {
        LookAndFeel previous = UIManager.getLookAndFeel();
        try {
            for (Theme theme : List.of(Theme.LIGHT, Theme.DARK)) {
                UIManager.setLookAndFeel(Appearance.lookAndFeel(theme));
                JTabbedPane tabs = SettingsDialog.categories();
                for (int i = 0; i < 7; i++) {
                    tabs.addTab("Mouse, teclado e atalhos " + i, new JPanel());
                }
                tabs.setSize(800, 1000);
                int height = SettingsDialog.oneColumnHeight(tabs);

                tabs.setSize(800, height);
                assertEquals(1, tabs.getTabRunCount(), theme.name());
                // Justa: um pixel a menos já quebra a lista.
                tabs.setSize(800, height - 1);
                assertEquals(2, tabs.getTabRunCount(), theme.name());
                // Medida com a lista já quebrada, dá o mesmo.
                assertEquals(height, SettingsDialog.oneColumnHeight(tabs), theme.name());
            }
        } finally {
            UIManager.setLookAndFeel(previous);
        }
    }
}
