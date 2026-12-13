package br.com.rafaelbiasi.kvm.adapter;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InterruptedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExchangeTest {
    /** Adaptador que responde a cada comando com os bytes preparados. */
    private static final class Scripted implements Transport {
        final Deque<byte[]> replies = new ArrayDeque<>();
        final List<byte[]> written = new ArrayList<>();
        private byte[] pending = {};

        void inject(byte[] bytes) {
            pending = concat(pending, bytes);
        }

        @Override
        public void open() {}

        @Override
        public void setBaud(int baud) {}

        @Override
        public void write(byte[] data) {
            written.add(data);
            byte[] r = replies.poll();
            if (r != null) {
                inject(r);
            }
        }

        @Override
        public int read(byte[] buffer, int timeoutMillis) throws InterruptedIOException {
            int n = poll(buffer);
            if (n == 0) {
                try {
                    Thread.sleep(Math.min(timeoutMillis, 5));
                } catch (InterruptedException e) {
                    throw new InterruptedIOException();
                }
            }
            return n;
        }

        @Override
        public int poll(byte[] buffer) {
            int n = Math.min(buffer.length, pending.length);
            System.arraycopy(pending, 0, buffer, 0, n);
            pending = Arrays.copyOfRange(pending, n, pending.length);
            return n;
        }

        @Override
        public void discardInput() {
            pending = new byte[0];
        }

        @Override
        public void close() {}
    }

    private static final byte[] INFO = {0x38, 1, 2, 0, 0, 0, 0, 0};

    private final Scripted adapter = new Scripted();
    private final List<byte[]> spontaneous = new ArrayList<>();
    private final List<byte[]> channel = new ArrayList<>();
    private final Exchange exchange = new Exchange(adapter, 0, 100, spontaneous::add, channel::add);

    private static byte[] reply(int command, byte... data) {
        return Ch9329.frame(0, command, data);
    }

    private static byte[] concat(byte[]... parts) {
        byte[] out = {};
        for (byte[] p : parts) {
            byte[] joined = Arrays.copyOf(out, out.length + p.length);
            System.arraycopy(p, 0, joined, out.length, p.length);
            out = joined;
        }
        return out;
    }

    @Test
    void replyDataIsReturned() throws Exception {
        adapter.replies.add(reply(0x81, INFO));
        assertArrayEquals(INFO, exchange.call(Ch9329.GET_INFO));
        assertArrayEquals(Ch9329.frame(0, Ch9329.GET_INFO), adapter.written.getFirst());
    }

    @Test
    void spontaneousStatusAndChannelDataAreSeparated() throws Exception {
        byte[] data = {9, 8, 7};
        adapter.replies.add(concat(reply(0x81, INFO), reply(0x87, data), reply(0x82, (byte) 0)));
        assertArrayEquals(new byte[] {0}, exchange.call(Ch9329.KEYBOARD, new byte[8]));
        assertEquals(1, spontaneous.size());
        assertArrayEquals(INFO, spontaneous.getFirst());
        assertEquals(1, channel.size());
        assertArrayEquals(data, channel.getFirst());
    }

    @Test
    void statusArrivedBeforeTheRequestIsNotItsReply() throws Exception {
        adapter.inject(reply(0x81, new byte[] {0x38, 1, 7, 0, 0, 0, 0, 0}));
        adapter.replies.add(reply(0x81, INFO));
        assertArrayEquals(INFO, exchange.call(Ch9329.GET_INFO));
        assertEquals(1, spontaneous.size());
    }

    @Test
    void pumpDeliversDataWithoutACommand() throws Exception {
        adapter.inject(reply(0x87, new byte[] {1, 2}));
        exchange.pump();
        assertArrayEquals(new byte[] {1, 2}, channel.getFirst());
        assertTrue(adapter.written.isEmpty());
    }

    @Test
    void refusalIsReported() {
        adapter.replies.add(reply(0xC2, (byte) 0xE5));
        AdapterException e =
                assertThrows(AdapterException.class, () -> exchange.call(Ch9329.KEYBOARD));
        assertEquals(AdapterException.Cause.REFUSED, e.cause);
        assertTrue(e.getMessage().contains("parâmetro incorreto"), e.getMessage());

        adapter.replies.add(reply(0x82, (byte) 0xE6));
        e = assertThrows(AdapterException.class, () -> exchange.call(Ch9329.KEYBOARD));
        assertEquals(AdapterException.Cause.REFUSED, e.cause);
    }

    @Test
    void silenceEndsAtTheTimeLimit() {
        long start = System.nanoTime();
        AdapterException e =
                assertThrows(AdapterException.class, () -> exchange.call(Ch9329.GET_INFO));
        assertEquals(AdapterException.Cause.NO_RESPONSE, e.cause);
        // A espera termina quando falta menos de 1 ms para o limite.
        assertTrue(System.nanoTime() - start >= 99_000_000L);
    }

    @Test
    void wrongChecksumOrAddressIsInvalid() throws Exception {
        byte[] bad = reply(0x82, (byte) 0);
        bad[bad.length - 1]++;
        adapter.replies.add(bad);
        assertThrows(AdapterException.class, () -> exchange.call(Ch9329.KEYBOARD));

        Exchange addressed = new Exchange(adapter, 1, 100);
        adapter.replies.add(Ch9329.frame(2, 0x82, (byte) 0));
        AdapterException e =
                assertThrows(AdapterException.class, () -> addressed.call(Ch9329.KEYBOARD));
        assertTrue(e.getMessage().contains("inválida"), e.getMessage());
        adapter.replies.add(Ch9329.frame(0, 0x82, (byte) 0));
        assertArrayEquals(new byte[] {0}, addressed.call(Ch9329.KEYBOARD), "endereço 0");
    }

    @Test
    void unexpectedLengthIsRefused() {
        adapter.replies.add(reply(0x81, (byte) 0x38));
        AdapterException e =
                assertThrows(AdapterException.class, () -> exchange.call(Ch9329.GET_INFO));
        assertEquals(AdapterException.Cause.OTHER, e.cause);
    }

    @Test
    void releaseIgnoresTheLateReplyOfAnotherCommand() throws Exception {
        byte[] late = reply(0x85, (byte) 0);
        adapter.replies.add(concat(late, reply(0x82, (byte) 0)));
        exchange.release(Ch9329.KEYBOARD, 100, new byte[8]);

        adapter.replies.add(concat(late, reply(0x82, (byte) 0)));
        assertThrows(
                AdapterException.class,
                () -> exchange.call(Ch9329.KEYBOARD, new byte[8]),
                "fora da soltura, é uma resposta inesperada");
    }

    @Test
    void postedBlocksAreAnsweredInOrderBeforeTheNextCommand() throws Exception { // Anexo A.9
        exchange.post(Ch9329.CHANNEL_SEND, (byte) 1);
        exchange.post(Ch9329.CHANNEL_SEND, (byte) 2);
        assertEquals(2, exchange.posted());
        // As duas respostas e dados do canal chegam antes da resposta da tecla.
        adapter.replies.add(
                concat(
                        reply(0x86, (byte) 0),
                        reply(0x87, (byte) 9),
                        reply(0x86, (byte) 0),
                        reply(0x82, (byte) 0)));
        assertArrayEquals(new byte[] {0}, exchange.call(Ch9329.KEYBOARD, new byte[8]));
        assertEquals(0, exchange.posted());
        assertEquals(1, channel.size());
        assertNull(exchange.takePostRefusal());
    }

    @Test
    void refusedPostedBlockIsKeptForTheChannel() throws Exception { // RF-121
        exchange.post(Ch9329.CHANNEL_SEND, (byte) 1);
        adapter.inject(reply(0xC6, (byte) 0xE5));
        assertTrue(exchange.awaitPosted());
        AdapterException e = exchange.takePostRefusal();
        assertNotNull(e);
        assertEquals(AdapterException.Cause.REFUSED, e.cause);
        assertNull(exchange.takePostRefusal(), "só uma vez");
    }

    @Test
    void lateBlockReplyIsNotTakenForTheNextCommand() throws Exception { // Anexo A.4
        exchange.post(Ch9329.CHANNEL_SEND, (byte) 1);
        assertFalse(exchange.awaitPosted(), "sem resposta no prazo");
        assertEquals(0, exchange.posted());
        adapter.replies.add(concat(reply(0x86, (byte) 0), reply(0x81, INFO)));
        assertArrayEquals(INFO, exchange.call(Ch9329.GET_INFO));
    }
}
