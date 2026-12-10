package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MonitorTest {
    @Test
    void nameWithoutTheWindowsPrefix() {
        Monitor m = new Monitor("\\\\.\\DISPLAY2", new Box(-1920, 0, 1920, 1080));
        assertEquals("DISPLAY2", m.name());
        assertEquals("DISPLAY2: posição (-1920, 0), 1920 × 1080", m.toString());
    }
}
