package br.com.rafaelbiasi.kvm.adapter;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class FrameReaderTest {
    private final FrameReader reader = new FrameReader();
    private long now = 1_000_000_000L;

    private void feed(byte[]... parts) {
        for (byte[] p : parts) {
            reader.feed(p, p.length, now);
        }
    }

    private static byte[] join(byte[]... parts) {
        byte[] all = new byte[0];
        for (byte[] p : parts) {
            int at = all.length;
            all = Arrays.copyOf(all, at + p.length);
            System.arraycopy(p, 0, all, at, p.length);
        }
        return all;
    }

    @Test
    void frameSplitAcrossReadsIsJoined() {
        byte[] f = Ch9329.frame(0, 0x82, (byte) 0);
        feed(Arrays.copyOf(f, 3));
        assertNull(reader.next(now));
        feed(Arrays.copyOfRange(f, 3, f.length));
        assertArrayEquals(f, reader.next(now));
    }

    @Test
    void bytesAfterTheResponseAreKept() { // seção 4 da evolução
        byte[] reply = Ch9329.frame(0, 0x82, (byte) 0);
        byte[] data = Ch9329.frame(0, 0x87, (byte) 1, (byte) 2);
        feed(join(reply, data));
        assertArrayEquals(reply, reader.next(now));
        assertArrayEquals(data, reader.next(now));
        assertNull(reader.next(now));
    }

    @Test
    void invalidLengthOrChecksumIsSkipped() { // EV-12
        byte[] reply = Ch9329.frame(0, 0x82, (byte) 0);
        byte[] bad = Ch9329.frame(0, 0x83, (byte) 0);
        bad[bad.length - 1]++;
        feed(join(new byte[] {0x57, (byte) 0xAB, 0, (byte) 0x81, (byte) 0x90}, bad, reply));
        assertArrayEquals(reply, reader.next(now));
        assertTrue(reader.discarded() >= 5 + bad.length);
    }

    @Test
    void falseHeaderIsDroppedWhenBytesStopArriving() { // EV-12
        byte[] reply = Ch9329.frame(0, 0x82, (byte) 0);
        feed(join(new byte[] {0x57, (byte) 0xAB, 0, (byte) 0x81, 0x30, 1}, reply));
        assertNull(reader.next(now), "ainda pode ser uma mensagem longa chegando");
        now += FrameReader.STALE_NANOS + 1;
        assertArrayEquals(reply, reader.next(now));
    }
}
