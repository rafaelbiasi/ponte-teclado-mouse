package br.com.rafaelbiasi.kvm.windows;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Side;
import java.awt.Font;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class EdgeGlowWindowTest {
    private static final Glow.Strip STRIP = new Glow.Strip(0, 0, 1000);
    private static final Glow GLOW = new Glow(Side.LEFT, List.of(STRIP), 500, 1);

    /** Opacidade do pixel a {@code depth} pixels da borda, na coordenada {@code along}. */
    private static int alpha(Glow.Look look, int along, int depth) {
        return alpha(look, 1, along, depth);
    }

    private static int alpha(Glow.Look look, double scale, int along, int depth) {
        int t = EdgeGlowWindow.thickness(look, scale);
        int[] p = EdgeGlowWindow.pixels(GLOW, STRIP, look, scale, t, 1000);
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
        assertEquals(4 * 1000, EdgeGlowWindow.pixels(GLOW, STRIP, thin, 1, 4, 1000).length);
        assertTrue(alpha(thick, 500, 30) > 40, "ainda visível a 30 px da borda");
        assertEquals(alpha(thin, 500, 0), alpha(thick, 500, 0), "junto à borda, igual");
    }

    @Test
    void glowFollowsTheScaleOfTheScreen() { // RF-152
        Glow.Look look = new Glow.Look(0xFFFFFF, 100, 12);
        assertEquals(15, EdgeGlowWindow.thickness(look, 1.25), "12 pixels a 125%");
        assertEquals(12, EdgeGlowWindow.thickness(look, 1));
        assertTrue(
                alpha(look, 1.25, 540, 0) > alpha(look, 1, 540, 0),
                "o raio da concentração também cresce");
        assertEquals(alpha(look, 1.25, 500, 0), alpha(look, 1, 500, 0), "no ponto, igual");
    }

    // Chegada destacada: fora da especificação de propósito.

    @Test
    void arrivalTextIsKeptOutOfSightAndDecodesBack() {
        String text = EdgeGlowWindow.arrivalText();
        assertEquals(33, text.length());
        assertEquals(-1607284500, text.hashCode(), "confere o texto sem escrevê-lo aqui");
    }

    private static int[] arrival(Side side, double shown) {
        Font font = EdgeGlowWindow.arrivalFont(1);
        int[] size = EdgeGlowWindow.arrivalSize(font, 1);
        return EdgeGlowWindow.arrivalPixels(font, 1, side, shown, 0x2D9CFF, size[0], size[1]);
    }

    private static boolean visible(int[] pixels) {
        return Arrays.stream(pixels).anyMatch(p -> p >>> 24 != 0);
    }

    @Test
    void arrivalTextComesOutOfTheEdge() {
        for (Side side : Side.values()) {
            assertFalse(visible(arrival(side, 0)), "ainda além da borda: " + side);
            assertTrue(visible(arrival(side, 1)), side.toString());
        }
    }

    @Test
    void halfwayOnlyThePartNearTheEdgeShows() {
        Font font = EdgeGlowWindow.arrivalFont(1);
        int[] size = EdgeGlowWindow.arrivalSize(font, 1);
        int w = size[0];
        int[] p = EdgeGlowWindow.arrivalPixels(font, 1, Side.LEFT, 0.4, 0x2D9CFF, w, size[1]);
        boolean nearEdge = false;
        boolean farSide = false;
        for (int i = 0; i < p.length; i++) {
            if (p[i] >>> 24 != 0) {
                nearEdge |= i % w < w / 2;
                farSide |= i % w > w * 0.7;
            }
        }
        assertTrue(nearEdge);
        assertFalse(farSide, "o resto do texto ainda não saiu da borda esquerda");
    }

    @Test
    void arrivalWaitsForTheDepartureThenComesOutHoldsAndFades() {
        long lead = EdgeGlowWindow.LEAD_MILLIS;
        assertEquals(0, EdgeGlowWindow.shown(0, false));
        assertEquals(0, EdgeGlowWindow.shown(lead, false), "o texto ainda está do outro lado");
        assertEquals(1, EdgeGlowWindow.shown(lead + EdgeGlowWindow.SLIDE_MILLIS, false));
        assertEquals(1, EdgeGlowWindow.opacity(EdgeGlowWindow.HOLD_MILLIS, false));
        assertTrue(EdgeGlowWindow.opacity(EdgeGlowWindow.HOLD_MILLIS + 300, false) < 1);
        assertEquals(0, EdgeGlowWindow.opacity(EdgeGlowWindow.END_MILLIS, false));
        assertEquals(EdgeGlowWindow.END_MILLIS, EdgeGlowWindow.end(false));
    }

    @Test
    void departureAppearsWaitsAndGoesIntoTheEdgeAsTheArrivalComesOut() {
        long lead = EdgeGlowWindow.LEAD_MILLIS;
        long crossed = lead + EdgeGlowWindow.SLIDE_MILLIS;
        assertEquals(0, EdgeGlowWindow.opacity(0, true));
        assertEquals(1, EdgeGlowWindow.opacity(EdgeGlowWindow.APPEAR_MILLIS, true));
        assertEquals(1, EdgeGlowWindow.shown(lead, true));
        double half = lead + EdgeGlowWindow.SLIDE_MILLIS / 2.0;
        assertTrue(EdgeGlowWindow.shown((long) half, true) > 0);
        assertEquals(0, EdgeGlowWindow.shown(crossed, true));
        assertEquals(crossed, EdgeGlowWindow.end(true), "termina quando o outro lado já saiu");
    }

    @Test
    void whatGoesIntoOneEdgeComesOutOfTheOtherAtTheSameTime() {
        for (long t = 0; t <= EdgeGlowWindow.end(true); t += 25) {
            assertEquals(1 - EdgeGlowWindow.shown(t, true), EdgeGlowWindow.shown(t, false), 1e-9);
        }
    }
}
