package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.JiggleTiming;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Quando acontece o movimento automático (RF-168), sem o {@link Controller}. */
class JigglerTest {
    private static final long SECOND = 1_000_000_000L;

    private final Settings settings = new Settings(null);
    private final Jiggler jiggler = new Jiggler(settings, new Random(7));

    private <T> void set(Setting<T> s, T value) {
        try {
            settings.set(s, value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Os passos de um movimento que começa em {@code now}, um por verificação. */
    private List<Point> movementAt(long now) {
        List<Point> steps = new ArrayList<>();
        for (Point p = jiggler.next(now); p != null; p = jiggler.next(now)) {
            steps.add(p);
            if (steps.size() > 100) {
                fail("o movimento não termina");
            }
        }
        return steps;
    }

    @Test
    void offUntilStarted() {
        assertFalse(jiggler.on());
        assertNull(jiggler.next(1000 * SECOND));
    }

    @Test
    void aFixedIntervalRepeatsTheMovement() {
        jiggler.start(0);
        assertEquals(60, jiggler.secondsLeft(0));
        assertNull(jiggler.next(59 * SECOND));
        assertEquals(1, jiggler.secondsLeft(59 * SECOND));
        assertEquals(
                JigglePattern.SQUARE.steps(
                        settings.get(SettingDefs.JIGGLE_CUSTOM), Side.LEFT, new Random(0)),
                movementAt(60 * SECOND));
        assertNull(jiggler.next(119 * SECOND), "o intervalo conta do começo do movimento");
        assertEquals(4, movementAt(120 * SECOND).size());
    }

    @Test
    void aRandomIntervalStaysBetweenTheMinimumAndTheMaximum() {
        set(SettingDefs.JIGGLE_TIMING, JiggleTiming.RANDOM);
        set(SettingDefs.JIGGLE_MIN, 10);
        set(SettingDefs.JIGGLE_MAX, 20);
        boolean differ = false;
        long previous = -1;
        for (int i = 0; i < 200; i++) {
            long interval = jiggler.interval();
            assertTrue(interval >= 10 * SECOND && interval <= 20 * SECOND, "" + interval);
            differ |= previous >= 0 && interval != previous;
            previous = interval;
        }
        assertTrue(differ, "cada intervalo é sorteado");
        set(SettingDefs.JIGGLE_MAX, 10);
        assertEquals(10 * SECOND, jiggler.interval(), "mínimo igual ao máximo");
    }

    @Test
    void usingTheRemoteComputerRestartsTheCount() {
        jiggler.start(0);
        jiggler.activity(50 * SECOND);
        assertNull(jiggler.next(60 * SECOND));
        assertNotNull(jiggler.next(110 * SECOND));
        jiggler.activity(110 * SECOND);
        assertNull(jiggler.next(110 * SECOND), "o movimento em curso é abandonado");
    }

    @Test
    void stoppingDropsTheMovementInProgress() {
        jiggler.start(0);
        assertNotNull(jiggler.next(60 * SECOND));
        jiggler.stop();
        assertNull(jiggler.next(60 * SECOND));
        jiggler.start(60 * SECOND);
        assertNull(jiggler.next(60 * SECOND), "ligar de novo recomeça a contagem");
    }

    @Test
    void aNewIntervalCountsFromTheChange() {
        jiggler.start(0);
        set(SettingDefs.JIGGLE_INTERVAL, 5);
        jiggler.settingsChanged(30 * SECOND);
        assertNull(jiggler.next(34 * SECOND));
        assertNotNull(jiggler.next(35 * SECOND));
    }

    @Test
    void longStepsAreMadeLittleByLittleWithTheSameSum() { // RF-167
        set(SettingDefs.JIGGLE_PATTERN, JigglePattern.CUSTOM);
        set(SettingDefs.JIGGLE_CUSTOM, JigglePath.parse("125,-30"));
        jiggler.start(0);
        List<Point> steps = movementAt(60 * SECOND);
        int x = 0;
        int y = 0;
        for (Point p : steps) {
            assertTrue(Math.abs(p.x()) <= Jiggler.SPAN && Math.abs(p.y()) <= Jiggler.SPAN, "" + p);
            x += p.x();
            y += p.y();
        }
        assertEquals(6, steps.size(), "três partes na ida e três na volta");
        assertEquals(new Point(0, 0), new Point(x, y));
    }

    @Test
    void whatTheEdgeOfTheScreensCutIsMadeUpAtTheEnd() { // RF-167
        set(SettingDefs.JIGGLE_PATTERN, JigglePattern.CUSTOM);
        set(SettingDefs.JIGGLE_CUSTOM, JigglePath.parse("0,-30"));
        jiggler.start(0);
        Point up = jiggler.next(60 * SECOND);
        assertEquals(new Point(0, -30), up);
        jiggler.sent(up, new Point(0, -10)); // a 10 pixels do alto da tela
        Point down = jiggler.next(60 * SECOND);
        assertEquals(new Point(0, 30), down);
        jiggler.sent(down, down);
        assertEquals(new Point(0, -20), jiggler.next(60 * SECOND), "volta ao ponto de partida");
        jiggler.sent(new Point(0, -20), new Point(0, -20));
        assertNull(jiggler.next(60 * SECOND));
    }
}
