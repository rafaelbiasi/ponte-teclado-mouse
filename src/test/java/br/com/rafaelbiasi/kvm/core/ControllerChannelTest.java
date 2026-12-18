package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Regras do controle com o programa do computador remoto (RF-123 a RF-131). */
class ControllerChannelTest {
    private static final ScreenLayout SINGLE = ScreenLayout.parse("0,0,1920,1080,1,principal");
    private static final ScreenLayout STACKED =
            ScreenLayout.parse("0,0,1920,1080,1,principal;0,1080,1920,1080,1");

    /** Canal simulado: guarda os pedidos de posicionamento e os avisos de controle. */
    static final class FakeChannel implements RemoteChannel {
        final List<Point> places = new ArrayList<>();
        final List<Boolean> control = new ArrayList<>();

        /** Pedidos de brilho: ponto de passagem e intensidade, de 0 a 255. */
        final List<Point> glowSpots = new ArrayList<>();

        final List<Integer> glowLevels = new ArrayList<>();
        Side glowFacing;
        Glow.Look glowLook;

        /** Telas de chegada do último brilho pedido (RF-155). */
        int glowEntry;

        /** O programa acende o próprio brilho de retorno (RF-152). */
        boolean glowsItself;

        /** Alcances do brilho de retorno pedidos, a cada mudança. */
        final List<Integer> returnReaches = new ArrayList<>();

        /** Chegadas destacadas pedidas: a borda, o ponto e a cor. */
        final List<List<Object>> arrivals = new ArrayList<>();

        @Override
        public void arrival(Side facing, Point at, int rgb) {
            arrivals.add(List.of(facing, at, rgb));
        }

        @Override
        public int place(Point p) {
            places.add(p);
            return places.size();
        }

        @Override
        public void controlActive(boolean active) {
            control.add(active);
        }

        @Override
        public void glow(Side facing, Glow.Look look, int entry, Point spot, int level) {
            glowFacing = facing;
            glowLook = look;
            glowEntry = entry;
            glowSpots.add(spot);
            glowLevels.add(level);
        }

        @Override
        public boolean returnGlow(Side facing, Glow.Look look, int reach) {
            if (!glowsItself) {
                return false;
            }
            glowFacing = facing;
            glowLook = look;
            if (returnReaches.isEmpty() || returnReaches.getLast() != reach) {
                returnReaches.add(reach);
            }
            return true;
        }
    }

    private final Bench b = new Bench();
    private final FakeChannel ch = new FakeChannel();
    private final Side side = b.settings.get(SettingDefs.SIDE);

    private static RemoteInfo info(ScreenLayout layout, boolean positions, boolean locked) {
        return new RemoteInfo(
                layout, List.of(), "Windows 11", 10, false, false, locked, false, positions);
    }

    private void connect(ScreenLayout layout, boolean positions) {
        b.controller.channelChanged(ch, info(layout, positions, false));
    }

    private void cross() {
        b.cursor = new Point(960, 540);
        int d = new Box(0, 0, 1920, 1080).distanceToEdge(side, 960, 540) + 1;
        assertTrue(b.move(side.dx * d, side.dy * d));
        assertEquals(ControlState.REMOTE, b.controller.state());
    }

    /** Ponto da borda de retorno da tela remota. */
    private static Point returnEdge(Side side) {
        return new Box(0, 0, 1920, 1080).atFraction(side.opposite(), 0, 0.5);
    }

    @Test
    void informedScreensReplaceTheConfiguredOnesWhileTheProgramAnswers() { // RF-124
        connect(STACKED, false);
        assertEquals(STACKED, b.controller.pointer().layout());
        b.controller.channelChanged(ch, null);
        assertEquals(b.settings.get(SettingDefs.SCREENS), b.controller.pointer().layout());
    }

    @Test
    void screensChangingDuringControlKeepTheControl() { // RF-126
        connect(SINGLE, false);
        cross();
        connect(STACKED, false);
        assertEquals(ControlState.REMOTE, b.controller.state());
        assertTrue(b.controller.capturing());
        assertEquals(STACKED, b.controller.pointer().layout());
        assertTrue(b.log.text().contains("o controle continua"));
    }

    @Test
    void losingTheProgramDuringControlIsNotAFailure() { // seção 1.1
        connect(SINGLE, true);
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        cross();
        b.controller.channelChanged(ch, null);
        assertEquals(ControlState.REMOTE, b.controller.state());
        assertTrue(b.controller.healthy());
        assertFalse(b.controller.pointer().tracking());
    }

    @Test
    void controlIsReportedToTheProgram() { // RF-120
        connect(SINGLE, false);
        cross();
        b.move(side.dx * 100, side.dy * 100);
        b.move(-side.dx * 3000, -side.dy * 3000);
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertEquals(List.of(true, false), ch.control);
    }

    @Test
    void withRealPositionOnlyRelativeMessagesAreSent() { // RF-127, RF-130
        connect(SINGLE, true);
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        int before = b.sent.size();
        cross();
        assertTrue(b.controller.pointer().tracking());
        assertEquals(List.of(returnEdge(side)), ch.places, "a chegada é pedida ao programa");
        b.controller.onButton(1, true);
        b.controller.onButton(1, false);
        b.move(side.dx * 40, side.dy * 40);
        assertTrue(
                b.sent.subList(before, b.sent.size()).stream()
                        .noneMatch(Report.Absolute.class::isInstance));
    }

    @Test
    void returnsAsSoonAsTheRealPointerIsAtTheEdge() { // RF-128, sem empurrão extra
        connect(SINGLE, true);
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        cross();
        b.move(side.dx * 100, side.dy * 100);
        b.controller.remotePosition(ch, b.controller.pointer().position(), ch.places.size(), true);
        b.move(-side.dx * 100, -side.dy * 100);
        b.controller.remotePosition(ch, returnEdge(side), ch.places.size(), true);
        assertEquals(
                ControlState.REMOTE,
                b.controller.state(),
                "a posição sozinha não transfere o controle");
        b.move(-side.dx * 5, -side.dy * 5);
        assertEquals(ControlState.LOCAL, b.controller.state());
    }

    @Test
    void realPositionAwayFromTheEdgePreventsTheReturn() { // RF-127
        connect(SINGLE, true);
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        cross();
        b.controller.remotePosition(ch, new Point(960, 540), ch.places.size(), true);
        b.move(-side.dx * 5, -side.dy * 5);
        assertEquals(ControlState.REMOTE, b.controller.state());
    }

    @Test
    void positionsNeverTakeTheControl() { // RF-131
        connect(SINGLE, true);
        int before = b.sent.size();
        for (Point p :
                List.of(
                        new Point(0, 0),
                        returnEdge(side),
                        returnEdge(side.opposite()),
                        new Point(1919, 1079))) {
            b.controller.remotePosition(ch, p, 0, true);
        }
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertEquals(before, b.sent.size());
    }

    @Test
    void estimateIsUsedWhenPositionsStopArriving() { // RF-129
        connect(SINGLE, true);
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        cross();
        assertTrue(b.controller.pointer().tracking());
        b.advance(b.settings.get(SettingDefs.CHANNEL_POSITION_WAIT) + 100);
        assertFalse(b.controller.pointer().tracking());
        assertEquals(ControlState.REMOTE, b.controller.state());
        assertTrue(b.log.text().contains("deixou de chegar"));
    }

    @Test
    void lockedScreenUsesTheEstimate() { // RF-129
        b.controller.channelChanged(ch, info(SINGLE, true, true));
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        cross();
        assertFalse(b.controller.pointer().tracking());
        assertTrue(ch.places.isEmpty());
    }

    @Test
    void withoutPositionsTheEstimateIsUsed() { // RF-122
        connect(SINGLE, false);
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        cross();
        assertFalse(b.controller.pointer().tracking());
        assertTrue(ch.places.isEmpty());
    }

    /** Telas empilhadas, só a de baixo como chegada, computador remoto à esquerda (RF-155). */
    private Bench entryOnTheLowerScreen(boolean positions) {
        Bench bench = new Bench(SettingDefs.ENTRY_SCREENS, List.of(2));
        bench.controller.channelChanged(ch, info(STACKED, positions, false));
        if (positions) {
            bench.controller.remotePosition(ch, new Point(500, 500), 0, true);
        }
        bench.cursor = new Point(960, 540);
        assertTrue(bench.move(-961, 0));
        assertEquals(ControlState.REMOTE, bench.controller.state());
        return bench;
    }

    @Test
    void pointerArrivesOnlyOnTheChosenEntryScreens() { // RF-155
        entryOnTheLowerScreen(true);
        assertEquals(
                List.of(new Point(1919, 1620)),
                ch.places,
                "meia altura do monitor local é meia altura da tela de chegada");
    }

    @Test
    void entryScreensAlsoWorkWithTheEstimatedPosition() { // RF-155, RF-100
        Bench bench = entryOnTheLowerScreen(false);
        assertEquals(new Point(1919, 1620), bench.controller.pointer().position());
    }

    @Test
    void returnUsesTheEntryScreensAsReference() { // RF-155, RF-59
        Bench bench = entryOnTheLowerScreen(true);
        bench.move(-100, 0);
        bench.controller.remotePosition(
                ch, bench.controller.pointer().position(), ch.places.size(), true);
        bench.move(100, 0);
        bench.controller.remotePosition(ch, new Point(1919, 1620), ch.places.size(), true);
        bench.move(5, 0);
        assertEquals(ControlState.LOCAL, bench.controller.state());
        assertEquals(540, bench.cursor.y(), "volta à altura de saída");
    }

    @Test
    void entryScreenThatDoesNotExistMeansAllScreens() { // RF-155
        Bench bench = new Bench(SettingDefs.ENTRY_SCREENS, List.of(3));
        bench.controller.channelChanged(ch, info(STACKED, true, false));
        bench.controller.remotePosition(ch, new Point(500, 500), 0, true);
        bench.cursor = new Point(960, 540);
        assertTrue(bench.move(-961, 0));
        assertEquals(List.of(STACKED.returnEdge(Side.LEFT, 540 / 1079.0)), ch.places);
    }

    @Test
    void remoteGlowIsToldTheEntryScreens() { // RF-155, RF-150
        Bench bench = new Bench(SettingDefs.ENTRY_SCREENS, List.of(2));
        bench.controller.channelChanged(ch, info(STACKED, false, false));
        bench.move(-960, 0);
        assertEquals(0b10, ch.glowEntry);
        assertEquals(new Point(1919, 1080 + 500), ch.glowSpots.getLast());
    }

    @Test
    void positionsFromAnotherChannelAreIgnored() {
        connect(SINGLE, true);
        b.controller.remotePosition(new FakeChannel(), new Point(500, 500), 0, true);
        cross();
        assertFalse(b.controller.pointer().tracking());
    }
}
