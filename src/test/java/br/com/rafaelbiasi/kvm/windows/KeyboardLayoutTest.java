package br.com.rafaelbiasi.kvm.windows;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import br.com.rafaelbiasi.kvm.core.LocalDesktop.Stroke;
import com.sun.jna.Pointer;
import java.util.List;
import org.junit.jupiter.api.Test;

class KeyboardLayoutTest {
    @Test
    void findsKeysOnAbnt2() { // RF-55
        Pointer layout = Win32.GetKeyboardLayout(0);
        assumeTrue(
                KeyboardLayout.strokesFor('ç', layout).equals(List.of(new Stroke(0, 0x33))),
                "layout ABNT2 não está ativo");
        assertEquals(List.of(new Stroke(0, 0x04)), KeyboardLayout.strokesFor('a', layout));
        assertEquals(List.of(new Stroke(2, 0x1E)), KeyboardLayout.strokesFor('!', layout));
        assertEquals(
                List.of(new Stroke(0, 0x34), new Stroke(0, 0x04)),
                KeyboardLayout.strokesFor('ã', layout));
        assertEquals(
                List.of(new Stroke(0, 0x34), new Stroke(0, 0x2C)),
                KeyboardLayout.strokesFor('~', layout));
        assertEquals(List.of(), KeyboardLayout.strokesFor('中', layout));
    }
}
