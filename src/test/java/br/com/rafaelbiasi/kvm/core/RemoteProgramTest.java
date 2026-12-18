package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.config.Reach;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/** O programa do computador remoto visto pelo controle (seção 4.18, RF-120 a RF-131). */
class RemoteProgramTest {
    private static final ScreenLayout SINGLE = ScreenLayout.parse("0,0,1920,1080,1,principal");
    private static final long MILLI = 1_000_000L;
    private static final long WAIT = 300 * MILLI;
    private static final Glow.Look LOOK = new Glow.Look(0x3399FF, 50, 8);

    private final Settings settings = new Settings(null);
    private final EventLog log = new EventLog();
    private final RemoteProgram program = new RemoteProgram(settings, log);
    private final ControllerChannelTest.FakeChannel ch = new ControllerChannelTest.FakeChannel();
    private final ControllerChannelTest.FakeChannel other = new ControllerChannelTest.FakeChannel();
    private final RemotePointer pointer =
            new RemotePointer(SINGLE, Side.RIGHT, false, ButtonMode.AUTO);
    private long now = 1_000_000_000_000L;

    private static RemoteInfo info(ScreenLayout layout, boolean positions, boolean locked) {
        return new RemoteInfo(
                layout, List.of(), "Windows 11", 10, false, false, locked, true, positions);
    }

    private <T> void set(Setting<T> s, T value) {
        try {
            settings.set(s, value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Conectado, com a posição real informada e em uso. */
    private void tracking() {
        program.changed(ch, info(SINGLE, true, false), now, true);
        program.entering(now);
        assertTrue(program.position(ch, new Point(500, 500), 0, true, now, pointer));
        program.track(pointer, true, now);
        assertTrue(pointer.tracking());
    }

    @Test
    void withoutTheProgramTheConfiguredScreensAreUsed() { // RF-124
        assertFalse(program.present());
        assertNull(program.info());
        assertEquals(settings.get(SettingDefs.SCREENS), program.layout());
        assertFalse(program.absoluteReachesAll());
        set(SettingDefs.ABSOLUTE_REACH, Reach.ALL);
        assertTrue(program.absoluteReachesAll());
        assertFalse(program.positionsAvailable());
    }

    @Test
    void theInformedScreensReplaceTheConfiguredOnes() { // RF-124
        RemoteInfo informed =
                new RemoteInfo(
                        SINGLE, List.of(), "Windows 11", 10, false, false, false, false, true);
        set(SettingDefs.ABSOLUTE_REACH, Reach.ALL);
        assertTrue(program.changed(ch, informed, now, false));
        assertTrue(program.present());
        assertSame(informed, program.info());
        assertEquals(SINGLE, program.layout());
        assertFalse(program.absoluteReachesAll(), "vale o informado pelo computador remoto");
        assertTrue(program.positionsAvailable());
    }

    @Test
    void invalidScreensAreWarnedOnceAndTheConfiguredOnesAreUsed() { // RF-124
        program.changed(ch, info(null, true, false), now, false);
        assertTrue(log.last().endsWith(Texts.get("program.invalidScreens")));
        assertEquals(settings.get(SettingDefs.SCREENS), program.layout());
        assertFalse(program.positionsAvailable(), "sem telas válidas, a posição real não serve");
        int lines = log.text().split("\n").length;
        program.changed(ch, info(null, false, false), now, false);
        assertEquals(lines, log.text().split("\n").length, "o aviso não se repete");
        program.changed(ch, info(SINGLE, true, false), now, false);
        program.changed(ch, info(null, true, false), now, false);
        assertEquals(lines + 1, log.text().split("\n").length, "voltou a ser inválido");
    }

    @Test
    void theLossOfAChannelNoLongerInUseIsIgnored() {
        program.changed(ch, info(SINGLE, true, false), now, false);
        assertFalse(program.changed(other, null, now, false));
        assertTrue(program.present());
        assertTrue(program.changed(ch, null, now, false));
        assertFalse(program.present());
        assertNull(program.info());
    }

    @Test
    void aProgramThatConnectsDuringControlIsToldSo() { // RF-120
        program.changed(ch, info(SINGLE, true, false), now, true);
        assertEquals(List.of(true), ch.control);
        program.changed(ch, info(SINGLE, false, false), now, true);
        assertEquals(List.of(true), ch.control, "só na conexão");
        program.controlActive(false);
        assertEquals(List.of(true, false), ch.control);
    }

    @Test
    void withoutTheProgramNothingIsAskedOfIt() { // seção 1.1
        program.controlActive(true);
        program.glow(Side.LEFT, LOOK, 1, new Point(0, 0), 255);
        assertFalse(program.returnGlow(Side.LEFT, LOOK, 100));
        program.changed(ch, info(SINGLE, true, false), now, false);
        program.forget();
        assertFalse(program.present());
        program.controlActive(true);
        assertEquals(List.of(), ch.control);
    }

    @Test
    void theReturnGlowNeedsTheRealPosition() { // RF-152
        ch.glowsItself = true;
        program.changed(ch, info(SINGLE, false, false), now, false);
        assertFalse(program.returnGlow(Side.LEFT, LOOK, 100));
        assertTrue(program.returnGlow(Side.LEFT, LOOK, 0), "apagar sempre pode");
        program.changed(ch, info(SINGLE, true, false), now, false);
        assertTrue(program.returnGlow(Side.LEFT, LOOK, 100));
        assertEquals(List.of(0, 100), ch.returnReaches);
    }

    @Test
    void positionsFromAnotherChannelAreIgnored() { // RF-127
        program.changed(ch, info(SINGLE, true, false), now, false);
        assertFalse(program.position(other, new Point(1, 1), 0, true, now, pointer));
        program.changed(ch, null, now, false);
        assertFalse(program.position(ch, new Point(1, 1), 0, true, now, pointer), "sem o programa");
    }

    @Test
    void positionsBeforeThePlacementAreIgnoredUntilTheWaitEnds() { // RF-130
        tracking();
        program.place(new Point(100, 100), pointer, now);
        assertEquals(List.of(new Point(100, 100)), ch.places);
        assertTrue(program.placePending());
        assertEquals(new Point(100, 100), pointer.position());
        assertFalse(program.position(ch, new Point(900, 900), 0, true, now + MILLI, pointer));
        assertEquals(new Point(100, 100), pointer.position(), "a posição antiga não vale");
        assertTrue(program.position(ch, new Point(101, 100), 1, true, now + MILLI, pointer));
        assertFalse(program.placePending());
        assertEquals(new Point(101, 100), pointer.position());
    }

    @Test
    void anUnansweredPlacementExpires() { // RF-130
        tracking();
        program.place(new Point(100, 100), pointer, now);
        program.expirePlace(now + WAIT);
        assertTrue(program.placePending());
        program.expirePlace(now + WAIT + 1);
        assertFalse(program.placePending());
        assertTrue(program.position(ch, new Point(900, 900), 0, true, now + WAIT + 2, pointer));
    }

    @Test
    void anOldEchoIsAcceptedAfterTheWait() { // RF-130
        tracking();
        program.place(new Point(100, 100), pointer, now);
        assertTrue(program.position(ch, new Point(900, 900), 0, true, now + WAIT, pointer));
        assertFalse(program.placePending());
    }

    @Test
    void theRealPositionIsUsedWhileItArrives() { // RF-127, RF-129
        tracking();
        assertTrue(log.last().endsWith(Texts.get("program.realPosition")));
        program.track(pointer, true, now + WAIT);
        assertTrue(pointer.tracking());
        program.track(pointer, true, now + WAIT + 1);
        assertFalse(pointer.tracking(), "deixou de chegar");
        assertTrue(log.last().endsWith(Texts.get("program.realPositionLost")));
        assertTrue(program.position(ch, new Point(600, 500), 0, true, now + WAIT + 2, pointer));
        program.track(pointer, true, now + WAIT + 2);
        assertTrue(pointer.tracking(), "voltou a chegar");
    }

    @Test
    void outsideTheControlOldPositionsStillCount() { // RF-129
        program.changed(ch, info(SINGLE, true, false), now, false);
        program.position(ch, new Point(500, 500), 0, true, now, pointer);
        String before = log.last();
        program.track(pointer, false, now + 10 * WAIT);
        assertTrue(pointer.tracking());
        assertEquals(before, log.last(), "fora do controle, nada é registrado");
    }

    @Test
    void anUnavailablePositionStopsTheTracking() { // RF-129
        tracking();
        assertTrue(program.position(ch, new Point(900, 900), 0, false, now, pointer));
        assertEquals(new Point(500, 500), pointer.position(), "não corrige a estimativa");
        program.track(pointer, true, now);
        assertFalse(pointer.tracking());
    }

    @Test
    void theLockScreenUsesTheEstimate() { // RF-129
        tracking();
        program.changed(ch, info(SINGLE, true, true), now, true);
        program.track(pointer, true, now);
        assertFalse(pointer.tracking());
    }

    @Test
    void trackingStartsOnlyWithoutButtons() { // RF-127
        program.changed(ch, info(SINGLE, true, false), now, true);
        program.position(ch, new Point(500, 500), 0, true, now, pointer);
        pointer.button(1, true);
        program.track(pointer, true, now);
        assertFalse(pointer.tracking(), "a troca no meio de um arrasto o desfaria");
        pointer.button(1, false);
        program.track(pointer, true, now);
        assertTrue(pointer.tracking());
    }

    @Test
    void aProportionalSourceStopsTheTrackingUntilTheNextControl() { // RF-129, seção 4.17
        tracking();
        assertTrue(program.startProportional());
        assertFalse(program.startProportional(), "só a primeira vez é novidade");
        program.track(pointer, true, now);
        assertFalse(pointer.tracking());
        program.entering(now);
        program.track(pointer, true, now);
        assertTrue(pointer.tracking());
    }

    @Test
    void losingTheProgramForgetsThePosition() { // seção 1.1
        tracking();
        program.place(new Point(100, 100), pointer, now);
        program.changed(ch, null, now, true);
        assertFalse(program.placePending());
        program.track(pointer, true, now);
        assertFalse(pointer.tracking());
        assertFalse(program.position(ch, new Point(1, 1), 0, true, now, pointer));
    }
}
