package br.com.rafaelbiasi.kvm.windows;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Side;
import java.util.List;
import org.junit.jupiter.api.Test;

class EdgeGlowWindowTest {
    private static final Glow.Strip STRIP = new Glow.Strip(0, 0, 1000);
    private static final Glow GLOW = new Glow(Side.LEFT, List.of(STRIP), 500, 1);

    /** Opacidade do pixel junto à borda, na coordenada {@code along}. */
    private static int alpha(Glow.Look look, int along) {
        int[] p = EdgeGlowWindow.pixels(GLOW, STRIP, look, EdgeGlowWindow.THICKNESS, 1000);
        return p[along * EdgeGlowWindow.THICKNESS] >>> 24;
    }

    @Test
    void concentratedGlowLightsOnlyAroundThePointer() { // RF-152
        Glow.Look concentrated = new Glow.Look(0x3AA0FF, 100);
        assertTrue(alpha(concentrated, 500) > 200);
        assertEquals(0, alpha(concentrated, 650));
        assertEquals(0, alpha(concentrated, 0));
    }

    @Test
    void diffuseGlowLightsTheWholeEdge() { // RF-152
        Glow.Look diffuse = new Glow.Look(0x3AA0FF, 0);
        assertTrue(alpha(diffuse, 500) > 200);
        assertTrue(alpha(diffuse, 0) > 60);
    }

    @Test
    void glowFadesAwayFromTheEdge() { // RF-151
        Glow.Look look = new Glow.Look(0xFFFFFF, 75);
        int[] p = EdgeGlowWindow.pixels(GLOW, STRIP, look, EdgeGlowWindow.THICKNESS, 1000);
        int row = 500 * EdgeGlowWindow.THICKNESS;
        assertTrue(p[row] >>> 24 > p[row + EdgeGlowWindow.THICKNESS - 1] >>> 24);
    }
}
