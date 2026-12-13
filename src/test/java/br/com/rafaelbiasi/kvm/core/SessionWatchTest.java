package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/**
 * A sessão do Windows sem o {@link Controller} (RF-67 e RF-72). O efeito nos portais está em {@link
 * ControllerTest}.
 */
class SessionWatchTest {
    private final SessionWatch session = new SessionWatch();
    private long now = 1_000_000_000_000L;

    @Test
    void theSessionCanComeBackOnlyAfterSettling() { // RF-67
        assertFalse(session.settled(now), "sem suspensão, nada a retomar");
        session.suspend(now);
        assertTrue(session.suspended());
        assertFalse(session.settled(now + SessionWatch.SETTLE));
        assertTrue(session.settled(now + SessionWatch.SETTLE + 1));
        session.resume(now + SessionWatch.SETTLE + 1);
        assertFalse(session.suspended());
        assertFalse(session.settled(now + 10 * SessionWatch.SETTLE));
    }

    @Test
    void aNewSuspensionRestartsTheSettling() { // RF-67
        session.suspend(now);
        session.suspend(now + SessionWatch.SETTLE);
        assertFalse(session.settled(now + SessionWatch.SETTLE + 1));
        assertTrue(session.settled(now + 2 * SessionWatch.SETTLE + 1));
    }

    @Test
    void monitorsChangingAroundASessionChangeComeFromIt() { // RF-72
        assertFalse(session.explainsMonitorChange(now), "sem troca de sessão");
        session.suspend(now);
        assertTrue(session.explainsMonitorChange(now + 60 * SessionWatch.MONITOR_GRACE));
        now += SessionWatch.SETTLE + 1;
        session.resume(now);
        assertTrue(session.explainsMonitorChange(now + SessionWatch.MONITOR_GRACE - 1));
        assertFalse(session.explainsMonitorChange(now + SessionWatch.MONITOR_GRACE));
    }
}
