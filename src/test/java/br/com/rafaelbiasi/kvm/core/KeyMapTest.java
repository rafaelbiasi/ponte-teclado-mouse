package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.KeyMap.Kind;
import br.com.rafaelbiasi.kvm.core.KeyMap.Target;
import org.junit.jupiter.api.Test;

class KeyMapTest {
    private static Target key(int scan, boolean extended) {
        return KeyMap.lookup(0, scan, extended);
    }

    @Test
    void lettersDigitsAndFunctionKeys() { // Anexo A.5
        assertEquals(new Target(Kind.KEY, 0x04), key(0x1E, false)); // A
        assertEquals(new Target(Kind.KEY, 0x1D), key(0x2C, false)); // Z
        assertEquals(new Target(Kind.KEY, 0x1E), key(0x02, false)); // 1
        assertEquals(new Target(Kind.KEY, 0x27), key(0x0B, false)); // 0
        assertEquals(new Target(Kind.KEY, 0x3A), key(0x3B, false)); // F1
        assertEquals(new Target(Kind.KEY, 0x45), key(0x58, false)); // F12
    }

    @Test
    void extendedKeysAreDistinct() {
        assertEquals(new Target(Kind.KEY, 0x28), key(0x1C, false)); // Enter
        assertEquals(new Target(Kind.KEY, 0x58), key(0x1C, true)); // Enter do teclado numérico
        assertEquals(new Target(Kind.KEY, 0x5F), key(0x47, false)); // 7 do teclado numérico
        assertEquals(new Target(Kind.KEY, 0x4A), key(0x47, true)); // Home
    }

    @Test
    void modifiersBecomeBits() { // Anexo A.3
        assertEquals(new Target(Kind.MODIFIER, 1), key(0x1D, false)); // Ctrl esquerdo
        assertEquals(new Target(Kind.MODIFIER, 1 << 1), key(0x2A, false)); // Shift esquerdo
        assertEquals(new Target(Kind.MODIFIER, 1 << 3), key(0x5B, true)); // Windows esquerdo
        assertEquals(new Target(Kind.MODIFIER, 1 << 4), key(0x1D, true)); // Ctrl direito
        assertEquals(new Target(Kind.MODIFIER, 1 << 5), key(0x36, false)); // Shift direito
        assertEquals(new Target(Kind.MODIFIER, 1 << 5), key(0x36, true));
        assertEquals(new Target(Kind.MODIFIER, 1 << 6), key(0x38, true)); // AltGr
    }

    @Test
    void keysThatShareScanCodesUseTheVirtualCode() {
        assertEquals(new Target(Kind.KEY, 0x48), KeyMap.lookup(0x13, 0x45, false)); // Pause
        assertEquals(new Target(Kind.KEY, 0x53), KeyMap.lookup(0x90, 0x45, true)); // Num Lock
        assertEquals(new Target(Kind.KEY, 0x46), KeyMap.lookup(0x2C, 0x37, true)); // PrintScreen
    }

    @Test
    void abnt2Keys() {
        assertEquals(new Target(Kind.KEY, 0x87), key(0x73, false));
        assertEquals(new Target(Kind.KEY, 0x85), key(0x7E, false));
    }

    @Test
    void mediaKeysUseTheirOwnBits() { // Anexo A.6
        assertEquals(new Target(Kind.MEDIA, 1), KeyMap.lookup(0xAF, 0x30, true));
        assertEquals(new Target(Kind.MEDIA, KeyMap.MEDIA_BACK), KeyMap.lookup(0xA6, 0x6A, true));
        assertEquals(new Target(Kind.MEDIA, KeyMap.MEDIA_FORWARD), KeyMap.lookup(0xA7, 0x69, true));
    }

    @Test
    void lockKeysMatchTheLightOrder() {
        assertEquals(KeyMap.LOCKS[0], KeyMap.lookup(0x90, 0x45, true).code());
        assertEquals(KeyMap.LOCKS[1], key(0x3A, false).code()); // Caps Lock
        assertEquals(KeyMap.LOCKS[2], key(0x46, false).code()); // Scroll Lock
    }

    @Test
    void unknownKeyHasNoTarget() {
        assertNull(key(0x00, false));
        assertNull(key(0x7F, true));
    }
}
