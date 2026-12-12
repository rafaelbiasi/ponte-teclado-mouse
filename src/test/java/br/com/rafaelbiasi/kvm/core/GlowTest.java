package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class GlowTest {
    @Test
    void moreConcentratedGlowIsNarrowerAndLeavesTheRestOfTheEdgeDarker() { // RF-152
        Glow.Look diffuse = new Glow.Look(0, 0, 12);
        Glow.Look middle = new Glow.Look(0, 50, 12);
        Glow.Look concentrated = new Glow.Look(0, 100, 12);
        assertTrue(diffuse.radius() > middle.radius());
        assertTrue(middle.radius() > concentrated.radius());
        assertTrue(diffuse.base() > middle.base());
        assertEquals(0, concentrated.base());
    }

    @Test
    void strengthGrowsAsThePointerApproaches() { // RF-150
        assertEquals(0, Glow.strength(64, 64));
        assertEquals(0.5, Glow.strength(32, 64));
        assertEquals(1, Glow.strength(0, 64));
    }
}
