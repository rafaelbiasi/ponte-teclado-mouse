package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.Settings;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Ida e volta pelos portais: ponto de chegada, afastamento e registro (RF-34, RF-57 e RF-59). */
class ControllerCrossingTest {
    /** Duas telas remotas empilhadas, ambas voltadas para o computador local. */
    private static final ScreenLayout STACKED =
            ScreenLayout.parse("0,0,1920,1080,1,principal;0,1080,1920,1080,1");

    private final Bench b = new Bench();
    private final ControllerChannelTest.FakeChannel ch = new ControllerChannelTest.FakeChannel();
    private final Side side = b.settings.get(Settings.SIDE);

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
        b.cursor = side.horizontal() ? new Point(960, along) : new Point(along, 540);
        assertTrue(b.move(side.dx * 3000, side.dy * 3000));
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
}
