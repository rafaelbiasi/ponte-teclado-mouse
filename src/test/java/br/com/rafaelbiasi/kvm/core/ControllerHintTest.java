package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.i18n.Texts;
import org.junit.jupiter.api.Test;

/**
 * Orientações ao usuário enquanto algo espera a soltura (RF-165): cada uma fica à mostra enquanto o
 * que ela pede ainda espera, mesmo que outra apareça e saia no meio.
 */
class ControllerHintTest {
    private static final int TOGGLE_VK = 0x7A;
    private static final int TOGGLE_SCAN = 0x57;

    private final Bench b = new Bench();

    private static String text(String key) {
        return Texts.get("controller.hint." + key);
    }

    /** No computador remoto, afastado da borda de retorno, que fica à direita. */
    private void remoteAwayFromTheReturnEdge() {
        b.cursor = new Point(960, 540);
        assertTrue(b.move(-961, 0));
        b.move(-100, 0);
    }

    @Test
    void theRecenterHintStaysAfterAPendingReturnIsCancelled() { // RF-165
        remoteAwayFromTheReturnEdge();
        b.controller.onButton(1, true);
        b.controller.recenter();
        assertEquals(text("recenter"), b.controller.hint());
        b.move(200, 0);
        assertEquals(text("toLocal"), b.controller.hint(), "a mais recente fica à mostra");
        b.move(-10, 0);
        assertTrue(b.controller.capturing(), "afastar da borda cancela o retorno");
        assertEquals(text("recenter"), b.controller.hint(), "o reposicionamento ainda espera");
        b.controller.onButton(1, false);
        assertEquals("", b.controller.hint());
    }

    @Test
    void theToggleHintStaysAfterTheRecenterHappens() { // RF-165
        remoteAwayFromTheReturnEdge();
        b.controller.onButton(1, true);
        b.hotkeyDown(TOGGLE_VK, TOGGLE_SCAN);
        assertEquals(text("toggle"), b.controller.hint());
        b.controller.recenter();
        assertEquals(text("recenter"), b.controller.hint());
        b.controller.onButton(1, false);
        assertTrue(b.controller.capturing(), "as teclas do atalho ainda estão pressionadas");
        assertEquals(text("toggle"), b.controller.hint(), "a alternância ainda espera");
        b.hotkeyUp(TOGGLE_VK, TOGGLE_SCAN);
        assertFalse(b.controller.capturing());
        assertEquals("", b.controller.hint());
    }

    @Test
    void theToggleHintStaysWhenThePointerMovesAwayFromThePortal() { // RF-165
        b.pressed = true;
        assertFalse(b.move(-3000, 0));
        assertEquals(text("toRemote"), b.controller.hint());
        b.hotkeyDown(TOGGLE_VK, TOGGLE_SCAN);
        assertEquals(text("toggle"), b.controller.hint());
        b.move(100, 0);
        b.move(1, 0);
        assertEquals(text("toggle"), b.controller.hint(), "a alternância ainda espera");
        b.hotkeyUp(TOGGLE_VK, TOGGLE_SCAN);
        assertTrue(b.controller.capturing());
        assertEquals("", b.controller.hint());
    }

    @Test
    void movingAwayFromThePortalDropsItsHint() { // RF-165
        b.pressed = true;
        assertFalse(b.move(-3000, 0));
        assertEquals(text("toRemote"), b.controller.hint());
        b.move(100, 0);
        b.move(1, 0);
        assertEquals("", b.controller.hint());
    }

    @Test
    void disarmingCancelsTheToggleAndItsHint() { // RF-165
        b.hotkeyDown(TOGGLE_VK, TOGGLE_SCAN);
        assertEquals(text("toggle"), b.controller.hint());
        b.controller.arm(false);
        assertFalse(b.controller.awaitingRelease());
        assertEquals("", b.controller.hint(), "a alternância já não espera");
    }

    @Test
    void aFailureDropsEveryHint() { // RF-165
        remoteAwayFromTheReturnEdge();
        b.controller.onButton(1, true);
        b.controller.recenter();
        b.move(200, 0);
        b.controller.fail("teste");
        assertEquals("", b.controller.hint());
        b.controller.afterFailure();
        assertEquals("", b.controller.hint());
    }
}
