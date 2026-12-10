package br.com.rafaelbiasi.kvm.adapter;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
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
    void bytesAfterTheResponseAreKept() { // Anexo A.4
        byte[] reply = Ch9329.frame(0, 0x82, (byte) 0);
        byte[] data = Ch9329.frame(0, 0x87, (byte) 1, (byte) 2);
        feed(join(reply, data));
        assertArrayEquals(reply, reader.next(now));
        assertArrayEquals(data, reader.next(now));
        assertNull(reader.next(now));
    }

    @Test
    void invalidLengthOrChecksumIsSkipped() { // RF-121
        byte[] reply = Ch9329.frame(0, 0x82, (byte) 0);
        byte[] bad = Ch9329.frame(0, 0x83, (byte) 0);
        bad[bad.length - 1]++;
        feed(join(new byte[] {0x57, (byte) 0xAB, 0, (byte) 0x81, (byte) 0x90}, bad, reply));
        assertArrayEquals(reply, reader.next(now));
        assertTrue(reader.discarded() >= 5 + bad.length);
    }

    @Test
    void falseHeaderIsDroppedWhenBytesStopArriving() { // RF-121
        byte[] reply = Ch9329.frame(0, 0x82, (byte) 0);
        feed(join(new byte[] {0x57, (byte) 0xAB, 0, (byte) 0x81, 0x30, 1}, reply));
        assertNull(reader.next(now), "ainda pode ser uma mensagem longa chegando");
        now += FrameReader.STALE_NANOS + 1;
        assertArrayEquals(reply, reader.next(now));
    }

    // ---------------------------------------------------------------- dados aleatórios (RF-121)

    /** Bytes aleatórios, com muitos {@code 57} e {@code AB}, para formar cabeçalhos falsos. */
    private static byte[] noise(Random random, int size, boolean headers) {
        byte[] b = new byte[size];
        for (int i = 0; i < size; i++) {
            int r = random.nextInt(8);
            b[i] =
                    headers && r == 0
                            ? 0x57
                            : headers && r == 1 ? (byte) 0xAB : (byte) random.nextInt(256);
            if (!headers && b[i] == 0x57) {
                b[i] = 0x58;
            }
        }
        return b;
    }

    private static byte[] randomFrame(Random random) {
        byte[] data = new byte[random.nextInt(65)];
        random.nextBytes(data);
        return Ch9329.frame(0, 0x80 + random.nextInt(16), data);
    }

    @Test
    void randomBytesNeverThrowAndOnlyValidFramesComeOut() {
        Random random = new Random(11);
        for (int round = 0; round < 3000; round++) {
            byte[] chunk =
                    random.nextInt(3) == 0
                            ? join(noise(random, random.nextInt(20), true), randomFrame(random))
                            : noise(random, random.nextInt(200), true);
            reader.feed(chunk, chunk.length, now);
            now += random.nextInt(4) == 0 ? FrameReader.STALE_NANOS + 1 : 1_000_000L;
            for (byte[] f; (f = reader.next(now)) != null; ) {
                assertEquals(0x57, f[0]);
                assertEquals((byte) 0xAB, f[1]);
                assertEquals((f[4] & 0xFF) + 6, f.length);
                assertTrue(f.length <= 64 + 6);
                assertEquals(Ch9329.checksum(f), f[f.length - 1]);
            }
        }
        assertTrue(reader.discarded() > 0);
    }

    @Test
    void framesAmongNoiseWithoutHeadersAreAllFoundInAnySplit() {
        Random random = new Random(12);
        List<byte[]> sent = new ArrayList<>();
        java.io.ByteArrayOutputStream stream = new java.io.ByteArrayOutputStream();
        for (int i = 0; i < 500; i++) {
            stream.writeBytes(noise(random, random.nextInt(30), false));
            byte[] f = randomFrame(random);
            sent.add(f);
            stream.writeBytes(f);
        }
        byte[] all = stream.toByteArray();
        List<byte[]> found = new ArrayList<>();
        for (int at = 0; at < all.length; ) {
            int n = Math.min(all.length - at, 1 + random.nextInt(100));
            reader.feed(Arrays.copyOfRange(all, at, at + n), n, now);
            at += n;
            now += 1_000_000L;
            for (byte[] f; (f = reader.next(now)) != null; ) {
                found.add(f);
            }
        }
        assertEquals(sent.size(), found.size());
        for (int i = 0; i < sent.size(); i++) {
            assertArrayEquals(sent.get(i), found.get(i), "mensagem " + i);
        }
    }
}
