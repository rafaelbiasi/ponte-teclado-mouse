package br.com.rafaelbiasi.kvm.config;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.Hotkey;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettingsMigrationTest {
    @TempDir Path dir;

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
}
