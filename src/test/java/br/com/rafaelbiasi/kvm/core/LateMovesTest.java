package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Movimentos em trânsito ao devolver o controle (RF-59). */
class LateMovesTest {
    private static final Point HIDDEN = new Point(960, 540);
    private static final Point TARGET = new Point(100, 500);
    private static final long T = 1_000_000_000L;

    private final LateMoves moves = new LateMoves();

    @Test
    void movesCalculatedFromTheOldPositionAreDropped() {
        moves.handedBack(HIDDEN, TARGET, T);
        assertTrue(moves.late(new Point(965, 545), () -> TARGET, T + 1));
        assertFalse(moves.late(new Point(105, 505), () -> TARGET, T + 1), "a partir do novo lugar");
        assertFalse(moves.late(TARGET, () -> HIDDEN, T + 1), "o próprio reposicionamento");
    }

    @Test
    void atMostOnePerDeviceIsDropped() {
        moves.handedBack(HIDDEN, TARGET, T);
        for (int i = 0; i < LateMoves.MAX; i++) {
            assertTrue(moves.late(new Point(961 + i, 540), () -> TARGET, T + i));
        }
        assertFalse(moves.late(new Point(970, 540), () -> TARGET, T + 10));
    }

    @Test
    void onlyRightAfterTheReturn() {
        moves.handedBack(HIDDEN, TARGET, T);
        assertFalse(moves.late(new Point(965, 545), () -> TARGET, T + LateMoves.WINDOW_NANOS + 1));
    }

    @Test
    void beforeTheCursorMovesTheTargetCounts() {
        // O Windows ainda não aplicou o reposicionamento: vale o destino.
        moves.handedBack(HIDDEN, TARGET, T);
        assertTrue(moves.late(new Point(965, 545), () -> HIDDEN, T + 1));
    }

    @Test
    void theCursorIsNotReadWithoutAReturn() {
        assertFalse(
                moves.late(
                        new Point(1, 1),
                        () -> {
                            throw new AssertionError("consultado sem necessidade");
                        },
                        T));
    }
}
