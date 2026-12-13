package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Movimentos do movimento automático (RF-167). */
class JigglePatternTest {
    private static final JigglePath CUSTOM = JigglePath.parse("10,0; 0,10");

    private static Point sum(List<Point> steps) {
        return new Point(
                steps.stream().mapToInt(Point::x).sum(), steps.stream().mapToInt(Point::y).sum());
    }

    @ParameterizedTest
    @EnumSource(JigglePattern.class)
    void everyMovementEndsWhereItStarted(JigglePattern pattern) {
        for (Side side : Side.values()) {
            List<Point> steps = pattern.steps(CUSTOM, side);
            assertFalse(steps.isEmpty(), pattern + " " + side);
            assertEquals(new Point(0, 0), sum(steps), pattern + " " + side);
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = JigglePattern.class,
            names = {"CUSTOM"},
            mode = EnumSource.Mode.EXCLUDE)
    void presetMovementsNeverGoTowardTheReturnEdge(JigglePattern pattern) {
        for (Side side : Side.values()) {
            // Profundidade dentro do computador remoto: 0 é a borda de retorno.
            int depth = 0;
            for (Point p : pattern.steps(CUSTOM, side)) {
                depth += side.along(p.x(), p.y());
                assertTrue(depth >= 0, pattern + " " + side + " passa da borda de retorno");
            }
        }
    }

    @Test
    void theCustomMovementIsUsedAsDrawn() {
        assertEquals(
                List.of(new Point(10, 0), new Point(0, 10), new Point(-10, -10)),
                JigglePattern.CUSTOM.steps(CUSTOM, Side.LEFT));
    }

    @Test
    void theMinimalMovementIsOnePixel() {
        assertEquals(
                List.of(new Point(-1, 0), new Point(1, 0)),
                JigglePattern.MINIMAL.steps(CUSTOM, Side.LEFT));
        assertEquals(
                List.of(new Point(0, 1), new Point(0, -1)),
                JigglePattern.MINIMAL.steps(CUSTOM, Side.DOWN));
    }
}
