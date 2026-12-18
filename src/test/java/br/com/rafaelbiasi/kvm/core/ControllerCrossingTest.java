package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Ida e volta pelos portais: ponto de chegada, afastamento e registro (RF-34, RF-57 e RF-59). */
class ControllerCrossingTest {
    /** Duas telas remotas empilhadas, ambas voltadas para o computador local. */
    private static final ScreenLayout STACKED =
            ScreenLayout.parse("0,0,1920,1080,1,principal;0,1080,1920,1080,1");

    private final Bench b = new Bench();
    private final ControllerChannelTest.FakeChannel ch = new ControllerChannelTest.FakeChannel();
    private final Side side = b.settings.get(SettingDefs.SIDE);

    private void connect(ScreenLayout layout, boolean positions) {
        b.controller.channelChanged(
                ch,
                new RemoteInfo(
                        layout,
                        List.of(),
                        "Windows 11",
                        10,
                        false,
                        false,
                        false,
                        false,
                        positions));
        if (positions) {
            b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        }
    }

    /** Com a posição real, o computador remoto confirma onde o ponteiro está. */
    private void confirm(boolean positions) {
        if (positions) {
            b.controller.remotePosition(
                    ch, b.controller.pointer().position(), ch.places.size(), true);
        }
    }

    private void go(int along) {
        b.now += 1_000_000_000L; // longe da volta anterior, sem movimentos em trânsito
        b.cursor = side.horizontal() ? new Point(960, along) : new Point(along, 540);
        int d = new Box(0, 0, 1920, 1080).distanceToEdge(side, b.cursor.x(), b.cursor.y()) + 1;
        assertTrue(b.move(side.dx * d, side.dy * d));
        assertEquals(ControlState.REMOTE, b.controller.state());
    }

    /**
     * Afasta da borda de retorno, volta a ela e empurra; sem a posição real, com o empurrão
     * adicional do RF-101, que vale fora da tela principal.
     */
    private void comeBack(boolean positions) {
        confirm(positions);
        b.move(side.dx * 100, side.dy * 100);
        confirm(positions);
        b.move(-side.dx * 100, -side.dy * 100);
        confirm(positions);
        int push = positions ? 5 : 60;
        b.move(-side.dx * push, -side.dy * push);
        assertEquals(ControlState.LOCAL, b.controller.state());
    }

    private int along(Point p) {
        return side.horizontal() ? p.y() : p.x();
    }

    private void roundTripReturnsWhereItLeft(boolean positions) {
        connect(STACKED, positions);
        for (int along : new int[] {100, 540, 1000}) {
            go(along);
            comeBack(positions);
            assertEquals(along, along(b.cursor), 1, "saiu em " + along);
        }
    }

    @Test
    void roundTripReturnsWhereItLeftWithSeveralRemoteScreensAndTheRealPosition() { // RF-59
        roundTripReturnsWhereItLeft(true);
    }

    @Test
    void roundTripReturnsWhereItLeftWithSeveralRemoteScreensWithoutTheProgram() { // RF-59
        roundTripReturnsWhereItLeft(false);
    }

    @Test
    void arrivalIsProportionalAlongTheWholeReturnEdge() { // RF-34
        connect(STACKED, false);
        go(1000);
        Point p = b.controller.pointer().position();
        assertEquals(0, STACKED.distanceToReturnEdge(side, p));
        assertEquals(2000, p.y(), 2, "1000 de 1080 equivale a 2000 de 2160");
    }

    @Test
    void returnEdgeWorksOnlyAfterThePointerMovesAwayFromIt() { // RF-57
        go(540);
        b.move(-side.dx * 5, -side.dy * 5);
        assertEquals(ControlState.REMOTE, b.controller.state(), "logo após a ida, não volta");
        b.move(side.dx * 31, side.dy * 31);
        b.move(-side.dx * 40, -side.dy * 40);
        assertEquals(ControlState.REMOTE, b.controller.state(), "31 pixels não bastam");
        b.move(side.dx * 32, side.dy * 32);
        b.move(-side.dx * 40, -side.dy * 40);
        assertEquals(ControlState.LOCAL, b.controller.state());
    }

    @Test
    void returnEdgeWorksOnlyAfterThePointerMovesAwayFromItWithTheRealPosition() { // RF-128
        connect(STACKED, true);
        go(540);
        confirm(true);
        b.move(-side.dx * 5, -side.dy * 5);
        assertEquals(ControlState.REMOTE, b.controller.state());
        comeBack(true);
    }

    @Test
    void crossingsAreLoggedWithTheirPointsAndReason() { // RF-153
        go(540);
        assertTrue(
                b.log.text().contains("saída em (0, 540), chegada em (1919, 540)"), b.log.text());
        b.move(side.dx * 100, side.dy * 100);
        b.move(-side.dx * 105, -side.dy * 105);
        assertTrue(
                b.log.text()
                        .contains(
                                "pela borda: saída do computador remoto em (1919, 540),"
                                        + " posição estimada; chegada em (12, 540)"),
                b.log.text());
    }

    @Test
    void whatPassesTheEdgeContinuesOnTheRemoteComputer() { // RF-34
        b.cursor = new Point(60, 540);
        assertTrue(b.move(-400, 0));
        assertEquals(new Point(1919 - 339, 540), b.controller.pointer().position());
    }

    @Test
    void whatPassesTheReturnEdgeContinuesOnTheLocalComputer() { // RF-59
        go(540);
        b.move(side.dx * 100, side.dy * 100);
        b.move(-side.dx * 100, -side.dy * 100);
        b.move(-side.dx * 5, -side.dy * 5);
        assertEquals(
                12, new Box(0, 0, 1920, 1080).distanceToEdge(side, b.cursor.x(), b.cursor.y()));

        go(540);
        b.move(side.dx * 100, side.dy * 100);
        b.move(-side.dx * 300, -side.dy * 300);
        assertEquals(
                199, new Box(0, 0, 1920, 1080).distanceToEdge(side, b.cursor.x(), b.cursor.y()));
    }

    @Test
    void untilThePlacementIsConfirmedEverythingWaitsAndThenGoesInOrder() { // RF-130
        connect(STACKED, true);
        int before = b.sent.size();
        go(540);
        assertEquals(1, ch.places.size());
        int entered = b.sent.size();
        assertTrue(entered > before, "o estado neutro vai na hora");
        b.move(side.dx * 30, side.dy * 30);
        b.controller.onButton(1, true);
        b.controller.onButton(1, false);
        assertEquals(entered, b.sent.size(), "nada age a partir do ponto antigo");
        b.controller.remotePosition(ch, new Point(500, 500), 0, true);
        assertEquals(entered, b.sent.size(), "posição anterior ao posicionamento");

        b.controller.remotePosition(ch, ch.places.getLast(), ch.places.size(), true);
        List<Report> after = b.sent.subList(entered, b.sent.size());
        assertEquals(3, after.size(), after.toString());
        assertInstanceOf(Report.Relative.class, after.get(0));
        assertEquals(side.dx * 30, ((Report.Relative) after.get(0)).dx(), 1);
        assertEquals(1, ((Report.Relative) after.get(1)).buttons());
        assertEquals(0, ((Report.Relative) after.get(2)).buttons());
        b.move(side.dx * 10, side.dy * 10);
        assertEquals(4, b.sent.size() - entered, "depois da confirmação, tudo vai na hora");
    }

    @Test
    void withoutConfirmationWhatWaitedGoesWhenTheWaitEnds() { // RF-130
        connect(STACKED, true);
        go(540);
        int entered = b.sent.size();
        b.move(side.dx * 30, side.dy * 30);
        assertEquals(entered, b.sent.size());
        b.now += 301_000_000L;
        b.controller.tick();
        assertEquals(entered + 1, b.sent.size());
    }

    @Test
    void handingBackSendsWhatWaitedBeforeTheRelease() { // RF-130, seção 1.1
        connect(STACKED, true);
        go(540);
        b.move(side.dx * 30, side.dy * 30);
        b.controller.onButton(1, true);
        b.controller.release("teste");
        assertFalse(b.controller.capturing());
        Report last = b.last();
        assertInstanceOf(Report.Relative.class, last);
        assertEquals(0, ((Report.Relative) last).buttons(), "a soltura chega por último");
    }
}
