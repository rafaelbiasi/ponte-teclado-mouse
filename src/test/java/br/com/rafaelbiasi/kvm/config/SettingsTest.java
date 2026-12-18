package br.com.rafaelbiasi.kvm.config;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.Hotkey;
import br.com.rafaelbiasi.kvm.core.JigglePath;
import br.com.rafaelbiasi.kvm.core.JigglePattern;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import br.com.rafaelbiasi.kvm.core.Side;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettingsTest {
    @TempDir Path dir;

    @Test
    void everyDefaultSurvivesTheRoundTrip() {
        for (Setting<?> s : SettingDefs.ALL) {
            assertEquals(s.defaultValue, s.parse(s.formatObject(s.defaultValue)), s.key);
        }
    }

    @Test
    void firstConnectionUses115200() throws IOException { // RF-01, RF-02
        assertEquals(115200, new Settings(dir.resolve("config.properties")).get(SettingDefs.BAUD));
    }

    @Test
    void afterStopSavingChangesApplyButAreNotWritten() throws IOException { // RF-148
        Path file = dir.resolve("config.properties");
        Settings settings = new Settings(file);
        settings.stopSaving();
        settings.set(SettingDefs.BAUD, 9600);
        assertEquals(9600, settings.get(SettingDefs.BAUD));
        assertFalse(Files.exists(file));
    }

    @Test
    void valuesAreKeptBetweenRuns() throws IOException { // CA-30
        Path file = dir.resolve("config.properties");
        ScreenLayout layout = ScreenLayout.parse("0,0,2560,1440,1.25,principal;0,1440,1920,1080,1");
        new Settings(file)
                .update(
                        Map.of(
                                SettingDefs.SIDE,
                                Side.UP,
                                SettingDefs.SENSITIVITY,
                                1.5,
                                SettingDefs.SCREENS,
                                layout,
                                SettingDefs.HOTKEY_CAD,
                                Hotkey.NONE,
                                SettingDefs.EXCLUDED_PORTS,
                                List.of("COM10", "COM11")));
        Settings again = new Settings(file);
        assertTrue(again.warnings().isEmpty());
        assertEquals(Side.UP, again.get(SettingDefs.SIDE));
        assertEquals(1.5, again.get(SettingDefs.SENSITIVITY));
        assertEquals(layout, again.get(SettingDefs.SCREENS));
        assertTrue(again.get(SettingDefs.HOTKEY_CAD).none());
        assertEquals(List.of("COM10", "COM11"), again.get(SettingDefs.EXCLUDED_PORTS));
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
    void knownAdapterIsKeptButNotShown() throws IOException { // RF-109
        Path file = dir.resolve("config.properties");
        assertFalse(new Settings(file).get(SettingDefs.ADAPTER_SEEN));
        new Settings(file).set(SettingDefs.ADAPTER_SEEN, true);
        assertTrue(new Settings(file).get(SettingDefs.ADAPTER_SEEN));
        assertFalse(SettingDefs.ALL.contains(SettingDefs.ADAPTER_SEEN));
    }

    @Test
    void formerSingleClipboardChoiceBecomesTheTwoDirections() throws IOException { // RF-134
        Path file = dir.resolve("config.properties");
        for (String[] c :
                new String[][] {
                    {"BOTH", "true", "true"},
                    {"SEND", "true", "false"},
                    {"RECEIVE", "false", "true"},
                    {"OFF", "false", "false"}
                }) {
            Files.writeString(file, "area.transferencia=" + c[0] + "\n");
            Settings s = new Settings(file);
            assertTrue(s.warnings().isEmpty());
            assertEquals(Boolean.valueOf(c[1]), s.get(SettingDefs.CLIPBOARD_TO_REMOTE), c[0]);
            assertEquals(Boolean.valueOf(c[2]), s.get(SettingDefs.CLIPBOARD_FROM_REMOTE), c[0]);
        }
        Files.writeString(file, "area.transferencia=BOTH\narea.transferencia.do.remoto=false\n");
        Settings chosen = new Settings(file);
        assertFalse(chosen.get(SettingDefs.CLIPBOARD_TO_REMOTE), "a escolha nova prevalece");
        assertFalse(chosen.get(SettingDefs.CLIPBOARD_FROM_REMOTE));
    }

    @Test
    void oneConfirmationLimitOf256KbReplacesTheClipboardOne() throws IOException { // RF-159
        assertEquals(256, new Settings(null).get(SettingDefs.TRANSFER_CONFIRM));
        Path file = dir.resolve("limite.properties");
        Files.writeString(file, "area.transferencia.confirmar=64\n");
        assertEquals(256, new Settings(file).get(SettingDefs.TRANSFER_CONFIRM), "o padrão antigo");
        Files.writeString(file, "area.transferencia.confirmar=1024\n");
        assertEquals(1024, new Settings(file).get(SettingDefs.TRANSFER_CONFIRM), "do usuário");
    }

    @Test
    void theFormerToggleShortcutBecomesTheLockShortcut() throws IOException { // RF-166
        Path file = dir.resolve("atalho.properties");
        Files.writeString(file, "atalho.alternar=Ctrl+Alt+F8\n");
        assertEquals(Hotkey.parse("Ctrl+Alt+F8"), new Settings(file).get(SettingDefs.HOTKEY_LOCK));
        Files.writeString(file, "atalho.alternar=\n");
        assertTrue(new Settings(file).get(SettingDefs.HOTKEY_LOCK).none(), "desligado continua");
        Files.writeString(file, "atalho.alternar=Ctrl+Alt+F8\natalho.travar=Ctrl+Alt+F7\n");
        assertEquals(
                Hotkey.parse("Ctrl+Alt+F7"),
                new Settings(file).get(SettingDefs.HOTKEY_LOCK),
                "a escolha nova prevalece");
        assertEquals(
                Hotkey.parse("Ctrl+Alt+Shift+F11"),
                new Settings(null).get(SettingDefs.HOTKEY_LOCK));
    }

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
    void theJigglerIsOffAtStartAndMovesASquareEveryMinute() { // RF-167, RF-168
        Settings s = new Settings(null);
        assertFalse(s.get(SettingDefs.JIGGLE_ON_START));
        assertEquals(JigglePattern.SQUARE, s.get(SettingDefs.JIGGLE_PATTERN));
        assertEquals(JiggleTiming.FIXED, s.get(SettingDefs.JIGGLE_TIMING));
        assertEquals(60, s.get(SettingDefs.JIGGLE_INTERVAL));
        JigglePath custom = s.get(SettingDefs.JIGGLE_CUSTOM);
        assertEquals(
                custom, SettingDefs.JIGGLE_CUSTOM.parse(SettingDefs.JIGGLE_CUSTOM.format(custom)));
    }

    @Test
    void filesAreOffByDefaultAndTheFolderMustBeAbsolute() { // RF-158, RF-160
        Settings s = new Settings(null);
        assertFalse(s.get(SettingDefs.FILES_TO_REMOTE));
        assertFalse(s.get(SettingDefs.FILES_FROM_REMOTE));
        assertEquals("", s.get(SettingDefs.FILES_FOLDER));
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
    void invalidFileFallsBackToDefaults() throws IOException { // RF-83
        Path file = dir.resolve("config.properties");
        Files.writeString(file, "endereco=999\nremoto.lado=RIGHT\n");
        Settings s = new Settings(file);
        assertEquals(0, s.get(SettingDefs.ADDRESS));
        assertEquals(Side.RIGHT, s.get(SettingDefs.SIDE));
        assertEquals(1, s.warnings().size());
        Files.write(file, new byte[] {(byte) 0xFF, (byte) 0xFE, 0, 1});
        assertEquals(1, new Settings(file).warnings().size());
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

    @Test
    void theAdvancedOptionsChoiceIsKeptButIsNotAnItem() throws IOException { // RF-164
        Path file = dir.resolve("config.properties");
        assertFalse(new Settings(file).get(SettingDefs.SHOW_ADVANCED), "escondidas por padrão");
        new Settings(file).set(SettingDefs.SHOW_ADVANCED, true);
        assertTrue(new Settings(file).get(SettingDefs.SHOW_ADVANCED));
        assertFalse(SettingDefs.ALL.contains(SettingDefs.SHOW_ADVANCED));
    }
}
