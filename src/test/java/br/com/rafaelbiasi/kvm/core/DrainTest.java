package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Teclas e botões retidos até a soltura, sem o {@link Controller} (RF-69). O efeito nos dois
 * computadores está em {@link ControllerTest}.
 */
class DrainTest {
    private static final int A = 0x41;
    private static final int B = 0x42;
    private static final int LEFT = 1;
    private static final int RIGHT = 2;

    private final Drain drain = new Drain();
    private long now = 1_000_000_000_000L;

    @Test
    void nothingHeldLetsEverythingThrough() {
        assertTrue(drain.empty());
        assertEquals(Drain.Key.FREE, drain.key(A, true, now));
        assertEquals(Drain.Key.FREE, drain.key(A, false, now));
        assertFalse(drain.button(LEFT));
    }

    @Test
    void aHeldKeyIsRetainedUntilItsRelease() {
        drain.hold(Set.of(A), 0, now);
        assertFalse(drain.empty());
        assertEquals(Drain.Key.FREE, drain.key(B, true, now), "só a tecla retida");
        assertEquals(Drain.Key.REPEATED, drain.key(A, true, now + Drain.REPEAT_LIMIT - 1));
        assertEquals(Drain.Key.RELEASED, drain.key(A, false, now + Drain.REPEAT_LIMIT));
        assertTrue(drain.empty());
        assertEquals(Drain.Key.FREE, drain.key(A, true, now + Drain.REPEAT_LIMIT));
    }

    @Test
    void aRepetitionTooLateIsANewTouch() {
        drain.holdKey(A, now);
        assertEquals(Drain.Key.REPEATED, drain.key(A, true, now + Drain.REPEAT_LIMIT - 1));
        now += 2 * Drain.REPEAT_LIMIT;
        assertEquals(Drain.Key.FREE, drain.key(A, true, now), "a soltura se perdeu");
        assertTrue(drain.empty());
    }

    @Test
    void holdingAgainKeepsTheTimeOfAKeyAlreadyHeld() {
        drain.hold(Set.of(A), 0, now);
        drain.hold(Set.of(A), 0, now + Drain.LIMIT);
        drain.expire(now + Drain.LIMIT + 1);
        assertTrue(drain.empty());
    }

    @Test
    void heldButtonsStopBeingHeldOneByOne() {
        drain.hold(Set.of(), LEFT | RIGHT, now);
        assertTrue(drain.button(LEFT));
        assertFalse(drain.button(LEFT), "já não está retido");
        assertFalse(drain.empty());
        assertTrue(drain.button(RIGHT));
        assertTrue(drain.empty());
    }

    @Test
    void keysWithoutNewsAreForgottenButButtonsAreNot() {
        drain.hold(Set.of(A), LEFT, now);
        drain.expire(now + Drain.LIMIT);
        assertEquals(Drain.Key.RELEASED, drain.key(A, false, now + Drain.LIMIT));
        drain.hold(Set.of(A), 0, now);
        drain.expire(now + Drain.LIMIT + 1);
        assertEquals(Drain.Key.FREE, drain.key(A, false, now + Drain.LIMIT + 1));
        assertTrue(drain.button(LEFT));
    }

    @Test
    void forgettingDropsKeysAndButtons() { // RF-69
        drain.hold(Set.of(A, B), LEFT, now);
        drain.forget();
        assertTrue(drain.empty());
    }
}
