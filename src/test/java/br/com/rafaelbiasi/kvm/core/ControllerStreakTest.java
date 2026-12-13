package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.Settings;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Idas e voltas seguidas pelo portal, no controle. Fora da especificação de propósito. Computador
 * remoto à esquerda, com o programa.
 */
class ControllerStreakTest {
    private static final int F11 = 0x7A;
    private static final int F11_SCAN = 0x57;
    private static final int USER_RGB = 0xFF0000;

    private final Bench b = new Bench(Settings.GLOW_COLOR, USER_RGB);
    private final ControllerChannelTest.FakeChannel ch = new ControllerChannelTest.FakeChannel();

    ControllerStreakTest() {
        b.controller.channelChanged(
                ch,
                new RemoteInfo(
                        ScreenLayout.parse("0,0,1920,1080,1,principal"),
                        List.of(),
                        "Windows 11",
                        10,
                        false,
                        false,
                        false,
                        false,
                        false));
    }

    /** Vai pelo portal, afasta-se da borda de retorno e volta por ela. */
    private void roundTrip() {
        b.move(300, 0); // longe da borda: o portal fica pronto (RF-31)
        b.move(-b.cursor.x() - 1, 0);
        assertEquals(ControlState.REMOTE, b.controller.state());
        b.move(-100, 0);
        b.move(200, 0);
        assertEquals(ControlState.LOCAL, b.controller.state());
        b.advance(150); // passam os movimentos em trânsito (RF-59)
    }

    private void threeRoundTrips() {
        roundTrip();
        roundTrip();
        roundTrip();
    }

    /** Cor do brilho nos dois computadores, com o ponteiro perto do portal. */
    private List<Integer> colorsNearThePortal() {
        b.move(300, 0);
        b.move(-b.cursor.x() + 10, 0);
        assertNotNull(b.glow());
        List<Integer> colors = List.of(b.looks.getLast().rgb(), ch.glowLook.rgb());
        b.move(300, 0);
        return colors;
    }

    private static final List<Integer> STREAK =
            List.of(PortalStreak.LOCAL_RGB, PortalStreak.REMOTE_RGB);
    private static final List<Integer> USER = List.of(USER_RGB, USER_RGB);

    @Test
    void threeQuickRoundTripsHighlightTheArrivalAndSetBothColors() {
        roundTrip();
        roundTrip();
        assertTrue(b.arrivals.isEmpty());
        roundTrip();
        assertEquals(List.of(b.cursor), b.arrivals, "na chegada, onde está o ponteiro");
        assertEquals(STREAK, colorsNearThePortal(), "mesmo com outra cor escolhida");
    }

    @Test
    void theRemoteComputerHighlightsWhereThePointerLeft() {
        threeRoundTrips();
        // Computador remoto à esquerda: a borda dele voltada para o local é a direita.
        assertEquals(
                List.of(List.of(Side.RIGHT, new Point(1919, 500), PortalStreak.REMOTE_RGB)),
                ch.arrivals);
        threeRoundTrips();
        assertEquals(1, ch.arrivals.size(), "desligar não destaca a chegada");
    }

    @Test
    void returningAfterALongStayOnTheRemoteComputerIsNotAFailure() {
        b.move(300, 0);
        b.move(-b.cursor.x() - 1, 0);
        assertEquals(ControlState.REMOTE, b.controller.state());
        b.move(-100, 0);
        b.advance(30_000);
        b.move(200, 0);
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertTrue(b.controller.healthy());
    }

    @Test
    void slowRoundTripsChangeNothing() {
        roundTrip();
        b.advance(3_000);
        roundTrip();
        b.advance(3_000);
        roundTrip();
        assertTrue(b.arrivals.isEmpty());
        assertEquals(USER, colorsNearThePortal());
    }

    @Test
    void aCrossingByTheHotkeyBreaksTheSequence() {
        roundTrip();
        roundTrip();
        b.hotkeyDown(F11, F11_SCAN);
        b.hotkeyUp(F11, F11_SCAN);
        assertEquals(ControlState.REMOTE, b.controller.state());
        b.hotkeyDown(F11, F11_SCAN);
        b.hotkeyUp(F11, F11_SCAN);
        assertEquals(ControlState.LOCAL, b.controller.state());
        b.advance(150);
        roundTrip();
        assertTrue(b.arrivals.isEmpty());
    }

    @Test
    void theColorsStayDuringRemoteControl() {
        threeRoundTrips();
        b.move(300, 0);
        b.move(-b.cursor.x() - 1, 0);
        assertEquals(ControlState.REMOTE, b.controller.state());
        b.move(-100, 0);
        b.move(70, 0); // perto da borda de retorno
        assertEquals(PortalStreak.LOCAL_RGB, b.looks.getLast().rgb());
        assertEquals(PortalStreak.REMOTE_RGB, ch.glowLook.rgb());
    }

    @Test
    void anotherSequenceBringsTheUserColorBack() {
        threeRoundTrips();
        threeRoundTrips();
        assertEquals(1, b.arrivals.size(), "desligar não destaca a chegada");
        assertEquals(USER, colorsNearThePortal());
    }

    @Test
    void disarmingBringsTheUserColorBack() {
        threeRoundTrips();
        b.controller.arm(false);
        b.controller.arm(true);
        assertEquals(USER, colorsNearThePortal());
    }

    @Test
    void theEmergencyBringsTheUserColorBack() {
        threeRoundTrips();
        b.move(300, 0);
        b.move(-b.cursor.x() - 1, 0);
        b.hotkeyDown(0x7B, 0x58); // Ctrl+Alt+Shift+F12
        b.hotkeyUp(0x7B, 0x58);
        assertEquals(ControlState.LOCAL, b.controller.state());
        b.advance(150);
        b.controller.arm(true);
        assertEquals(USER, colorsNearThePortal());
    }

    @Test
    void releasingControlBringsTheUserColorBack() {
        threeRoundTrips();
        b.controller.release("liberação");
        b.controller.arm(true);
        assertEquals(USER, colorsNearThePortal());
    }

    @Test
    void aFailureBringsTheUserColorBack() {
        threeRoundTrips();
        b.controller.fail("falha");
        b.controller.afterFailure();
        b.controller.attach(b);
        b.controller.channelChanged(
                ch,
                new RemoteInfo(
                        ScreenLayout.parse("0,0,1920,1080,1,principal"),
                        List.of(),
                        "Windows 11",
                        10,
                        false,
                        false,
                        false,
                        false,
                        false));
        assertTrue(b.controller.armed());
        assertEquals(USER, colorsNearThePortal());
    }

    @Test
    void aSessionChangeBringsTheUserColorBack() {
        threeRoundTrips();
        b.controller.sessionEvent("bloqueio");
        b.advance(1_000);
        assertTrue(b.controller.armed());
        assertEquals(USER, colorsNearThePortal());
    }
}
