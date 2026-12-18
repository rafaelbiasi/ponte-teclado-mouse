package br.com.rafaelbiasi.kvm.config;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.Hotkey;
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
    void knownAdapterIsKeptButNotShown() throws IOException { // RF-109
        Path file = dir.resolve("config.properties");
        assertFalse(new Settings(file).get(SettingDefs.ADAPTER_SEEN));
        new Settings(file).set(SettingDefs.ADAPTER_SEEN, true);
        assertTrue(new Settings(file).get(SettingDefs.ADAPTER_SEEN));
        assertFalse(SettingDefs.ALL.contains(SettingDefs.ADAPTER_SEEN));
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
    void theAdvancedOptionsChoiceIsKeptButIsNotAnItem() throws IOException { // RF-164
        Path file = dir.resolve("config.properties");
        assertFalse(new Settings(file).get(SettingDefs.SHOW_ADVANCED), "escondidas por padrão");
        new Settings(file).set(SettingDefs.SHOW_ADVANCED, true);
        assertTrue(new Settings(file).get(SettingDefs.SHOW_ADVANCED));
        assertFalse(SettingDefs.ALL.contains(SettingDefs.SHOW_ADVANCED));
    }
}
