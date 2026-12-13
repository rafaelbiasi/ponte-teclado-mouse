package br.com.rafaelbiasi.kvm.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import br.com.rafaelbiasi.kvm.config.Settings;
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
}
