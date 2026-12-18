package br.com.rafaelbiasi.kvm.config;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.JigglePath;
import br.com.rafaelbiasi.kvm.core.JigglePattern;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettingDefsTest {
    @TempDir Path dir;

    @Test
    void everyDefaultSurvivesTheRoundTrip() {
        for (Setting<?> s : SettingDefs.ALL) {
            assertEquals(s.defaultValue, s.parse(s.formatObject(s.defaultValue)), s.key);
        }
    }

    @Test
    void entryScreensAreScreenNumbersFrom1To16() { // RF-155
        Setting<List<Integer>> s = SettingDefs.ENTRY_SCREENS;
        assertEquals(List.of(), s.parse(""));
        assertEquals(List.of(1, 3), s.parse("3, 1;3"));
        assertEquals("1,3", s.format(List.of(1, 3)));
        for (String invalid : List.of("0", "17", "x", "1,,a")) {
            assertThrows(IllegalArgumentException.class, () -> s.parse(invalid), invalid);
        }
    }

    @Test
    void theJigglerIsOffAtStartAndMovesASquareEveryMinute() { // RF-167, RF-168
        assertFalse(SettingDefs.JIGGLE_ON_START.defaultValue);
        assertEquals(JigglePattern.SQUARE, SettingDefs.JIGGLE_PATTERN.defaultValue);
        assertEquals(JiggleTiming.FIXED, SettingDefs.JIGGLE_TIMING.defaultValue);
        assertEquals(60, SettingDefs.JIGGLE_INTERVAL.defaultValue);
        JigglePath custom = SettingDefs.JIGGLE_CUSTOM.defaultValue;
        assertEquals(
                custom, SettingDefs.JIGGLE_CUSTOM.parse(SettingDefs.JIGGLE_CUSTOM.format(custom)));
    }

    @Test
    void filesAreOffByDefaultAndTheFolderMustBeAbsolute() { // RF-158, RF-160
        assertFalse(SettingDefs.FILES_TO_REMOTE.defaultValue);
        assertFalse(SettingDefs.FILES_FROM_REMOTE.defaultValue);
        assertEquals("", SettingDefs.FILES_FOLDER.defaultValue);
        assertEquals("", SettingDefs.FILES_FOLDER.parse("  "));
        assertThrows(
                IllegalArgumentException.class, () -> SettingDefs.FILES_FOLDER.parse("relativa"));
        String absolute = dir.resolve("recebidos").toString();
        assertEquals(
                absolute,
                SettingDefs.FILES_FOLDER.parse(dir.resolve("x").resolve("..") + "/recebidos"));
        assertEquals(absolute, SettingDefs.FILES_FOLDER.parse(absolute));
    }

    @Test
    void refusesInvalidValues() { // RF-65, RF-85
        assertThrows(IllegalArgumentException.class, () -> SettingDefs.ADDRESS.parse("255"));
        assertThrows(
                IllegalArgumentException.class, () -> SettingDefs.HOTKEY_EMERGENCY.parse("Nenhum"));
        assertThrows(IllegalArgumentException.class, () -> SettingDefs.HOTKEY_LOCK.parse("F11"));
        assertThrows(
                IllegalArgumentException.class,
                () -> SettingDefs.HOTKEY_LOCK.parse("Ctrl+Alt+Delete"));
    }

    @Test
    void theAdvancedTabHasOnlyAdvancedSettings() { // RF-164
        SettingDefs.ALL.stream()
                .filter(s -> s.group().equals(SettingDefs.CONNECT_TIMEOUT.group()))
                .forEach(s -> assertTrue(s.advanced, s.key));
    }

    @Test
    void everyOtherTabKeepsSomethingInTheBasicView() { // RF-164
        for (Setting<?> s : SettingDefs.ALL) {
            if (!s.group().equals(SettingDefs.CONNECT_TIMEOUT.group())) {
                assertTrue(
                        SettingDefs.ALL.stream()
                                .anyMatch(o -> o.group().equals(s.group()) && !o.advanced),
                        s.group());
            }
        }
    }

    @Test
    void whatEveryUserNeedsIsNeverHidden() { // RF-164, seção 1.1
        for (Setting<?> s :
                List.of(
                        SettingDefs.PORT,
                        SettingDefs.SCREENS,
                        SettingDefs.SIDE,
                        SettingDefs.HOTKEY_EMERGENCY,
                        SettingDefs.HOTKEY_LOCK,
                        SettingDefs.ROLE,
                        SettingDefs.LANGUAGE,
                        SettingDefs.THEME,
                        SettingDefs.CLIPBOARD_TO_REMOTE,
                        SettingDefs.CLIPBOARD_FROM_REMOTE,
                        SettingDefs.FILES_TO_REMOTE,
                        SettingDefs.FILES_FROM_REMOTE,
                        SettingDefs.FILES_FOLDER)) {
            assertFalse(s.advanced, s.key);
        }
        assertTrue(SettingDefs.READY_DISTANCE.advanced);
        assertTrue(SettingDefs.BAUD.advanced);
    }
}
