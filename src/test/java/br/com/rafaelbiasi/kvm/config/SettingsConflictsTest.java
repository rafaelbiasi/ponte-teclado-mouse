package br.com.rafaelbiasi.kvm.config;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SettingsConflictsTest {
    @Test
    void theRandomIntervalNeedsTheMinimumUpToTheMaximum() { // RF-168
        Map<Setting<?>, Object> random =
                Map.of(
                        SettingDefs.JIGGLE_TIMING,
                        JiggleTiming.RANDOM,
                        SettingDefs.JIGGLE_MIN,
                        90,
                        SettingDefs.JIGGLE_MAX,
                        60);
        assertEquals(
                List.of(SettingDefs.JIGGLE_MIN, SettingDefs.JIGGLE_MAX),
                SettingsConflicts.conflicting(random, List.of()).settings());
        Map<Setting<?>, Object> fixed = new java.util.HashMap<>(random);
        fixed.put(SettingDefs.JIGGLE_TIMING, JiggleTiming.FIXED);
        assertNull(SettingsConflicts.conflict(fixed, List.of()), "com o intervalo fixo, não valem");
        Map<Setting<?>, Object> equal = new java.util.HashMap<>(random);
        equal.put(SettingDefs.JIGGLE_MAX, 90);
        assertNull(SettingsConflicts.conflict(equal, List.of()));
    }

    @Test
    void refusesIncompatibleValues() { // RF-65, RF-85
        assertNotNull(SettingsConflicts.conflict(Map.of(SettingDefs.RETURN_INSET, 32), List.of()));
        assertNotNull(
                SettingsConflicts.conflict(
                        Map.of(SettingDefs.HOTKEY_LOCK, SettingDefs.HOTKEY_CAD.defaultValue),
                        List.of()));
        assertNull(SettingsConflicts.conflict(Map.of(), List.of()));
    }

    @Test
    void aConflictNamesTheSettingToShowFirst() { // RF-164
        assertEquals(
                SettingDefs.RETURN_INSET,
                SettingsConflicts.conflicting(Map.of(SettingDefs.RETURN_INSET, 32), List.of())
                        .settings()
                        .getFirst());
        assertTrue(
                SettingsConflicts.conflicting(
                                Map.of(
                                        SettingDefs.HOTKEY_LOCK,
                                        SettingDefs.HOTKEY_CAD.defaultValue),
                                List.of())
                        .settings()
                        .contains(SettingDefs.HOTKEY_LOCK));
        assertNull(SettingsConflicts.conflicting(Map.of(), List.of()));
    }
}
