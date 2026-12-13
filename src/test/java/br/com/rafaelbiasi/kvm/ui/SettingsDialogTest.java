package br.com.rafaelbiasi.kvm.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SettingsDialogTest {
    @Test
    void countsOnlyTheAdvancedOptionsOutsideTheirDefault() { // RF-164
        assertEquals(0, SettingsDialog.changedAdvanced(Map.of()));
        assertEquals(
                0,
                SettingsDialog.changedAdvanced(
                        Map.of(Settings.READY_DISTANCE, Settings.READY_DISTANCE.defaultValue)));
        assertEquals(
                2,
                SettingsDialog.changedAdvanced(
                        Map.of(
                                Settings.READY_DISTANCE, 40,
                                Settings.REPLY_TIMEOUT, 800,
                                Settings.SENSITIVITY, 2.0,
                                Settings.CONNECT_TIMEOUT, 5)));
    }

    @Test
    void anInvalidHiddenValueCountsAsChanged() { // RF-164
        assertEquals(
                1,
                SettingsDialog.changedAdvanced(
                        Map.of(Settings.CORNER, new IllegalArgumentException("inválido"))));
    }

    @Test
    void theHelpOfAnAdvancedOptionSaysSo() { // RF-164
        String note = Texts.get("settingsDialog.advancedHelp");
        assertTrue(SettingsDialog.helpText(Settings.READY_DISTANCE).endsWith(note));
        assertTrue(SettingsDialog.helpText(Settings.SIDE_BUTTONS).endsWith(note));
        assertFalse(SettingsDialog.helpText(Settings.PORT).contains(note));
    }
}
