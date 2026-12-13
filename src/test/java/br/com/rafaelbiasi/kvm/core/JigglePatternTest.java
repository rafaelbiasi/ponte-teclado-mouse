package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Movimentos do movimento automático (RF-167). */
class JigglePatternTest {
    private static final JigglePath CUSTOM = JigglePath.parse("10,0; 0,10");
    private static final Random RANDOM = new Random(11);

    private static Point sum(List<Point> steps) {
        return new Point(
                steps.stream().mapToInt(Point::x).sum(), steps.stream().mapToInt(Point::y).sum());
    }

    @ParameterizedTest
    @EnumSource(JigglePattern.class)
    void everyMovementEndsWhereItStarted(JigglePattern pattern) {
        for (Side side : Side.values()) {
            List<Point> steps = pattern.steps(CUSTOM, side, RANDOM);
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
            for (Point p : pattern.steps(CUSTOM, side, RANDOM)) {
                depth += side.along(p.x(), p.y());
                assertTrue(depth >= 0, pattern + " " + side + " passa da borda de retorno");
            }
        }
    }

    @Test
    void theCustomMovementIsUsedAsDrawn() {
        assertEquals(
                List.of(new Point(10, 0), new Point(0, 10), new Point(-10, -10)),
                JigglePattern.CUSTOM.steps(CUSTOM, Side.LEFT, RANDOM));
    }

    @Test
    void theMinimalMovementIsOnePixel() {
        assertEquals(
                List.of(new Point(-1, 0), new Point(1, 0)),
                JigglePattern.MINIMAL.steps(CUSTOM, Side.LEFT, RANDOM));
        assertEquals(
                List.of(new Point(0, 1), new Point(0, -1)),
                JigglePattern.MINIMAL.steps(CUSTOM, Side.DOWN, RANDOM));
    }

    @Test
    void backAndForthReturnsAlongTheSameLine() {
        List<Point> steps = JigglePattern.BACK_AND_FORTH.steps(CUSTOM, Side.LEFT, RANDOM);
        assertTrue(steps.stream().allMatch(p -> p.y() == 0), "uma reta");
        int depth = 0;
        int farthest = 0;
        for (Point p : steps) {
            depth -= p.x(); // com o computador remoto à esquerda, o sentido é o de x negativo
            farthest = Math.max(farthest, depth);
        }
        assertEquals(40, farthest);
        assertEquals(0, depth);
    }

    @ParameterizedTest
    @EnumSource(
            value = JigglePattern.class,
            names = {"RANDOM_SMALL", "RANDOM_MEDIUM", "RANDOM_LARGE"})
    void randomMovementsStayWithinTheirReachAndChangeEachTime(JigglePattern pattern) {
        List<Point> first = pattern.steps(CUSTOM, Side.LEFT, RANDOM);
        assertEquals(JigglePattern.RANDOM_POINTS + 1, first.size());
        for (int i = 0; i < 200; i++) {
            int x = 0;
            int y = 0;
            for (Point p : pattern.steps(CUSTOM, Side.LEFT, RANDOM)) {
                assertNotEquals(new Point(0, 0), p, "nenhum passo nulo");
                x += p.x();
                y += p.y();
                assertTrue(Math.abs(x) <= pattern.reach() && Math.abs(y) <= pattern.reach());
            }
        }
        assertNotEquals(first, pattern.steps(CUSTOM, Side.LEFT, RANDOM), "sorteado a cada vez");
    }

    @Test
    void largerRandomMovementsGoFarther() {
        assertTrue(JigglePattern.RANDOM_SMALL.reach() < JigglePattern.RANDOM_MEDIUM.reach());
        assertTrue(JigglePattern.RANDOM_MEDIUM.reach() < JigglePattern.RANDOM_LARGE.reach());
    }
}
