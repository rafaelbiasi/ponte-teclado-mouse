package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import org.junit.jupiter.api.Test;

/**
 * Trava do ponteiro no computador em que ele está (RF-166): o atalho liga e desliga, e a
 * emergência, o Liberar controle e as falhas sempre devolvem o controle e tiram a trava.
 */
class ControllerLockTest {
    private static final int F11 = 0x7A;
    private static final int F11_SCAN = 0x57;

    private final Bench b = new Bench();

    private void lockShortcut() {
        b.hotkeyDown(F11, F11_SCAN);
        b.hotkeyUp(F11, F11_SCAN);
    }

    /** No computador remoto, afastado da borda de retorno, que fica à direita. */
    private void remoteAwayFromTheReturnEdge() {
        b.cursor = new Point(960, 540);
        assertTrue(b.move(-961, 0));
        b.move(-100, 0);
        assertEquals(ControlState.REMOTE, b.controller.state());
    }

    @Test
    void lockedOnTheLocalComputerThePortalDoesNotCross() { // RF-166, CA-94
        b.cursor = new Point(960, 540);
        lockShortcut();
        assertTrue(b.controller.locked());
        assertTrue(b.controller.armed(), "os portais continuam armados");
        assertFalse(b.move(-961, 0));
        assertFalse(b.move(-5, 0));
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertNull(b.glow(), "sem travessia possível, não há brilho");
        lockShortcut();
        assertFalse(b.controller.locked());
        b.move(300, 0);
        assertTrue(b.move(-b.cursor.x() - 1, 0));
        assertEquals(ControlState.REMOTE, b.controller.state());
    }

    @Test
    void theShortcutReachesNeitherComputer() { // RF-65, RF-166
        remoteAwayFromTheReturnEdge();
        int before = b.sent.size();
        b.hotkeyDown(F11, F11_SCAN);
        boolean f11Keyboard =
                b.sent.subList(before, b.sent.size()).stream()
                        .anyMatch(r ->
                                r instanceof Report.Keyboard k
                                        && k.keys().contains(0x44)); // F11 no HID
        assertFalse(f11Keyboard);
        b.hotkeyUp(F11, F11_SCAN);
        assertTrue(b.controller.locked());
    }

    @Test
    void lockedOnTheRemoteComputerTheReturnEdgeKeepsControl() { // RF-166, CA-95
        remoteAwayFromTheReturnEdge();
        lockShortcut();
        assertTrue(b.controller.locked());
        b.move(3000, 0);
        b.move(50, 0);
        assertTrue(b.controller.capturing(), "a borda de retorno não devolve o controle");
        lockShortcut();
        assertFalse(b.controller.locked());
        b.move(-100, 0);
        b.move(200, 0);
        assertEquals(ControlState.LOCAL, b.controller.state(), "destravado, ela volta a valer");
    }

    @Test
    void lockingDropsAPendingReturn() { // RF-58, RF-166
        remoteAwayFromTheReturnEdge();
        b.controller.onButton(1, true);
        b.move(200, 0);
        assertEquals(Hints.Kind.TO_LOCAL.text(), b.controller.hint());
        b.controller.toggleLock();
        assertEquals("", b.controller.hint());
        b.controller.onButton(1, false);
        assertTrue(b.controller.capturing(), "a volta que esperava a soltura não acontece");
    }

    @Test
    void theEmergencyGivesControlBackAndUnlocks() { // RF-64, RF-166, CA-96
        remoteAwayFromTheReturnEdge();
        lockShortcut();
        b.hotkeyDown(0x7B, 0x58);
        b.hotkeyUp(0x7B, 0x58);
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertFalse(b.controller.locked());
    }

    @Test
    void releasingControlUnlocksEvenOnTheLocalComputer() { // RF-66, RF-166
        lockShortcut();
        b.controller.release("teste");
        assertFalse(b.controller.locked());
    }

    @Test
    void aFailureDuringRemoteControlUnlocks() { // RF-166, seção 1.1
        remoteAwayFromTheReturnEdge();
        lockShortcut();
        b.controller.fail("teste");
        assertFalse(b.controller.locked());
        b.controller.afterFailure();
        assertFalse(b.hidden);
    }

    @Test
    void aSessionChangeBringsControlBackWithoutTheLock() { // RF-67, RF-166
        remoteAwayFromTheReturnEdge();
        lockShortcut();
        b.controller.sessionEvent("teste");
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertFalse(b.controller.locked(), "a trava não passa ao computador local");
    }

    @Test
    void theLocalLockStaysAcrossAReconnection() { // RF-166
        lockShortcut();
        b.controller.detach(true);
        b.controller.attach(b);
        assertTrue(b.controller.locked());
    }

    @Test
    void withoutAShortcutTheKeyIsOrdinary() { // RF-65, RF-166
        Bench none = new Bench(SettingDefs.HOTKEY_LOCK, Hotkey.NONE);
        none.hotkeyDown(F11, F11_SCAN);
        none.hotkeyUp(F11, F11_SCAN);
        assertFalse(none.controller.locked());
    }
}
