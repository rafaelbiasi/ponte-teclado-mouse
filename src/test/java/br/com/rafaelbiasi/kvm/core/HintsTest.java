package br.com.rafaelbiasi.kvm.core;

import static br.com.rafaelbiasi.kvm.core.Hints.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/**
 * Orientações sem o {@link Controller} (RF-165). Os casos de uso estão em {@link
 * ControllerHintTest}.
 */
class HintsTest {
    private final Hints hints = new Hints();

    @Test
    void theMostRecentHintIsShown() {
        assertEquals("", hints.text());
        assertTrue(hints.show(RECENTER));
        assertEquals(RECENTER.text(), hints.text());
        assertTrue(hints.show(TO_LOCAL));
        assertEquals(TO_LOCAL.text(), hints.text());
    }

    @Test
    void droppingAHintShowsTheOneStillActive() {
        hints.show(TO_REMOTE);
        hints.show(RECENTER);
        hints.drop(RECENTER);
        assertEquals(TO_REMOTE.text(), hints.text());
        hints.drop(TO_LOCAL);
        assertEquals(
                TO_REMOTE.text(), hints.text(), "tirar uma que não está em vigor não muda nada");
        hints.drop(TO_REMOTE);
        assertEquals("", hints.text());
    }

    @Test
    void droppingAnOlderHintKeepsTheNewerOne() {
        hints.show(TO_REMOTE);
        hints.show(TO_LOCAL);
        hints.drop(TO_REMOTE);
        assertEquals(TO_LOCAL.text(), hints.text());
    }

    @Test
    void showingAgainDoesNotMoveTheHint() {
        hints.show(TO_REMOTE);
        hints.show(TO_LOCAL);
        assertFalse(hints.show(TO_REMOTE), "já em vigor");
        assertEquals(TO_LOCAL.text(), hints.text());
    }

    @Test
    void clearingDropsEveryHint() {
        hints.show(TO_REMOTE);
        hints.show(RECENTER);
        hints.clear();
        assertEquals("", hints.text());
        assertTrue(hints.show(TO_REMOTE), "nada ficou em vigor");
    }
}
