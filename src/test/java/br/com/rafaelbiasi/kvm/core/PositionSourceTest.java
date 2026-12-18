package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import org.junit.jupiter.api.Test;

/** Fontes de posição durante o controle do computador remoto (RF-52 a RF-54). */
class PositionSourceTest {
    private static final Box ORIGIN = new Box(0, 0, 1920, 1080);
    private static final long MILLI = 1_000_000L;

    private final Bench b = new Bench();
    private final PositionSource source = new PositionSource(b, b.settings, b.log);

    /** Posições de uma fonte que não acompanha o reposicionamento, a cada 100 ms. */
    private PositionSource.Motion fixed(int events, int x) {
        PositionSource.Motion m = null;
        for (int i = 1; i <= events; i++) {
            b.now += 100 * MILLI;
            m = source.next(7, new Point(x + i, 540));
        }
        return m;
    }

    @Test
    void positionsBecomeDisplacementsFromTheTouch() {
        source.start(new Point(100, 500));
        assertEquals(new PositionSource.Motion(5, -3), source.next(7, new Point(105, 497)));
        assertEquals(new PositionSource.Motion(-5, 0), source.next(7, new Point(100, 497)));
        assertEquals(new Point(100, 497), source.last());
    }

    @Test
    void anotherSourceStartsFromWhereItIs() {
        source.start(new Point(100, 500));
        source.next(7, new Point(110, 500));
        assertEquals(
                new PositionSource.Motion(0, 0),
                source.next(8, new Point(1500, 900)),
                "sem salto ao trocar de fonte");
        assertEquals(new PositionSource.Motion(1, 1), source.next(8, new Point(1501, 901)));
    }

    @Test
    void theProportionalModeFollowsEverySource() { // RF-52
        b.set(SettingDefs.MOTION_MODE, MotionMode.PROPORTIONAL);
        source.start(new Point(100, 500));
        assertNull(source.next(7, new Point(105, 500)));
        assertFalse(source.evaluating());
    }

    @Test
    void thePointerMovesBackToTheCenterOnlyAwayFromIt() { // RF-52
        source.keepRoom(new Point(960 + 480, 540 + 270), ORIGIN);
        assertEquals(new Point(1000, 500), b.cursor, "ainda há espaço");
        source.keepRoom(new Point(1500, 540), ORIGIN);
        assertEquals(new Point(961, 540), b.cursor);
        b.cursor = new Point(5, 5);
        source.keepRoom(new Point(5, 5), ORIGIN);
        assertEquals(new Point(5, 5), b.cursor, "o reposicionamento anterior ainda não foi visto");
    }

    @Test
    void aSourceThatJumpsToTheCenterFollowsTheWarp() { // RF-52
        source.start(new Point(100, 540));
        source.next(7, new Point(100, 540));
        assertTrue(source.evaluating());
        source.keepRoom(new Point(100, 540), ORIGIN);
        assertEquals(
                new PositionSource.Motion(-11, 0),
                source.next(7, new Point(950, 540)),
                "o salto não é deslocamento");
        assertFalse(source.evaluating());
        assertFalse(source.refusesWarp());
        // A próxima recolocação alterna o pixel, para o sistema sempre propagá-la.
        source.next(7, new Point(100, 540));
        source.keepRoom(new Point(100, 540), ORIGIN);
        assertEquals(new Point(960, 540), b.cursor);
    }

    @Test
    void aSourceThatIgnoresTheWarpFallsBackToProportional() { // RF-53, RF-54
        source.start(new Point(100, 540));
        source.next(7, new Point(100, 540));
        source.keepRoom(new Point(100, 540), ORIGIN);
        assertNotNull(fixed(7, 100), "ainda em avaliação");
        assertTrue(source.evaluating());
        assertNull(fixed(1, 107));
        assertTrue(b.log.last().endsWith(Texts.get("position.proportional")));
        assertTrue(source.refusesWarp());
        assertFalse(source.evaluating());
        assertNull(source.next(7, new Point(300, 540)), "a decisão vale para a fonte");
        source.forget();
        assertNotNull(source.next(7, new Point(301, 540)), "esquecida, é avaliada de novo");
        assertTrue(source.evaluating());
    }

    @Test
    void aSourceKnownToFollowGetsMoreTime() { // RF-52, RF-53
        source.start(new Point(100, 540));
        source.next(7, new Point(100, 540));
        source.keepRoom(new Point(100, 540), ORIGIN);
        source.next(7, new Point(950, 540));
        source.next(7, new Point(100, 540));
        source.keepRoom(new Point(100, 540), ORIGIN);
        assertNotNull(fixed(10, 100), "1 s sem acompanhar ainda não basta");
        b.now += 1500 * MILLI;
        assertNull(source.next(7, new Point(200, 540)));
        assertTrue(source.refusesWarp());
    }

    @Test
    void theDisplacementModeNeverFallsBack() { // RF-52
        b.set(SettingDefs.MOTION_MODE, MotionMode.DISPLACEMENT);
        source.start(new Point(100, 540));
        source.next(7, new Point(100, 540));
        source.keepRoom(new Point(100, 540), ORIGIN);
        assertEquals(new PositionSource.Motion(1, 0), fixed(20, 100));
        assertFalse(source.evaluating());
        assertFalse(source.refusesWarp());
    }

    @Test
    void theProportionalPositionIsKeptInsideTheOrigin() { // RF-53
        source.start(new Point(100, 540));
        source.moveTo(new Point(0, 540));
        assertEquals(new Point(0, 540), source.last());
    }
}
