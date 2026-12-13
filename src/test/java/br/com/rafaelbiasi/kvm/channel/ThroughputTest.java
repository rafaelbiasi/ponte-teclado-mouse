package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Tamanhos e tempos estimados do que passa pelo canal (RF-136 e RF-159). */
class ThroughputTest {
    @Test
    void sizesUseBytesKilobytesOrMegabytes() {
        assertEquals("0 bytes", Throughput.size(0));
        assertEquals("1 byte", Throughput.size(1));
        assertEquals("1023 bytes", Throughput.size(1023));
        assertEquals("1,0 KB", Throughput.size(1024));
        assertEquals("1,5 KB", Throughput.size(1536));
        assertEquals("1,5 MB", Throughput.size(3 * 512 * 1024));
    }

    @Test
    void secondsRoundUpAndAreAtLeastOne() {
        assertEquals(1, Throughput.seconds(0));
        assertEquals(1, Throughput.seconds(Throughput.BYTES_PER_SECOND));
        assertEquals(2, Throughput.seconds(Throughput.BYTES_PER_SECOND + 1));
    }

    @Test
    void durationsRoundUpToTheMinuteAndShowHours() {
        assertEquals("59 s", Throughput.duration(59));
        assertEquals("1 min", Throughput.duration(60));
        assertEquals("2 min", Throughput.duration(61));
        assertEquals("1 h 0 min", Throughput.duration(3599));
        assertEquals("1 h 1 min", Throughput.duration(3601));
        assertEquals("25 h 0 min", Throughput.duration(25 * 3600));
    }

    @Test
    void theEstimateShowsTheSizeAndTheTimesWithTheMouseStillAndInUse() { // RF-136, RF-159
        assertEquals(
                "68,4 KB comprimido; cerca de 10 s com o mouse parado e de 50 s a 2 min com o"
                        + " mouse em uso",
                Throughput.estimate(70_000));
    }

    @Test
    void theSlowWarningStatesTheRateItIsBasedOn() { // RF-159
        String warning = Throughput.slowWarning();
        assertTrue(warning.contains("7 KB/s"), warning);
        assertTrue(warning.contains("de 5 a 9 vezes"), warning);
    }
}
