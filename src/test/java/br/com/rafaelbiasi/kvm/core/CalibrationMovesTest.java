package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Movimentos da calibração e da volta pelas telas (RF-102). */
class CalibrationMovesTest {
    private static final long SECOND = 1_000_000_000L;

    /** A principal no meio, uma à esquerda e outra abaixo dela. */
    private static final ScreenLayout THREE =
            ScreenLayout.parse("-1920,0,1920,1080,1;0,0,1920,1080,1,principal;0,1080,1920,1080,1");

    private final CalibrationMoves moves = new CalibrationMoves();

    @Test
    void theTourVisitsEveryScreenOncePerSecondAndEndsOnThePrimary() { // CA-36
        long t = 10 * SECOND;
        moves.startTour(THREE, t);
        assertTrue(moves.tourDue(t), "a primeira parada é imediata");
        assertEquals(new Point(-960, 540), moves.nextStop(t));
        assertFalse(moves.tourDue(t + SECOND - 1));
        assertTrue(moves.tourDue(t + SECOND));
        assertEquals(new Point(960, 1620), moves.nextStop(t + SECOND));
        assertEquals(new Point(960, 540), moves.nextStop(t + 2 * SECOND));
        assertFalse(moves.tourDue(t + 10 * SECOND), "terminada");
    }

    @Test
    void aStoppedTourHasNoMoreStops() {
        moves.startTour(THREE, 0);
        moves.stopTour();
        assertFalse(moves.tourDue(SECOND));
    }

    @Test
    void aNewTourStartsOver() {
        moves.startTour(THREE, 0);
        moves.nextStop(0);
        moves.startTour(THREE, 5 * SECOND);
        assertEquals(new Point(-960, 540), moves.nextStop(5 * SECOND));
    }

    @Test
    void thePrimaryIsCalibratedFromItsLeftEdgeTowardsTheRight() { // RF-102
        ScreenLayout single = ScreenLayout.parse("0,0,1920,1080,1,principal");
        List<Report> out = CalibrationMoves.step(Calibration.of(single, 0), Side.RIGHT, 700);
        assertEquals(2, out.size());
        Report.Absolute start = assertInstanceOf(Report.Absolute.class, out.getFirst());
        assertEquals(0, start.x());
        assertEquals(new Report.Relative(700, 0, 0, 0, false), out.getLast());
    }

    @Test
    void aSecondaryScreenIsReachedFromThePrimaryAndCrossedInItsDirection() { // RF-102
        Calibration below = Calibration.of(THREE, 2);
        assertEquals(Side.DOWN, below.direction());
        List<Report> out = CalibrationMoves.step(below, Side.RIGHT, 500);
        assertInstanceOf(Report.Absolute.class, out.getFirst(), "parte da tela principal");
        assertTrue(
                out.subList(1, out.size()).stream().allMatch(Report.Relative.class::isInstance),
                "fora da principal, só mensagens relativas");
        assertEquals(new Report.Relative(0, 500, 0, 0, false), out.getLast());

        Calibration left = Calibration.of(THREE, 0);
        assertEquals(
                new Report.Relative(-500, 0, 0, 0, false),
                CalibrationMoves.step(left, Side.RIGHT, 500).getLast());
    }
}
