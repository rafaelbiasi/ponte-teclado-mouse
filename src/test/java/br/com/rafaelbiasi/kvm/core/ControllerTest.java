package br.com.rafaelbiasi.kvm.core;

import static br.com.rafaelbiasi.kvm.core.Bench.monitor;
import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.Settings;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ControllerTest {
    private static final Box FULL_HD = new Box(0, 0, 1920, 1080);
    private static final ScreenLayout STACKED =
            ScreenLayout.parse("0,0,1920,1080,1,principal;0,1080,1920,1080,1");
    private static final ScreenLayout SECONDARY_RIGHT =
            ScreenLayout.parse("0,0,1920,1080,1,principal;1920,0,1920,1080,1");

    /** Vai ao computador remoto pelo meio da borda. */
    private static void cross(Bench b) {
        Side side = b.settings.get(Settings.SIDE);
        b.cursor = new Point(960, 540);
        // Até 1 pixel além da borda: nada sobra para continuar no computador remoto.
        int d = FULL_HD.distanceToEdge(side, 960, 540) + 1;
        assertTrue(b.move(side.dx * d, side.dy * d));
        assertEquals(ControlState.REMOTE, b.controller.state());
    }

    @ParameterizedTest
    @EnumSource(Side.class)
    void crossesAndReturnsOnEverySide(Side side) { // CA-03, CA-10, CA-18
        Bench b = new Bench(Settings.SIDE, side);
        cross(b);
        assertTrue(b.hidden);
        Point p = b.controller.pointer().position();
        assertEquals(0, FULL_HD.distanceToEdge(side.opposite(), p.x(), p.y()));
        assertEquals(side.horizontal() ? 540 : 960, side.horizontal() ? p.y() : p.x(), 1);

        b.move(side.dx * 100, side.dy * 100);
        b.move(-side.dx * 100, -side.dy * 100);
        assertTrue(b.controller.capturing());
        b.move(-side.dx, -side.dy);
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertFalse(b.hidden);
        assertEquals(12, FULL_HD.distanceToEdge(side, b.cursor.x(), b.cursor.y()));
        assertTrue(b.controller.armed());

        assertFalse(
                b.move(side.dx * 50, side.dy * 50), "sem afastar 32 pixels não há nova travessia");
    }

    @Test
    void cornersAreExcluded() { // CA-04
        Bench b = new Bench();
        b.cursor = new Point(100, 100);
        assertFalse(b.move(-200, -200));
        assertFalse(b.move(-5, 0));
        assertFalse(b.move(0, 20));
        assertTrue(b.move(-1, 0));
    }

    @Test
    void pressedInputBlocksCrossing() { // CA-05, RF-33
        Bench b = new Bench();
        b.pressed = true;
        assertFalse(b.move(-3000, 0));
        assertFalse(b.controller.hint().isEmpty());
        b.pressed = false;
        assertTrue(b.move(-1, 0));
    }

    @Test
    void innerEdgesDependOnScope() { // CA-19, RF-23
        List<Monitor> two =
                List.of(monitor("A", 0, 0, 1920, 1080), monitor("B", 1920, 0, 1920, 1080));
        Bench all = new Bench(two);
        all.cursor = new Point(2500, 500);
        assertTrue(all.move(-700, 0), "atravessa mesmo saltando por cima da divisa");

        Bench outer = new Bench(two, Settings.PORTAL_SCOPE, PortalEdges.Scope.OUTER);
        outer.cursor = new Point(2500, 500);
        assertFalse(outer.move(-700, 0));
        assertEquals(1800, outer.cursor.x());
        assertTrue(outer.move(-1800, 0));
    }

    @Test
    void returnsToPrimaryMonitorAtProportionalHeight() { // CA-17
        Bench b =
                new Bench(
                        List.of(monitor("A", 0, 0, 1920, 1080), monitor("B", 1920, 0, 2560, 1440)));
        b.cursor = new Point(2000, 720);
        assertTrue(b.move(-81, 0));
        b.move(-100, 270);
        b.move(101, 0);
        assertEquals(12, b.cursor.x());
        assertEquals(810, b.cursor.y(), 2);
    }

    @Test
    void moveInTransitDoesNotUndoTheReturn() { // RF-59
        Bench b = new Bench();
        cross(b);
        Point parked = b.cursor;
        b.move(-100, 300);
        b.move(101, 0);
        Point returned = b.cursor;
        assertEquals(840, returned.y(), 1);
        assertTrue(
                b.controller.onMouseMove(parked.x() + 5, parked.y()),
                "calculado antes do reposicionamento");
        assertFalse(b.move(5, 0));
        assertEquals(new Point(returned.x() + 5, returned.y()), b.cursor);
    }

    @Test
    void dragHoldsReturnUntilRelease() { // CA-08, CA-09
        Bench b = new Bench();
        cross(b);
        b.move(-100, 0);
        assertTrue(b.controller.onButton(1, true));
        b.move(200, 0);
        assertTrue(b.controller.capturing());
        b.move(-10, 0);
        assertTrue(b.controller.onButton(1, false));
        assertTrue(b.controller.capturing(), "afastar da borda cancela o retorno");

        b.controller.onButton(1, true);
        b.move(200, 0);
        assertTrue(b.controller.onButton(1, false), "a soltura pertence ao computador remoto");
        assertFalse(b.controller.capturing());
        assertTrue(b.buttonsReleased());
    }

    @Test
    void emergencyReleasesEverythingAndHoldsWhatIsStillPressed() { // CA-11, RF-64, RF-65
        Bench b = new Bench();
        cross(b);
        b.key('A', 0x1E, true);
        b.controller.onButton(2, true);
        b.hotkeyDown(0x7B, 0x58);
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertFalse(b.controller.armed());
        assertFalse(b.hidden);
        assertEquals(Report.Keyboard.NEUTRAL, b.lastKeyboard());
        assertTrue(b.buttonsReleased());
        // Repetições e solturas não chegam ao computador local.
        assertTrue(b.key(0x7B, 0x58, true));
        assertTrue(b.key('A', 0x1E, true));
        assertTrue(b.key('A', 0x1E, false));
        assertTrue(b.controller.onButton(2, false));
        // Depois disso, tudo volta ao normal.
        assertFalse(b.key('A', 0x1E, true));
        assertFalse(b.controller.onButton(2, true));
    }

    @Test
    void lostReleaseDoesNotBlockTheKeyForever() {
        Bench b = new Bench();
        cross(b);
        b.key('A', 0x1E, true);
        b.controller.release("teste");
        b.now += 2_000_000_000L;
        assertFalse(b.key('A', 0x1E, true));
    }

    @Test
    void emergencyComboHasNoMeaningLocally() { // RF-64
        Bench b = new Bench();
        b.localModifiers = Hotkey.CTRL | Hotkey.ALT | Hotkey.SHIFT;
        assertFalse(b.key(0x7B, 0x58, true));
        assertTrue(b.controller.armed());
    }

    @Test
    void toggleWorksWithoutPortalsAndRestoresPointer() { // CA-23
        Bench b = new Bench();
        b.controller.arm(false);
        b.cursor = new Point(700, 300);
        b.hotkeyDown(0x7A, 0x57);
        assertFalse(b.controller.capturing(), "espera a soltura");
        b.hotkeyUp(0x7A, 0x57);
        assertTrue(b.controller.capturing());
        b.move(-50, 20);
        Point remote = b.controller.pointer().position();
        b.hotkeyDown(0x7A, 0x57);
        assertTrue(b.controller.capturing());
        b.hotkeyUp(0x7A, 0x57);
        assertFalse(b.controller.capturing());
        assertEquals(new Point(700, 300), b.cursor);
        b.hotkeyDown(0x7A, 0x57);
        b.hotkeyUp(0x7A, 0x57);
        assertTrue(b.controller.capturing());
        assertEquals(remote, b.controller.pointer().position());
    }

    @Test
    void ctrlAltDelIsExactAndRestoresHeldKeys() { // CA-24, RF-63
        Bench b = new Bench();
        cross(b);
        b.hotkeyDown(0x79, 0x44);
        assertEquals(
                List.of(
                        Report.Keyboard.NEUTRAL,
                        new Report.Keyboard(5, List.of()),
                        new Report.Keyboard(5, List.of(0x4C)),
                        Report.Keyboard.NEUTRAL,
                        new Report.Keyboard(7, List.of())),
                b.sent.subList(b.sent.size() - 5, b.sent.size()));
        b.hotkeyUp(0x79, 0x44);
        assertEquals(Report.Keyboard.NEUTRAL, b.lastKeyboard());

        Bench local = new Bench();
        local.hotkeyDown(0x79, 0x44);
        assertEquals(Report.Keyboard.NEUTRAL, local.last());
        assertFalse(local.controller.capturing());
    }

    @Test
    void keyboardFollowsThePhysicalKey() { // CA-07, RF-43 a RF-46
        Bench b = new Bench();
        cross(b);
        b.key(0xC1, 0x73, true);
        assertEquals(new Report.Keyboard(0, List.of(0x87)), b.last());
        int count = b.sent.size();
        b.key(0xC1, 0x73, true);
        assertEquals(count, b.sent.size(), "a repetição local não é transmitida");
        b.key(0xC1, 0x73, false);
        // AltGr: o Ctrl criado pelo Windows não é transmitido.
        assertTrue(b.key(0xA2, 0x21D, true));
        b.controller.onKey(new KeyInput(0xA5, 0x38, true, true));
        assertEquals(new Report.Keyboard(0x40, List.of()), b.last());
        b.controller.onKey(new KeyInput(0xA5, 0x38, true, false));
        // Sem correspondência: não é enviada nem age no local, mas conta como pressionada.
        count = b.sent.size();
        assertTrue(b.key(0x7C, 0x64, true));
        assertEquals(count, b.sent.size());
        b.move(-100, 0);
        b.move(110, 0);
        assertTrue(b.controller.capturing());
        assertTrue(b.key(0x7C, 0x64, false));
        assertFalse(b.controller.capturing());
    }

    @Test
    void remoteAdoptsLocalLocksOnArrival() { // RF-107
        Bench b = new Bench();
        b.locks = 2; // local: Caps; computador remoto: Num
        cross(b);
        assertEquals(
                List.of(
                        new Report.Keyboard(0, List.of(0x53)),
                        Report.Keyboard.NEUTRAL,
                        new Report.Keyboard(0, List.of(0x39)),
                        Report.Keyboard.NEUTRAL),
                b.sent.subList(b.sent.size() - 4, b.sent.size()));
        b.advance(100);
        assertEquals(2, b.locks, "o computador remoto ainda não informou o resultado");
        b.leds = 2;
        b.advance(100);
        assertEquals(2, b.locks);
    }

    @Test
    void localLocksFollowTheRemote() { // RF-107
        Bench b = new Bench();
        b.locks = 5; // o computador remoto não aceita Scroll Lock
        cross(b);
        b.advance(1000);
        assertEquals(5, b.locks);
        b.key(0x14, 0x3A, true);
        b.key(0x14, 0x3A, false);
        b.leds = 3;
        b.advance(100);
        assertEquals(7, b.locks);
        b.leds = 1;
        b.controller.release("teste");
        assertEquals(5, b.locks, "a última mudança vale na volta");

        Bench off = new Bench(Settings.SYNC_LOCKS, false);
        off.locks = 2;
        cross(off);
        off.leds = 5;
        off.advance(100);
        assertEquals(2, off.locks);
        assertTrue(
                off.sent.stream()
                        .noneMatch(r -> r instanceof Report.Keyboard k && !k.keys().isEmpty()));
    }

    @Test
    void limitsSixSimultaneousKeys() { // RF-45
        Bench b = new Bench();
        cross(b);
        for (int i = 0; i < 8; i++) {
            assertTrue(b.key('0' + i, 0x02 + i, true));
        }
        assertEquals(6, b.lastKeyboard().keys().size());
        for (int i = 0; i < 8; i++) {
            b.key('0' + i, 0x02 + i, false);
        }
        assertEquals(Report.Keyboard.NEUTRAL, b.lastKeyboard());
    }

    @Test
    void mediaKeysAndSideButtons() { // CA-26, RF-39, RF-47
        Bench b = new Bench();
        cross(b);
        assertTrue(b.key(0xAF, 0, true));
        assertEquals(new Report.Media(1), b.last());
        b.controller.onButton(8, true);
        assertEquals(new Report.Media(1 | KeyMap.MEDIA_BACK), b.last());
        b.key(0xAF, 0, false);
        b.controller.onButton(8, false);
        assertEquals(Report.Media.NEUTRAL, b.last());
        b.set(Settings.MEDIA_TARGET, Settings.MediaTarget.LOCAL);
        assertFalse(b.key(0xAF, 0, true));
        assertFalse(b.key(0xAF, 0, false));
    }

    @Test
    void wheelAccumulatesFractions() { // RF-38, RF-39
        Bench b = new Bench();
        cross(b);
        int count = b.sent.size();
        b.controller.onWheel(60);
        assertEquals(count, b.sent.size());
        b.controller.onWheel(60);
        assertEquals(1, ((Report.Absolute) b.last()).wheel());
        b.key('A', 0x1E, true);
        b.controller.onHorizontalWheel(120);
        List<Report> tail = b.sent.subList(b.sent.size() - 3, b.sent.size());
        assertEquals(new Report.Keyboard(2, List.of(4)), tail.get(0));
        assertEquals(-1, ((Report.Absolute) tail.get(1)).wheel());
        assertEquals(new Report.Keyboard(0, List.of(4)), tail.get(2));
    }

    @Test
    void sensitivityAccumulatesFractions() { // RF-35
        Bench b = new Bench(Settings.SENSITIVITY, 0.1);
        cross(b);
        int x = b.controller.pointer().position().x();
        for (int i = 0; i < 100; i++) {
            b.move(-1, 0);
        }
        assertEquals(x - 10, b.controller.pointer().position().x());
    }

    @Test
    void typedCharactersBecomeKeysAndAreNotLogged() { // RF-55, RF-91
        Bench b = new Bench();
        cross(b);
        assertTrue(b.controller.onKey(new KeyInput(KeyInput.VK_PACKET, '?', false, true)));
        assertEquals(new Report.Keyboard(2, List.of(0x87)), b.sent.get(b.sent.size() - 2));
        assertEquals(Report.Keyboard.NEUTRAL, b.last());
        assertTrue(b.controller.onKey(new KeyInput(KeyInput.VK_PACKET, '中', false, true)));
        assertFalse(b.log.text().contains("中"));
    }

    @Test
    void failureReturnsControlAndReconnectionRestoresPortals() { // CA-12, CA-13, RF-14, RF-15
        Bench b = new Bench();
        cross(b);
        b.controller.fail("cabo removido");
        assertFalse(b.controller.capturing());
        assertFalse(b.hidden);
        assertEquals(ControlState.FAILED, b.controller.state());
        b.controller.afterFailure();
        b.controller.fail("ainda sem cabo");
        b.controller.attach(b);
        assertTrue(b.controller.armed());
        assertEquals(ControlState.LOCAL, b.controller.state());

        b.controller.arm(false);
        b.controller.fail("outra falha");
        b.controller.afterFailure();
        b.controller.attach(b);
        assertFalse(b.controller.armed(), "o usuário havia desarmado");

        b.controller.detach(false);
        b.controller.attach(b);
        assertTrue(b.controller.armed(), "nova conexão");
    }

    @Test
    void unhealthySinkNeverTakesControl() {
        Bench b = new Bench();
        b.healthy = false;
        assertFalse(b.move(-3000, 0));
        assertFalse(b.controller.capturing());
        assertFalse(b.hidden);
    }

    @Test
    void monitorChangeDisarms() { // CA-14
        Bench b = new Bench();
        cross(b);
        b.controller.monitorsChanged(List.of(monitor("B", 0, 0, 1280, 1024)));
        assertFalse(b.controller.capturing());
        assertFalse(b.controller.armed());
        assertTrue(b.controller.healthy());
    }

    @Test
    void sessionChangeSuspendsAndRestoresPortals() { // CA-21, RF-67
        Bench b = new Bench();
        cross(b);
        b.session = false;
        b.controller.sessionEvent("bloqueada");
        assertFalse(b.controller.capturing());
        b.advance(5000);
        assertFalse(b.controller.armed());
        b.controller.monitorsChanged(List.of(monitor("RDP", 0, 0, 1600, 900)));
        b.session = true;
        b.advance(1000);
        assertTrue(b.controller.armed());
        b.controller.monitorsChanged(List.of(monitor("RDP", 0, 0, 1920, 1080)));
        assertTrue(b.controller.armed(), "mudança causada pela troca de sessão");
    }

    @Test
    void connectingArmsThePortals() { // RF-05
        Bench b = new Bench();
        assertTrue(b.controller.armed());
        assertEquals(ControlState.LOCAL, b.controller.state());
    }

    @Test
    void geometryChangesOnlyWithLocalControl() { // RF-84
        Bench b = new Bench();
        cross(b);
        b.controller.onButton(1, true);
        b.set(Settings.SCREENS, STACKED);
        b.controller.settingsChanged();
        assertTrue(b.controller.pointer().layout().single());
        b.controller.release("teste");
        assertFalse(b.controller.pointer().layout().single());
        assertTrue(b.buttonsReleased());
    }

    // ------------------------------------------------------------ várias telas

    @Test
    void secondScreenUsesOnlyRelativeMessages() { // CA-31, RF-99
        Bench b = new Bench(Settings.SCREENS, STACKED);
        b.cursor = new Point(960, 540);
        assertTrue(b.move(-3000, 0));
        b.move(-500, 0);
        b.move(0, 700);
        assertFalse(b.controller.pointer().exact());
        int from = b.sent.size();
        b.controller.onButton(1, true);
        b.controller.onButton(1, false);
        b.controller.onWheel(120);
        b.move(-30, 40);
        b.hotkeyDown(0x7B, 0x58);
        assertTrue(
                b.sent.subList(from, b.sent.size()).stream()
                        .noneMatch(Report.Absolute.class::isInstance));
        assertTrue(b.buttonsReleased());
    }

    @Test
    void dragCrossesScreensWithoutReleasing() { // CA-32
        Bench b = new Bench(Settings.SCREENS, STACKED);
        b.cursor = new Point(960, 200); // chega à tela principal, na altura 400 de 2160
        b.move(-3000, 0);
        b.move(-500, 0);
        b.controller.onButton(1, true);
        int from = b.sent.size() - 1;
        b.move(0, 900);
        assertTrue(b.controller.pointer().position().y() > 1080);
        b.move(0, -900);
        assertTrue(
                b.sent.subList(from, b.sent.size()).stream()
                        .allMatch(r -> r instanceof Report.Relative d && d.buttons() == 1));
        b.controller.onButton(1, false);
        assertFalse(b.controller.pointer().exact());
        b.move(1, 0);
        assertTrue(b.controller.pointer().exact(), "corrigida no movimento seguinte");
        assertInstanceOf(Report.Absolute.class, b.last());
    }

    @Test
    void entersAndLeavesThroughTheScreenFacingThePortal() { // CA-34, RF-101
        Bench b = new Bench(Settings.SCREENS, SECONDARY_RIGHT);
        cross(b);
        assertEquals(
                new Point(3839, 540),
                b.controller.pointer().position(),
                "na borda de retorno, não na divisa entre as telas");
        b.move(-100, 0);
        b.move(100, 0);
        assertEquals(new Point(3839, 540), b.controller.pointer().position());
        b.move(50, 0);
        assertTrue(b.controller.capturing());
        b.move(1, 0);
        assertFalse(b.controller.capturing());
        assertInstanceOf(
                Report.Relative.class,
                b.last(),
                "soltar tudo não puxa o ponteiro para a principal");
    }

    /** Monitor 2 acima e à direita; telas do computador remoto empilhadas. */
    @Test
    void everyExitArrivesProportionallyAndReturnsToThePrimaryAtTheSameHeight() { // RF-34, RF-59
        for (int startX : new int[] {1000, 3000}) {
            Bench b =
                    new Bench(
                            List.of(
                                    monitor("A", 0, 0, 2560, 1080),
                                    monitor("B", 2560, -1080, 1920, 1080)),
                            Settings.SCREENS,
                            ScreenLayout.parse(
                                    "1920,-1080,1920,1080,1,principal;1920,0,1920,1080,1"));
            int top = startX < 2560 ? 0 : -1080;
            b.cursor = new Point(startX, top + 800);
            int left = startX < 2560 ? 0 : 2560;
            assertTrue(b.move(left - startX - 1, 0));
            // 800 de 1080 equivale a 1601 de 2160: a tela de baixo, que não é a principal.
            assertEquals(new Point(3839, 521), b.controller.pointer().position());
            b.move(-100, 0);
            b.move(151, 0); // com o empurrão adicional do RF-101
            assertFalse(b.controller.capturing());
            assertEquals(new Point(12, 800), b.cursor);
        }
    }

    @Test
    void recenterWaitsForButtons() { // CA-35
        Bench b = new Bench(Settings.SCREENS, SECONDARY_RIGHT);
        cross(b);
        b.move(500, 0);
        b.controller.onButton(1, true);
        b.controller.recenter();
        assertFalse(b.controller.pointer().exact());
        b.controller.onButton(1, false);
        assertTrue(b.controller.pointer().exact());
        assertEquals(new Point(960, 540), b.controller.pointer().position());
    }

    @Test
    void finishedCalibrationVisitsEveryScreenAndEndsOnPrimary() { // CA-36, RF-102
        Bench b =
                new Bench(
                        Settings.SCREENS,
                        ScreenLayout.parse(
                                "0,0,1920,1080,1,principal;1920,0,2560,1440,1;-1280,100,1280,720,1"));
        b.controller.startCalibration();
        b.controller.endCalibration(true);
        b.advance(0);
        assertEquals(new Point(3200, 720), b.controller.pointer().position());
        b.advance(1000);
        assertEquals(new Point(-640, 460), b.controller.pointer().position());
        b.advance(1000);
        assertEquals(new Point(960, 540), b.controller.pointer().position());
    }

    @Test
    void portalsStayArmedButDoNotWorkDuringCalibration() { // RF-102
        Bench b = new Bench();
        assertTrue(b.controller.calibrationAllowed());
        b.controller.startCalibration();
        assertTrue(b.controller.armed());
        b.cursor = new Point(960, 540);
        assertFalse(b.move(-961, 0));
        assertEquals(ControlState.LOCAL, b.controller.state());
        b.controller.endCalibration(false);
        assertEquals(
                b.controller.pointer().layout().restPoint(Side.LEFT),
                b.controller.pointer().position());
        cross(b);
    }

    @Test
    void calibrationNeedsLocalControl() { // RF-102
        Bench b = new Bench();
        cross(b);
        assertFalse(b.controller.calibrationAllowed());
        int before = b.sent.size();
        b.controller.calibrationStep(Calibration.of(b.controller.pointer().layout(), 0), 100);
        assertEquals(before, b.sent.size());
    }

    // ------------------------------------------------------------ acesso remoto

    @Test
    void followingSourceNeverRunsOutOfRoom() { // CA-22, RF-52
        Bench b = new Bench();
        cross(b);
        int start = b.controller.pointer().position().x();
        b.controller.onPosition(7, 0, 540); // o primeiro evento provoca o reposicionamento
        Point center = b.cursor;
        assertEquals(960, center.x(), 1);
        b.controller.onPosition(7, center.x() - 20, center.y() + 5); // a fonte acompanhou
        assertEquals(start - 20, b.controller.pointer().position().x());
        for (int i = 0; i < 10 && b.controller.pointer().position().x() > 0; i++) {
            b.controller.onPosition(7, b.cursor.x() - 490, b.cursor.y());
            b.controller.onPosition(7, b.cursor.x(), b.cursor.y());
        }
        assertEquals(0, b.controller.pointer().position().x());
    }

    @Test
    void fixedSourceFallsBackToProportional() { // RF-53, RF-54
        Bench b = new Bench();
        cross(b);
        for (int i = 1; i < 20; i++) {
            b.now += 100_000_000;
            b.controller.onPosition(7, i, 540);
        }
        assertEquals(19, b.controller.pointer().position().x(), 1);
        for (Point corner :
                List.of(
                        new Point(0, 0),
                        new Point(0, 1079),
                        new Point(1900, 1079),
                        new Point(1900, 0))) {
            b.controller.onPosition(7, corner.x(), corner.y());
            assertEquals(corner, b.controller.pointer().position());
        }
        b.controller.onPosition(7, 1919, 300);
        assertFalse(b.controller.capturing());
        assertEquals(new Point(1919, 300), b.cursor, "reaparece onde a fonte indica");
    }

    @Test
    void proportionalReachesAllScreens() {
        Bench b =
                new Bench(Settings.SCREENS, STACKED, Settings.MOTION_MODE, MotionMode.PROPORTIONAL);
        cross(b);
        b.controller.onPosition(7, 100, 1000);
        assertEquals(new Point(100, 2001), b.controller.pointer().position());
        b.controller.onPosition(7, 100, 100);
        assertTrue(b.controller.pointer().exact());
        b.controller.onPosition(7, 1919, 1000);
        assertFalse(b.controller.capturing());
    }

    @Test
    void returnLogsMotionIntervalsOfTheRemotePeriod() { // RF-133, CA-46
        Bench b = new Bench();
        b.motionTimes = new MotionTimes.Summary(500, 1.0, 2.0);
        cross(b);
        b.motionTimes = new MotionTimes.Summary(1234, 6.4, 9.86);
        b.move(-100, 0);
        b.move(3000, 0);
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertTrue(
                b.log.text()
                        .contains(
                                "Movimentos enviados: 1234 intervalos, 99% até 6,4 ms, maior 9,9 ms."),
                b.log.text());
        assertFalse(b.log.text().contains("500 intervalos"), "o que veio antes da ida não conta");
    }
}
