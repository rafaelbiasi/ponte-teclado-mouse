package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class RemotePointerTest {
    /** Uma tela de 1920 × 1080, à direita dos monitores locais. */
    private static final ScreenLayout SINGLE = ScreenLayout.parse("0,0,1920,1080,1,principal");

    /** A principal e outra abaixo dela. */
    private static final ScreenLayout TWO =
            ScreenLayout.parse("0,0,1920,1080,1,principal;0,1080,1920,1080,1");

    private static RemotePointer single() {
        return new RemotePointer(SINGLE, Side.RIGHT, false, ButtonMode.AUTO);
    }

    @Test
    void startsAtTheMiddleOfTheReturnEdge() { // RF-03
        RemotePointer p = single();
        assertEquals(new Point(0, 540), p.position());
        assertTrue(p.exact());
        assertSame(SINGLE.primary(), p.screen());
    }

    @Test
    void movesOnThePrimaryScreenAreAbsolute() { // Anexo A.8
        RemotePointer p = single();
        RemotePointer.Move m = p.move(100, 0);
        assertEquals(List.of(new Report.Absolute(213, 2048, 0, 0, true)), m.reports());
        assertEquals(0, m.pushedBack());
        assertEquals(new Point(100, 540), p.position());
        assertFalse(p.movesRelatively());
        assertFalse(p.needsExtraPush());
    }

    @Test
    void pushBeyondTheReturnEdgeIsMeasured() { // RF-31
        RemotePointer p = single();
        RemotePointer.Move m = p.move(-50, 3);
        assertEquals(50, m.pushedBack());
        assertEquals(new Point(0, 543), p.position());
        assertEquals(0, p.move(10, 0).pushedBack(), "longe da borda de retorno");
    }

    @Test
    void outsideThePrimaryScreenMovesAreRelative() { // RF-98
        RemotePointer p = new RemotePointer(TWO, Side.RIGHT, false, ButtonMode.AUTO);
        assertEquals(new Point(0, 1079), p.position());
        List<Report> out = p.move(100, 100).reports();
        assertInstanceOf(Report.Absolute.class, out.getFirst(), "parte de um ponto exato");
        assertInstanceOf(Report.Relative.class, out.getLast());
        assertEquals(new Point(100, 1179), p.position());
        assertFalse(p.exact());
        assertTrue(p.movesRelatively());
        assertTrue(p.needsExtraPush());
    }

    @Test
    void buttonsOnTheExactPositionAreAbsolute() {
        RemotePointer p = single();
        assertEquals(List.of(new Report.Absolute(0, 2048, 1, 0, false)), p.button(1, true));
        assertEquals(List.of(), p.button(1, true), "já pressionado");
        assertEquals(1, p.buttons());
        assertEquals(new Report.Absolute(0, 2048, 1, 1, false), p.wheel(1));
        assertEquals(List.of(new Report.Absolute(0, 2048, 0, 0, false)), p.button(1, false));
    }

    @Test
    void withSeveralScreensButtonsAreRelative() { // RF-99
        RemotePointer p = new RemotePointer(TWO, Side.RIGHT, false, ButtonMode.AUTO);
        assertEquals(List.of(new Report.Relative(0, 0, 2, 0, false)), p.button(2, true));
        assertTrue(p.movesRelatively(), "botão pressionado por mensagem relativa");
        List<Report> neutral = p.neutral();
        assertEquals(new Report.Relative(0, 0, 0, 0, false), neutral.getFirst());
        assertEquals(0, p.buttons());
    }

    @Test
    void neutralOnTheExactPositionRepeatsIt() {
        RemotePointer p = single();
        assertEquals(List.of(new Report.Absolute(0, 2048, 0, 0, false)), p.neutral());
    }

    @Test
    void placeOnAnotherScreenStartsFromThePrimary() { // RF-100
        RemotePointer p = new RemotePointer(TWO, Side.RIGHT, false, ButtonMode.AUTO);
        List<Report> out = p.placeAt(new Point(100, 1500));
        assertInstanceOf(Report.Absolute.class, out.getFirst());
        assertTrue(out.subList(1, out.size()).stream().allMatch(Report.Relative.class::isInstance));
        assertEquals(new Point(100, 1500), p.position());
        assertFalse(p.exact());

        assertEquals(
                List.of(new Report.Absolute(213, 2048, 0, 0, false)),
                p.placeAt(new Point(100, 540)),
                "na principal, uma única mensagem");
        assertTrue(p.exact());
    }

    @Test
    void absoluteReachingAllScreensUsesTheWholeArea() {
        RemotePointer p = new RemotePointer(TWO, Side.RIGHT, true, ButtonMode.AUTO);
        List<Report> out = p.move(0, 1000).reports();
        assertEquals(List.of(new Report.Absolute(0, 3942, 0, 0, true)), out);
        assertFalse(p.movesRelatively());
    }

    @Test
    void realPositionUsesOnlyRelativeMoves() { // RF-127
        RemotePointer p = single();
        p.track(1, false);
        assertTrue(p.tracking());
        assertEquals(List.of(new Report.Relative(10, 0, 0, 0, true)), p.move(10, 0).reports());
        assertEquals(new Point(10, 540), p.position());
        assertEquals(new Report.Relative(0, 0, 0, -1, false), p.wheel(-1));
        assertEquals(List.of(new Report.Relative(0, 0, 0, 0, false)), p.neutral());
    }

    @Test
    void returnWithRealPositionNeedsTheReportedEdge() { // RF-128
        RemotePointer p = single();
        p.track(1, false);
        p.real(new Point(20, 540));
        assertEquals(0, p.move(-30, 0).pushedBack(), "a estimativa chegou, a posição real não");
        p.real(new Point(0, 540));
        assertEquals(30, p.move(-30, 0).pushedBack());
        assertFalse(p.needsExtraPush());
    }

    @Test
    void oneToOneConvertsPixelsToUnits() { // RF-127
        RemotePointer p = single();
        p.track(2, true);
        assertEquals(List.of(new Report.Relative(5, 0, 0, 0, true)), p.move(10, 0).reports());
        assertEquals(new Point(10, 540), p.position());
        p.untrack();
        assertFalse(p.tracking());
        assertFalse(p.exact());
    }

    @Test
    void scaleCoversTheAdapterRange() {
        assertEquals(0, RemotePointer.scale(0, 1920));
        assertEquals(2048, RemotePointer.scale(960, 1920));
        assertEquals(4093, RemotePointer.scale(1919, 1920));
        assertEquals(4095, RemotePointer.scale(5000, 1920));
        assertEquals(0, RemotePointer.scale(-5, 1920));
    }
}
