package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.Settings;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Regras do controle com o programa do computador remoto (evolução, etapas 2 e 3). */
class ControllerChannelTest {
    private static final ScreenLayout SINGLE = ScreenLayout.parse("0,0,1920,1080,1,principal");
    private static final ScreenLayout STACKED =
            ScreenLayout.parse("0,0,1920,1080,1,principal;0,1080,1920,1080,1");

    /** Canal simulado: guarda os pedidos de posicionamento e os avisos de controle. */
    static final class FakeChannel implements RemoteChannel {
        final List<Point> places = new ArrayList<>();
        final List<Boolean> control = new ArrayList<>();

        @Override
        public int place(Point p) {
            places.add(p);
            return places.size();
        }

        @Override
        public void controlActive(boolean active) {
            control.add(active);
        }
    }

    private final Bench b = new Bench();
    private final FakeChannel ch = new FakeChannel();
    private final Side side = b.settings.get(Settings.SIDE);

    private static RemoteInfo info(ScreenLayout layout, boolean positions, boolean locked) {
        return new RemoteInfo(
                layout, List.of(), "Windows 11", 10, false, false, locked, false, positions);
    }

    private void connect(ScreenLayout layout, boolean positions) {
        b.controller.channelChanged(ch, info(layout, positions, false));
    }

    private void cross() {
        b.cursor = new Point(960, 540);
        assertTrue(b.move(side.dx * 3000, side.dy * 3000));
        assertEquals(ControlState.REMOTE, b.controller.state());
    }

    /** Ponto da borda de retorno da tela remota. */
    private static Point returnEdge(Side side) {
        return new Box(0, 0, 1920, 1080).atFraction(side.opposite(), 0, 0.5);
    }

    @Test
    void informedScreensReplaceTheConfiguredOnesWhileTheProgramAnswers() { // EV-15
        connect(STACKED, false);
        assertEquals(STACKED, b.controller.pointer().layout());
        b.controller.channelChanged(ch, null);
        assertEquals(b.settings.get(Settings.SCREENS), b.controller.pointer().layout());
    }

    @Test
    void screensChangingDuringControlKeepTheControl() { // EV-17
        connect(SINGLE, false);
        cross();
        connect(STACKED, false);
        assertEquals(ControlState.REMOTE, b.controller.state());
        assertTrue(b.controller.capturing());
        assertEquals(STACKED, b.controller.pointer().layout());
        assertTrue(b.log.text().contains("o controle continua"));
    }

    @Test
    void losingTheProgramDuringControlIsNotAFailure() { // princípio 3 da evolução
        connect(SINGLE, true);
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        cross();
        b.controller.channelChanged(ch, null);
        assertEquals(ControlState.REMOTE, b.controller.state());
        assertTrue(b.controller.healthy());
        assertFalse(b.controller.pointer().tracking());
    }

    @Test
    void controlIsReportedToTheProgram() { // EV-11
        connect(SINGLE, false);
        cross();
        b.move(-side.dx * 3000, -side.dy * 3000);
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertEquals(List.of(true, false), ch.control);
    }

    @Test
    void withRealPositionOnlyRelativeMessagesAreSent() { // EV-18, EV-21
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
    void returnsAsSoonAsTheRealPointerIsAtTheEdge() { // EV-19, sem empurrão extra
        connect(SINGLE, true);
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        cross();
        b.controller.remotePosition(ch, returnEdge(side), ch.places.size(), true);
        assertEquals(
                ControlState.REMOTE,
                b.controller.state(),
                "a posição sozinha não transfere o controle");
        b.move(-side.dx * 5, -side.dy * 5);
        assertEquals(ControlState.LOCAL, b.controller.state());
    }

    @Test
    void realPositionAwayFromTheEdgePreventsTheReturn() { // EV-18
        connect(SINGLE, true);
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        cross();
        b.controller.remotePosition(ch, new Point(960, 540), ch.places.size(), true);
        b.move(-side.dx * 5, -side.dy * 5);
        assertEquals(ControlState.REMOTE, b.controller.state());
    }

    @Test
    void positionsNeverTakeTheControl() { // EV-22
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
    void estimateIsUsedWhenPositionsStopArriving() { // EV-20
        connect(SINGLE, true);
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        cross();
        assertTrue(b.controller.pointer().tracking());
        b.advance(b.settings.get(Settings.CHANNEL_POSITION_WAIT) + 100);
        assertFalse(b.controller.pointer().tracking());
        assertEquals(ControlState.REMOTE, b.controller.state());
        assertTrue(b.log.text().contains("deixou de chegar"));
    }

    @Test
    void lockedScreenUsesTheEstimate() { // EV-20
        b.controller.channelChanged(ch, info(SINGLE, true, true));
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        cross();
        assertFalse(b.controller.pointer().tracking());
        assertTrue(ch.places.isEmpty());
    }

    @Test
    void withoutPositionsTheEstimateIsUsed() { // EV-13
        connect(SINGLE, false);
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        cross();
        assertFalse(b.controller.pointer().tracking());
        assertTrue(ch.places.isEmpty());
    }

    @Test
    void positionsFromAnotherChannelAreIgnored() {
        connect(SINGLE, true);
        b.controller.remotePosition(new FakeChannel(), new Point(500, 500), 0, true);
        cross();
        assertFalse(b.controller.pointer().tracking());
    }
}
