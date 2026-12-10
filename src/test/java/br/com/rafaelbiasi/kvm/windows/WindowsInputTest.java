package br.com.rafaelbiasi.kvm.windows;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.jna.Memory;
import org.junit.jupiter.api.Test;

/** Estruturas preenchidas como o Windows as entrega aos ganchos e ao Raw Input, em 64 bits. */
class WindowsInputTest {
    @Test
    void keyGeneratedByAProgramIsRecognized() { // RF-50
        Memory key = new Memory(24); // KBDLLHOOKSTRUCT
        key.clear();
        key.setInt(0, 0x41);
        key.setInt(4, 0x1E);
        key.setInt(8, 0x80 | 0x01); // soltura de tecla estendida, física
        assertFalse(WindowsInput.injectedKey(key));
        key.setInt(8, 0x10);
        assertTrue(WindowsInput.injectedKey(key));
        key.setInt(8, 0x10 | 0x02); // de um programa de integridade baixa
        assertTrue(WindowsInput.injectedKey(key));
    }

    @Test
    void mouseEventGeneratedByAProgramIsRecognized() { // RF-50
        Memory mouse = new Memory(32); // MSLLHOOKSTRUCT
        mouse.clear();
        mouse.setInt(0, 100);
        mouse.setInt(4, 200);
        mouse.setInt(8, 120 << 16);
        mouse.setInt(16, 123456); // horário
        assertFalse(WindowsInput.injectedMouse(mouse));
        mouse.setInt(12, 0x01);
        assertTrue(WindowsInput.injectedMouse(mouse));
    }

    @Test
    void motionWithoutDeviceComesFromAProgram() { // RF-50
        Memory raw = new Memory(96); // dois RAWINPUT, o segundo a partir do byte 48
        raw.clear();
        raw.setLong(8, 0x1234); // hDevice do primeiro
        assertFalse(WindowsInput.injectedMotion(raw, 0));
        assertTrue(WindowsInput.injectedMotion(raw, 48));
    }

    @Test
    void onlyButtonReleasesAlwaysPass() { // RF-50
        for (long up : new long[] {0x0202, 0x0205, 0x0208, 0x020C}) {
            assertTrue(WindowsInput.buttonUp(up));
        }
        for (long other : new long[] {0x0200, 0x0201, 0x0204, 0x0207, 0x020A, 0x020B, 0x020E}) {
            assertFalse(WindowsInput.buttonUp(other));
        }
    }
}
