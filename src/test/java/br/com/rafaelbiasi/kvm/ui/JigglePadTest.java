package br.com.rafaelbiasi.kvm.ui;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.JigglePath;
import br.com.rafaelbiasi.kvm.core.Point;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Formas da folha de desenho do movimento personalizado (RF-167). */
class JigglePadTest {
    private static final Point A = new Point(100, 100);

    @ParameterizedTest
    @EnumSource(
            value = JigglePad.Tool.class,
            names = {"FREEHAND"},
            mode = EnumSource.Mode.EXCLUDE)
    void everyShapeBecomesAMovementWithinTheLimits(JigglePad.Tool tool) {
        List<Point> shape = JigglePad.shape(tool, A, new Point(400, 260));
        JigglePath path = JigglePad.toPath(shape);
        assertNotNull(path, tool.name());
        assertTrue(path.steps().size() <= JigglePath.MAX_STEPS, tool.name());
        assertFalse(path.steps().contains(new Point(0, 0)), "nenhum passo nulo");
        assertEquals(path, JigglePath.parse(path.format()), "o texto descreve o desenho");
    }

    @Test
    void aLineGoesAndComesBack() {
        JigglePath line =
                JigglePad.toPath(JigglePad.shape(JigglePad.Tool.LINE, A, new Point(160, 70)));
        assertEquals(List.of(new Point(60, -30), new Point(-60, 30)), line.closed());
    }

    @Test
    void theRectangleStartsWhereTheDragStarted() {
        assertEquals(
                List.of(A, new Point(300, 100), new Point(300, 150), new Point(100, 150)),
                JigglePad.shape(JigglePad.Tool.RECTANGLE, A, new Point(300, 150)));
    }

    @Test
    void theSquareAndTheCircleUseTheLongerSide() {
        List<Point> square = JigglePad.shape(JigglePad.Tool.SQUARE, A, new Point(300, 150));
        assertEquals(new Point(300, 300), square.get(2));
        List<Point> circle = JigglePad.shape(JigglePad.Tool.CIRCLE, A, new Point(140, 120));
        int width =
                circle.stream().mapToInt(Point::x).max().orElseThrow()
                        - circle.stream().mapToInt(Point::x).min().orElseThrow();
        int height =
                circle.stream().mapToInt(Point::y).max().orElseThrow()
                        - circle.stream().mapToInt(Point::y).min().orElseThrow();
        assertEquals(40, width);
        assertEquals(40, height);
    }

    @Test
    void aLongFreehandLineIsSpacedToFitTheLimit() {
        List<Point> points = new ArrayList<>();
        for (int i = 0; i <= 2000; i++) {
            points.add(new Point(i, (i / 10) % 2 == 0 ? 0 : 5));
        }
        JigglePath path = JigglePad.toPath(points);
        assertTrue(path.steps().size() <= JigglePath.MAX_STEPS);
        assertEquals(2000, path.steps().stream().mapToInt(Point::x).sum(), "chega ao fim do traço");
    }

    @Test
    void nothingDrawnIsNoMovement() {
        assertNull(JigglePad.toPath(List.of(A)));
        assertNull(JigglePad.toPath(JigglePad.shape(JigglePad.Tool.TRIANGLE, A, A)));
    }
}
