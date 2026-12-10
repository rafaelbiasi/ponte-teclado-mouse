package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RemoteInfoTest {
    @Test
    void windowsPointerSpeedTable() { // RF-127
        assertEquals(1 / 32.0, RemoteInfo.pixelsPerUnit(1));
        assertEquals(0.5, RemoteInfo.pixelsPerUnit(6));
        assertEquals(1, RemoteInfo.pixelsPerUnit(10));
        assertEquals(2, RemoteInfo.pixelsPerUnit(14));
        assertEquals(3.5, RemoteInfo.pixelsPerUnit(20));
        for (int s = 2; s <= 20; s++) {
            assertTrue(RemoteInfo.pixelsPerUnit(s) > RemoteInfo.pixelsPerUnit(s - 1));
        }
    }

    @Test
    void speedOutsideTheRangeIsLimited() {
        assertEquals(RemoteInfo.pixelsPerUnit(1), RemoteInfo.pixelsPerUnit(0));
        assertEquals(RemoteInfo.pixelsPerUnit(20), RemoteInfo.pixelsPerUnit(99));
    }

    @Test
    void namesAreCopied() {
        List<String> names = new ArrayList<>(List.of("Tela 1"));
        RemoteInfo info =
                new RemoteInfo(null, names, "Windows 11", 14, true, false, false, false, true);
        names.add("Tela 2");
        assertEquals(List.of("Tela 1"), info.names());
        assertThrows(UnsupportedOperationException.class, () -> info.names().add("x"));
        assertEquals(2, info.pixelsPerUnit());
    }
}
