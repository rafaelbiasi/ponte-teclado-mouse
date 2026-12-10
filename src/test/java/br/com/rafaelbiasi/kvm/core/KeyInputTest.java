package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class KeyInputTest {
    @Test
    void keysCreatedByWindowsAreSynthetic() {
        assertTrue(new KeyInput(0x11, 0x21D, false, true).synthetic()); // Ctrl do AltGr
        assertFalse(new KeyInput(0x11, 0x1D, false, true).synthetic());
        assertFalse(new KeyInput(KeyInput.VK_PACKET, 0x200, false, true).synthetic());
    }

    @Test
    void identityUsesTheScanCodeOrTheVirtualCode() {
        assertEquals(0x1D, new KeyInput(0x11, 0x1D, false, true).id());
        assertEquals(0x11D, new KeyInput(0x11, 0x1D, true, false).id());
        assertEquals(
                new KeyInput(0x11, 0x21D, false, true).id(),
                new KeyInput(0x11, 0x1D, false, true).id(),
                "só o byte baixo do scan code");
        assertEquals(0x10041, new KeyInput(0x41, 0, false, true).id());
    }
}
