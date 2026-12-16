package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Idas e voltas seguidas pelo portal. Fora da especificação de propósito. */
class PortalStreakTest {
    private static final long SECOND = 1_000_000_000L;
    private static final Glow.Look USER = new Glow.Look(0xFF0000, 40, 30);

    private final PortalStreak streak = new PortalStreak();
    private long now = 100 * SECOND;

    /** Uma ida pelo portal e a volta pela borda; verdadeiro se as cores acabaram de ligar. */
    private boolean round() {
        streak.entered(now, true);
        now += SECOND / 2;
        boolean on = streak.returned(now, true);
        now += SECOND / 2;
        return on;
    }

    /** Várias idas e voltas; verdadeiro se alguma delas ligou as cores. */
    private boolean rounds(int count) {
        boolean on = false;
        for (int i = 0; i < count; i++) {
            on |= round();
        }
        return on;
    }

    @Test
    void fiveQuickRoundTripsTurnTheColorsOn() {
        assertFalse(rounds(4));
        assertTrue(round());
        assertTrue(streak.on());
    }

    @Test
    void fourRoundTripsAreNotEnough() {
        assertFalse(rounds(4));
        now += 10 * SECOND;
        assertFalse(rounds(4), "as quatro de antes passaram da janela");
        assertFalse(streak.on());
    }

    @Test
    void roundTripsSpreadOverMoreThanTheWindowDoNotCount() {
        for (int i = 0; i < 10; i++) {
            assertFalse(round());
            now += SECOND / 2; // 1,5 s por ida e volta: cinco levam mais de 6 s
        }
        assertFalse(streak.on());
    }

    @Test
    void aLongStayOnTheRemoteComputerIsJustAnotherRound() {
        streak.entered(now, true);
        now += 30 * SECOND;
        assertFalse(streak.returned(now, true));
        assertFalse(rounds(4));
        assertTrue(round(), "a longa não conta, as cinco seguintes sim");
    }

    @Test
    void theHotkeyBreaksTheSequenceBothWays() {
        rounds(4);
        streak.entered(now, false);
        streak.returned(now, false);
        assertFalse(rounds(4));
        streak.entered(now, true);
        assertFalse(streak.returned(now, false), "volta pelo atalho");
        assertFalse(rounds(4));
        assertFalse(streak.on());
    }

    @Test
    void anotherSequenceTurnsTheColorsOff() {
        rounds(PortalStreak.ROUNDS);
        assertFalse(rounds(PortalStreak.ROUNDS), "desligar não destaca a chegada");
        assertFalse(streak.on());
    }

    @Test
    void theColorsTurnOnOnlyOncePerRun() {
        rounds(2 * PortalStreak.ROUNDS);
        assertFalse(streak.on());
        assertFalse(rounds(3 * PortalStreak.ROUNDS));
        assertFalse(streak.on());
    }

    @Test
    void theColorsDoNotTurnOnAgainAfterAStop() {
        rounds(PortalStreak.ROUNDS);
        streak.stop();
        assertFalse(rounds(3 * PortalStreak.ROUNDS));
        assertFalse(streak.on());
    }

    @Test
    void stopTurnsTheColorsOffAndForgetsTheSequence() {
        rounds(PortalStreak.ROUNDS + 4);
        streak.stop();
        assertFalse(streak.on());
        assertFalse(round());
    }

    @Test
    void onlyTheColorChangesAndTheUserColorComesBack() {
        assertEquals(USER, streak.local(USER));
        assertEquals(USER, streak.remote(USER));
        rounds(PortalStreak.ROUNDS);
        assertEquals(new Glow.Look(PortalStreak.LOCAL_RGB, 40, 30), streak.local(USER));
        assertEquals(new Glow.Look(PortalStreak.REMOTE_RGB, 40, 30), streak.remote(USER));
        streak.stop();
        assertEquals(USER, streak.local(USER));
        assertEquals(USER, streak.remote(USER));
    }
}
