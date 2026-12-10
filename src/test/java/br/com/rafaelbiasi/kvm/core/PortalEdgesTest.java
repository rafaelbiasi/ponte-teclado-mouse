package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.PortalEdges.Edge;
import br.com.rafaelbiasi.kvm.core.PortalEdges.Scope;
import java.util.List;
import org.junit.jupiter.api.Test;

class PortalEdgesTest {
    private static final Monitor A = new Monitor("\\\\.\\DISPLAY1", new Box(0, 0, 1920, 1080));
    private static final Monitor B = new Monitor("\\\\.\\DISPLAY2", new Box(1920, 0, 1920, 1080));
    private static final List<Monitor> BOTH = List.of(A, B);

    @Test
    void allEdgesOfEveryMonitor() { // RF-23
        PortalEdges p = PortalEdges.of(BOTH, Side.RIGHT, Scope.ALL, List.of(), 0);
        assertEquals(List.of(new Edge(A, 0, 1080), new Edge(B, 0, 1080)), p.edges());
        assertTrue(p.contains(A, 500));
        assertTrue(p.contains(B, 0));
        assertFalse(p.contains(B, 1080));
    }

    @Test
    void outerScopeExcludesEdgesSharedWithAnotherMonitor() { // RF-24
        PortalEdges p = PortalEdges.of(BOTH, Side.RIGHT, Scope.OUTER, List.of(), 0);
        assertEquals(List.of(new Edge(B, 0, 1080)), p.edges());
        assertFalse(p.contains(A, 500));
        PortalEdges left = PortalEdges.of(BOTH, Side.LEFT, Scope.OUTER, List.of(), 0);
        assertEquals(List.of(new Edge(A, 0, 1080)), left.edges());
    }

    @Test
    void partiallySharedEdgeKeepsTheFreePart() {
        Monitor c = new Monitor("\\\\.\\DISPLAY3", new Box(1920, 500, 1920, 1080));
        PortalEdges p = PortalEdges.of(List.of(A, c), Side.RIGHT, Scope.OUTER, List.of(), 0);
        assertEquals(List.of(new Edge(A, 0, 500), new Edge(c, 500, 1580)), p.edges());
    }

    @Test
    void cornersAreLeftOut() { // RF-30
        PortalEdges p = PortalEdges.of(List.of(B), Side.RIGHT, Scope.ALL, List.of(), 10);
        assertFalse(p.contains(B, 9));
        assertTrue(p.contains(B, 10));
        assertTrue(p.contains(B, 1069));
        assertFalse(p.contains(B, 1070));
        assertTrue(
                PortalEdges.of(List.of(B), Side.RIGHT, Scope.ALL, List.of(), 540).edges().isEmpty(),
                "cantos maiores que a borda");
    }

    @Test
    void onlyParticipatingMonitors() { // RF-25
        PortalEdges p = PortalEdges.of(BOTH, Side.UP, Scope.ALL, List.of(A.id()), 0);
        assertEquals(List.of(new Edge(A, 0, 1920)), p.edges());
        assertEquals(Side.UP, p.side());
    }

    @Test
    void crossingIsWhereTheMoveMeetsTheEdgeInsideAPortal() { // RF-23, RF-25
        PortalEdges p = PortalEdges.of(List.of(A), Side.RIGHT, Scope.ALL, List.of(), 100);
        // Um movimento rápido passa da borda: vale o ponto em que a trajetória a cruza.
        assertEquals(new Point(1919, 513), p.crossing(A, new Point(1900, 500), 1930, 520));
        assertEquals(new Point(1919, 500), p.crossing(A, new Point(1910, 500), 1918, 500));
        assertNull(p.crossing(A, new Point(1900, 500), 1910, 500), "não chega à borda");
        assertNull(p.crossing(A, new Point(1919, 500), 1910, 500), "afasta-se da borda");
        assertNull(p.crossing(A, new Point(1919, 500), 1919, 600), "anda ao longo da borda");
        assertNull(p.crossing(A, new Point(1919, 50), 1925, 50), "no canto, fora do portal");
    }
}
