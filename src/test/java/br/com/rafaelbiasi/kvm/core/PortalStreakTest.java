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

    @Test
    void threeQuickRoundTripsTurnTheColorsOn() {
        assertFalse(round());
        assertFalse(round());
        assertTrue(round());
        assertTrue(streak.on());
    }

    @Test
    void roundTripsSpreadOverMoreThanTheWindowDoNotCount() {
        round();
        now += 3 * SECOND;
        round();
        now += 3 * SECOND;
        assertFalse(round());
        assertFalse(streak.on());
    }

    @Test
    void aLongStayOnTheRemoteComputerIsJustAnotherRound() {
        streak.entered(now, true);
        now += 30 * SECOND;
        assertFalse(streak.returned(now, true));
        assertFalse(round());
        assertFalse(round());
        assertTrue(round(), "a longa não conta, as três seguintes sim");
    }

    @Test
    void theHotkeyBreaksTheSequenceBothWays() {
        round();
        round();
        streak.entered(now, false);
        streak.returned(now, false);
        assertFalse(round());
        round();
        streak.entered(now, true);
        assertFalse(streak.returned(now, false), "volta pelo atalho");
        assertFalse(round());
        assertFalse(streak.on());
    }

    @Test
    void anotherSequenceTurnsTheColorsOff() {
        round();
        round();
        round();
        assertFalse(round());
        assertFalse(round());
        assertFalse(round(), "desligar não destaca a chegada");
        assertFalse(streak.on());
    }

    @Test
    void stopTurnsTheColorsOffAndForgetsTheSequence() {
        round();
        round();
        round();
        round();
        round();
        streak.stop();
        assertFalse(streak.on());
        assertFalse(round());
    }

    @Test
    void onlyTheColorChangesAndTheUserColorComesBack() {
        assertEquals(USER, streak.local(USER));
        assertEquals(USER, streak.remote(USER));
        round();
        round();
        round();
        assertEquals(new Glow.Look(PortalStreak.LOCAL_RGB, 40, 30), streak.local(USER));
        assertEquals(new Glow.Look(PortalStreak.REMOTE_RGB, 40, 30), streak.remote(USER));
        streak.stop();
        assertEquals(USER, streak.local(USER));
        assertEquals(USER, streak.remote(USER));
    }
}
