package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class BoxTest {
    private final Box box = new Box(100, 50, 200, 100);

    @Test
    void rightAndBottomAreExclusive() {
        assertEquals(300, box.right());
        assertEquals(150, box.bottom());
        assertTrue(box.contains(100, 50));
        assertTrue(box.contains(299, 149));
        assertFalse(box.contains(300, 50));
        assertFalse(box.contains(100, 150));
        assertFalse(box.contains(99, 50));
    }

    @Test
    void touchingBoxesDoNotOverlap() {
        assertTrue(box.overlaps(new Box(299, 149, 10, 10)));
        assertFalse(box.overlaps(new Box(300, 50, 10, 10)));
        assertFalse(box.overlaps(new Box(100, 150, 10, 10)));
    }

    @Test
    void clampKeepsThePointInside() {
        assertEquals(new Point(100, 149), box.clamp(-5, 500));
        assertEquals(new Point(299, 50), box.clamp(1000, 0));
        assertEquals(new Point(150, 80), box.clamp(150, 80));
        assertEquals(new Point(200, 100), box.center());
    }

    @Test
    void distanceToEachEdge() {
        assertEquals(10, box.distanceToEdge(Side.LEFT, 110, 60));
        assertEquals(189, box.distanceToEdge(Side.RIGHT, 110, 60));
        assertEquals(10, box.distanceToEdge(Side.UP, 110, 60));
        assertEquals(89, box.distanceToEdge(Side.DOWN, 110, 60));
    }

    @Test
    void pointNearAnEdgeStaysInside() {
        assertEquals(new Point(297, 80), box.nearEdge(Side.RIGHT, 2, 80));
        assertEquals(new Point(100, 149), box.nearEdge(Side.LEFT, 0, 1000));
        assertEquals(new Point(299, 50), box.nearEdge(Side.UP, 0, 1000));
        assertEquals(new Point(150, 148), box.nearEdge(Side.DOWN, 1, 150));
    }

    @Test
    void axisAlongTheEdge() {
        assertEquals(50, box.alongStart(Side.LEFT));
        assertEquals(100, box.alongLength(Side.RIGHT));
        assertEquals(100, box.alongStart(Side.UP));
        assertEquals(200, box.alongLength(Side.DOWN));
    }

    @Test
    void fractionAndItsInverse() {
        assertEquals(0, box.fraction(Side.LEFT, new Point(100, 50)));
        assertEquals(1, box.fraction(Side.LEFT, new Point(100, 149)));
        assertEquals(1, box.fraction(Side.UP, new Point(299, 50)));
        assertEquals(new Point(299, 100), box.atFraction(Side.RIGHT, 0, 0.5));
        Point p = new Point(100, 83);
        assertEquals(p, box.atFraction(Side.LEFT, 0, box.fraction(Side.LEFT, p)));
    }

    @Test
    void unionContainsAll() {
        assertEquals(
                new Box(0, -5, 25, 15),
                Box.union(List.of(new Box(0, 0, 10, 10), new Box(20, -5, 5, 5))));
        assertEquals(box, Box.union(List.of(box)));
    }
}
