package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Locale;
import org.junit.jupiter.api.Test;

class HotkeyTest {
    @Test
    void modifiersAreReadInAnyWindowsLanguage() { // RF-65
        Locale before = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR")); // em turco, "I" minúsculo é "ı"
        try {
            assertEquals(new Hotkey(Hotkey.CTRL | Hotkey.SHIFT, 'K'), Hotkey.parse("CTRL+SHIFT+K"));
        } finally {
            Locale.setDefault(before);
        }
    }

    @Test
    void textRoundTrip() { // RF-65
        Hotkey h = Hotkey.parse("Ctrl + Alt + F12");
        assertEquals(new Hotkey(Hotkey.CTRL | Hotkey.ALT, 0x7B), h);
        assertEquals("Ctrl + Alt + F12", h.toString());
        assertEquals(h, Hotkey.parse(h.toString()));
        assertEquals(new Hotkey(Hotkey.CTRL | Hotkey.SHIFT, 'A'), Hotkey.parse(" ctrl+SHIFT+a "));
        assertEquals(
                "Ctrl + Alt + Shift + Espaço", Hotkey.parse("shift+alt+ctrl+espaço").toString());
    }

    @Test
    void emptyMeansNone() {
        assertSame(Hotkey.NONE, Hotkey.parse(""));
        assertSame(Hotkey.NONE, Hotkey.parse("Nenhum"));
        assertTrue(Hotkey.NONE.none());
        assertEquals("Nenhum", Hotkey.NONE.toString());
        assertNull(Hotkey.NONE.problem());
    }

    @Test
    void invalidCombinationsAreExplained() {
        assertMessage("desconhecida: Xyz", "Ctrl+Xyz");
        assertMessage("única tecla final", "Ctrl+A+B");
        assertMessage("precisa de uma tecla final", "Ctrl+Alt");
        assertMessage("ao menos uma modificadora", "F5");
    }

    @Test
    void combinationsReservedByWindowsAreRefused() {
        for (String reserved :
                new String[] {
                    "Windows+L",
                    "Ctrl+Alt+Delete",
                    "Alt+Tab",
                    "Ctrl+Esc",
                    "Alt+Espaço",
                    "Alt+F4",
                    "Alt+PrintScreen"
                }) {
            assertMessage("reservada pelo Windows", reserved);
        }
        assertNull(Hotkey.parse("Ctrl+Alt+Shift+Esc").problem());
        assertNull(Hotkey.parse("Ctrl+F4").problem());
    }

    @Test
    void modifiersFromEitherSide() {
        assertEquals(Hotkey.CTRL, Hotkey.fromHid(0x01));
        assertEquals(Hotkey.CTRL, Hotkey.fromHid(0x10));
        assertEquals(Hotkey.SHIFT, Hotkey.fromHid(0x22));
        assertEquals(Hotkey.ALT, Hotkey.fromHid(0x40));
        assertEquals(Hotkey.WIN, Hotkey.fromHid(0x80));
        assertEquals(Hotkey.CTRL | Hotkey.ALT, Hotkey.fromHid(0x05));
    }

    private static void assertMessage(String part, String text) {
        IllegalArgumentException e =
                assertThrows(IllegalArgumentException.class, () -> Hotkey.parse(text));
        assertTrue(e.getMessage().contains(part), text + ": " + e.getMessage());
    }
}
