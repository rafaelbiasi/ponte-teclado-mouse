package br.com.rafaelbiasi.kvm.windows;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Side;
import java.util.List;
import org.junit.jupiter.api.Test;

class EdgeGlowWindowTest {
    private static final Glow.Strip STRIP = new Glow.Strip(0, 0, 1000);
    private static final Glow GLOW = new Glow(Side.LEFT, List.of(STRIP), 500, 1);

    /** Opacidade do pixel a {@code depth} pixels da borda, na coordenada {@code along}. */
    private static int alpha(Glow.Look look, int along, int depth) {
        int t = look.thickness();
        int[] p = EdgeGlowWindow.pixels(GLOW, STRIP, look, t, 1000);
        return p[along * t + depth] >>> 24;
    }

    @Test
    void concentratedGlowLightsOnlyAroundThePointer() { // RF-152
        Glow.Look concentrated = new Glow.Look(0x3AA0FF, 100, 12);
        assertTrue(alpha(concentrated, 500, 0) > 200);
        assertEquals(0, alpha(concentrated, 650, 0));
        assertEquals(0, alpha(concentrated, 0, 0));
    }

    @Test
    void diffuseGlowLightsTheWholeEdge() { // RF-152
        Glow.Look diffuse = new Glow.Look(0x3AA0FF, 0, 12);
        assertTrue(alpha(diffuse, 500, 0) > 200);
        assertTrue(alpha(diffuse, 0, 0) > 60);
    }

    @Test
    void glowFadesAwayFromTheEdge() { // RF-151
        Glow.Look look = new Glow.Look(0xFFFFFF, 75, 12);
        assertTrue(alpha(look, 500, 0) > alpha(look, 500, 6));
        assertTrue(alpha(look, 500, 6) > alpha(look, 500, 11));
    }

    @Test
    void thicknessSetsHowFarFromTheEdgeTheGlowReaches() { // RF-152
        Glow.Look thin = new Glow.Look(0xFFFFFF, 75, 4);
        Glow.Look thick = new Glow.Look(0xFFFFFF, 75, 60);
        assertEquals(4 * 1000, EdgeGlowWindow.pixels(GLOW, STRIP, thin, 4, 1000).length);
        assertTrue(alpha(thick, 500, 30) > 40, "ainda visível a 30 px da borda");
        assertEquals(alpha(thin, 500, 0), alpha(thick, 500, 0), "junto à borda, igual");
    }
}
