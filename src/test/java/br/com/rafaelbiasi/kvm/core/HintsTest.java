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
        hints.show(TOGGLE);
        hints.show(RECENTER);
        hints.drop(RECENTER);
        assertEquals(TOGGLE.text(), hints.text());
        hints.drop(TO_REMOTE);
        assertEquals(TOGGLE.text(), hints.text(), "tirar uma que não está em vigor não muda nada");
        hints.drop(TOGGLE);
        assertEquals("", hints.text());
    }

    @Test
    void droppingAnOlderHintKeepsTheNewerOne() {
        hints.show(TOGGLE);
        hints.show(TO_LOCAL);
        hints.drop(TOGGLE);
        assertEquals(TO_LOCAL.text(), hints.text());
    }

    @Test
    void showingAgainDoesNotMoveTheHint() {
        hints.show(TOGGLE);
        hints.show(TO_LOCAL);
        assertFalse(hints.show(TOGGLE), "já em vigor");
        assertEquals(TO_LOCAL.text(), hints.text());
    }

    @Test
    void clearingDropsEveryHint() {
        hints.show(TOGGLE);
        hints.show(RECENTER);
        hints.clear();
        assertEquals("", hints.text());
        assertTrue(hints.show(TOGGLE), "nada ficou em vigor");
    }
}
