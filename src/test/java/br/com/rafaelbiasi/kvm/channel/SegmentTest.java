package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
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
}
