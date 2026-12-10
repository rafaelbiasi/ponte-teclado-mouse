package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MotionTimesTest {
    private static final long MS = 1_000_000L;

    @Test
    void summarizesNinetyNinthPercentileAndMaximum() { // RF-133
        MotionTimes t = new MotionTimes();
        for (int i = 0; i < 990; i++) {
            t.add(3 * MS);
        }
        for (int i = 0; i < 10; i++) {
            t.add(40 * MS);
        }
        MotionTimes.Summary s = t.take();
        assertEquals(1000, s.count());
        assertEquals(3.1, s.p99Millis(), 0.11);
        assertEquals(40, s.maxMillis(), 1e-9);
    }

    @Test
    void longPausesCountAtTheirRealDuration() { // RF-133
        MotionTimes t = new MotionTimes();
        for (int i = 0; i < 100; i++) {
            t.add(250 * MS);
        }
        MotionTimes.Summary s = t.take();
        assertEquals(250, s.p99Millis(), 1e-9);
        assertEquals(250, s.maxMillis(), 1e-9);
    }

    @Test
    void fewIntervalsGiveNoSummaryAndTakeStartsOver() { // RF-133
        MotionTimes t = new MotionTimes();
        for (int i = 0; i < MotionTimes.MIN_COUNT - 1; i++) {
            t.add(MS);
        }
        assertNull(t.take());
        for (int i = 0; i < MotionTimes.MIN_COUNT; i++) {
            t.add(MS);
        }
        assertEquals(MotionTimes.MIN_COUNT, t.take().count());
        assertNull(t.take());
    }
}
