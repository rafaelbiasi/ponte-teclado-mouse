package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RemoteMouseTest {
    @Test
    void aButtonIsSentOnlyWhenItChanges() {
        RemoteMouse m = new RemoteMouse();
        assertTrue(m.button(1, true));
        assertFalse(m.button(1, true));
        assertTrue(m.button(4, true));
        assertFalse(m.idle());
        assertTrue(m.button(1, false));
        assertFalse(m.button(1, false));
        assertTrue(m.button(4, false));
        assertTrue(m.idle());
    }

    @Test
    void releasingHandsOverTheHeldButtons() {
        RemoteMouse m = new RemoteMouse();
        m.button(1, true);
        m.button(2, true);
        assertEquals(3, m.release());
        assertTrue(m.idle());
        assertEquals(0, m.release());
    }

    @Test
    void wheelStepsAddUpFromFractions() { // mouses de roda contínua mandam menos de 120
        RemoteMouse m = new RemoteMouse();
        assertEquals(0, m.wheel(60));
        assertEquals(1, m.wheel(60));
        assertEquals(2, m.wheel(250));
        assertEquals(0, m.wheel(-10)); // sobram 0: 10 - 10
        assertEquals(-1, m.wheel(-120));
    }

    @Test
    void eachWheelKeepsItsOwnRest() {
        RemoteMouse m = new RemoteMouse();
        assertEquals(0, m.wheel(100));
        assertEquals(0, m.horizontal(-100));
        assertEquals(1, m.wheel(20));
        assertEquals(-1, m.horizontal(-20));
    }

    @Test
    void aNewVisitStartsWithoutTheRests() {
        RemoteMouse m = new RemoteMouse();
        m.wheel(100);
        m.horizontal(100);
        m.resetWheels();
        assertEquals(0, m.wheel(100));
        assertEquals(0, m.horizontal(100));
    }
}
