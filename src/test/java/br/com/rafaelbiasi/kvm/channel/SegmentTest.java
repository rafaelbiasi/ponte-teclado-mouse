package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.Random;
import org.junit.jupiter.api.Test;

class SegmentTest {
    @Test
    void encodeAndDecode() { // Anexo B.1
        Segment s = new Segment(Segment.DATA, Segment.LAST, new byte[] {1, 2, 3});
        byte[] wire = s.encode();
        assertEquals(3 + Segment.OVERHEAD, wire.length);
        assertEquals(0x4B, wire[0]);
        assertEquals(0x31, wire[1]);
        assertEquals(s, Segment.decode(wire));
        assertEquals(s.hashCode(), Segment.decode(wire).hashCode());
    }

    @Test
    void checksumIsCrc16CcittFalse() {
        byte[] check = "123456789".getBytes(StandardCharsets.US_ASCII);
        assertEquals(0x29B1, Segment.crc16(check, check.length));
    }

    @Test
    void damagedOrForeignBytesAreRefused() { // RF-121
        byte[] wire = new Segment(Segment.HELLO, 0, new byte[] {5, 6}).encode();
        for (int i = 0; i < wire.length; i++) {
            byte[] changed = wire.clone();
            changed[i] ^= 0x10;
            assertNull(Segment.decode(changed), "byte " + i);
        }
        assertNull(Segment.decode(null));
        assertNull(Segment.decode(new byte[] {0x4B, 0x10, 0}));
    }

    @Test
    void emptyBodyAndFlagsInTheLowBits() {
        Segment s = Segment.decode(new Segment(Segment.SEALED_ACK, 0x1F, new byte[0]).encode());
        assertEquals(Segment.SEALED_ACK, s.kind());
        assertEquals(0x0F, s.flags(), "só os 4 bits baixos");
        assertEquals(0, s.body().length);
    }

    @Test
    void randomBytesDecodeOnlyToWhatTheyEncode() { // RF-121
        Random random = new Random(21);
        int decoded = 0;
        for (int i = 0; i < 20_000; i++) {
            byte[] data = new byte[random.nextInt(66)];
            random.nextBytes(data);
            if (data.length > 0 && random.nextBoolean()) {
                data[0] = Segment.MAGIC;
            }
            Segment s = Segment.decode(data);
            if (s != null) {
                decoded++;
                assertArrayEquals(data, s.encode());
            }
        }
        assertTrue(decoded < 20, decoded + " blocos aleatórios passaram pela verificação");
    }

    @Test
    void anyChangedBitIsNoticed() { // RF-121: o CRC-16 percebe qualquer bit trocado
        Random random = new Random(22);
        for (int i = 0; i < 2000; i++) {
            byte[] body = new byte[random.nextInt(60)];
            random.nextBytes(body);
            byte[] wire = new Segment(1 + random.nextInt(9), random.nextInt(16), body).encode();
            int bit = random.nextInt(wire.length * 8);
            wire[bit / 8] ^= (byte) (1 << bit % 8);
            assertNull(Segment.decode(wire));
        }
    }
}
