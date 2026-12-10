package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SideTest {
    @Test
    void oppositeIsSymmetric() {
        for (Side s : Side.values()) {
            assertNotEquals(s, s.opposite());
            assertEquals(s, s.opposite().opposite());
            assertEquals(s.horizontal(), s.opposite().horizontal());
            assertEquals(-s.dx, s.opposite().dx);
            assertEquals(-s.dy, s.opposite().dy);
        }
    }

    @Test
    void alongIsPositiveTowardTheSide() {
        assertEquals(5, Side.RIGHT.along(5, 100));
        assertEquals(-5, Side.LEFT.along(5, 100));
        assertEquals(7, Side.DOWN.along(100, 7));
        assertEquals(-7, Side.UP.along(100, 7));
        assertTrue(Side.LEFT.horizontal());
        assertFalse(Side.UP.horizontal());
    }
}
