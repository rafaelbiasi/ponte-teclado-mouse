package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class SessionKeysTest {
    private static final byte[] TRANSCRIPT =
            "sessões, identidades e temporárias".getBytes(StandardCharsets.UTF_8);
    private static final byte[] DH1 = filled(1);
    private static final byte[] DH2 = filled(2);
    private static final byte[] DH3 = filled(3);
    private static final byte[] TEXT = "mensagem".getBytes(StandardCharsets.UTF_8);

    private final SessionKeys local =
            SessionKeys.derive(Endpoint.ROLE_LOCAL, TRANSCRIPT, DH1, DH2, DH3);
    private final SessionKeys remote =
            SessionKeys.derive(Endpoint.ROLE_REMOTE, TRANSCRIPT, DH1, DH2, DH3);

    private static byte[] filled(int value) {
        byte[] b = new byte[32];
        Arrays.fill(b, (byte) value);
        return b;
    }

    @Test
    void bothSidesShowTheSameCode() { // RF-142
        assertEquals(local.code, remote.code);
        assertTrue(local.code.matches("\\d{3} \\d{3}"), local.code);
        SessionKeys other =
                SessionKeys.derive(Endpoint.ROLE_LOCAL, TRANSCRIPT, DH1, DH2, filled(4));
        assertNotEquals(local.code, other.code, "outro acordo, outro código");
    }

    @Test
    void eachDirectionHasItsOwnKey() { // RF-141
        byte[] sealed = local.seal(SessionKeys.MAIN, 0, TEXT);
        assertEquals(TEXT.length + SessionKeys.TAG, sealed.length);
        assertArrayEquals(TEXT, remote.open(SessionKeys.MAIN, 0, sealed, 0, sealed.length));
        assertNull(local.open(SessionKeys.MAIN, 0, sealed, 0, sealed.length), "o próprio envio");
    }

    @Test
    void sealedDataIsBoundToSequenceNumberAndContent() { // RF-141
        byte[] sealed = local.seal(SessionKeys.MAIN, 7, TEXT);
        assertNull(remote.open(SessionKeys.MAIN, 8, sealed, 0, sealed.length), "outro número");
        assertNull(remote.open(SessionKeys.BULK, 7, sealed, 0, sealed.length), "outra sequência");
        for (int i = 0; i < sealed.length; i++) {
            byte[] changed = sealed.clone();
            changed[i] ^= 1;
            assertNull(remote.open(SessionKeys.MAIN, 7, changed, 0, changed.length), "byte " + i);
        }
        assertNull(remote.open(SessionKeys.MAIN, 7, sealed, 0, SessionKeys.TAG - 1));
        SessionKeys otherConnection =
                SessionKeys.derive(Endpoint.ROLE_REMOTE, new byte[] {1}, DH1, DH2, DH3);
        assertNull(otherConnection.open(SessionKeys.MAIN, 7, sealed, 0, sealed.length));
    }

    @Test
    void openReadsFromAnOffset() {
        byte[] sealed = local.seal(SessionKeys.BULK, 1, TEXT);
        byte[] framed = new byte[sealed.length + 2];
        System.arraycopy(sealed, 0, framed, 2, sealed.length);
        assertArrayEquals(TEXT, remote.open(SessionKeys.BULK, 1, framed, 2, sealed.length));
    }

    @Test
    void shortTagCoversTheOpenHeader() { // RF-145
        byte[] header = {0x4B, 0x70, 5};
        byte[] position = {1, 2, 3, 4, 5, 6, 7};
        byte[] sealed = local.sealShort(5, header, position);
        assertEquals(position.length + SessionKeys.SHORT_TAG, sealed.length);
        assertFalse(Arrays.equals(position, Arrays.copyOf(sealed, position.length)), "cifrado");
        assertArrayEquals(position, remote.openShort(5, header, sealed));
        assertNull(remote.openShort(6, header, sealed), "outro número");
        assertNull(remote.openShort(5, new byte[] {0x4B, 0x71, 5}, sealed), "outras indicações");
        byte[] changed = sealed.clone();
        changed[0] ^= 1;
        assertNull(remote.openShort(5, header, changed));
        assertNull(remote.openShort(5, header, new byte[3]));
        assertNull(local.openShort(5, header, sealed), "o próprio envio");
    }

    @Test
    void numbersAreWidenedAndNeverRepeated() { // RF-141
        assertEquals(0, local.next(SessionKeys.MAIN));
        assertEquals(1, local.next(SessionKeys.MAIN));
        assertEquals(0, local.next(SessionKeys.BULK), "cada sequência tem a sua numeração");

        assertEquals(0, remote.widen(SessionKeys.MAIN, 0, 16));
        remote.accept(SessionKeys.MAIN, 0);
        assertEquals(-1, remote.widen(SessionKeys.MAIN, 0, 16), "repetido");
        assertEquals(5, remote.widen(SessionKeys.MAIN, 5, 16));
        remote.accept(SessionKeys.MAIN, 0xFFFE);
        assertEquals(0x10001, remote.widen(SessionKeys.MAIN, 1, 16), "passa da volta");
        remote.accept(SessionKeys.SHORT, 300);
        assertEquals(301, remote.widen(SessionKeys.SHORT, 301 & 0xFF, 8));
        assertEquals(-1, remote.widen(SessionKeys.SHORT, 300 & 0xFF, 8));
    }
}
