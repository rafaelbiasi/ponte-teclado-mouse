package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Sequência confiável sem o restante do canal: fragmentos, confirmação e reenvio (RF-116). */
class ReliableStreamTest {
    private static final int MAX = 63;

    private final ReliableStream sender = new ReliableStream(Segment.DATA, 1000);
    private final ReliableStream receiver = new ReliableStream(Segment.DATA, 1000);
    private final List<byte[]> completed = new ArrayList<>();
    private long now = 1_000_000_000L;

    private static byte[] message(int size, int seed) {
        byte[] m = new byte[size];
        new Random(seed).nextBytes(m);
        return m;
    }

    /** Fragmentos que o envio libera agora, sem confirmação. */
    private List<byte[]> drain(int max) {
        List<byte[]> out = new ArrayList<>();
        for (byte[] f; (f = sender.next(now, max)) != null; ) {
            assertTrue(f.length <= max);
            out.add(f);
        }
        return out;
    }

    private boolean deliver(byte[] fragment) {
        return receiver.receive(Segment.decode(fragment), completed);
    }

    /** Confirmação acumulada do recebedor ao envio. */
    private void acknowledge() {
        int next = receiver.ack();
        if (next >= 0) {
            sender.acknowledge(next, now);
        }
    }

    /** Troca até o fim, sem perdas. */
    private void runToEnd(int max) {
        for (int i = 0; i < 10_000 && sender.pending(); i++) {
            drain(max).forEach(this::deliver);
            acknowledge();
            now += 1_000_000L;
        }
        assertFalse(sender.pending());
    }

    @Test
    void largeMessageIsSplitAndJoinedInOrder() {
        byte[] a = message(500, 1);
        byte[] b = message(10, 2);
        sender.add(a);
        sender.add(b);
        runToEnd(16);
        assertEquals(2, completed.size());
        assertArrayEquals(a, completed.get(0));
        assertArrayEquals(b, completed.get(1));
        assertEquals(0, sender.unconfirmed());
    }

    @Test
    void atMostAWindowIsSentBeforeTheAck() {
        sender.add(message(1000, 3));
        List<byte[]> first = drain(MAX);
        assertEquals(ReliableStream.WINDOW, first.size());
        assertTrue(drain(MAX).isEmpty(), "espera a confirmação");
        deliver(first.get(0));
        acknowledge();
        assertEquals(1, drain(MAX).size(), "um confirmado libera mais um");
    }

    @Test
    void unconfirmedFragmentsAreResentFromTheFirst() {
        sender.add(message(200, 4));
        List<byte[]> sent = drain(MAX);
        deliver(sent.get(0)); // os demais se perdem
        acknowledge();
        now += ReliableStream.RETRANSMIT_NANOS - 1;
        assertTrue(drain(MAX).isEmpty(), "antes do prazo, nada é reenviado");
        now += 2;
        List<byte[]> resent = drain(MAX);
        assertArrayEquals(sent.get(1), resent.get(0), "a partir do primeiro não confirmado");
        resent.forEach(this::deliver);
        acknowledge();
        runToEnd(MAX);
        assertArrayEquals(message(200, 4), completed.getFirst());
    }

    @Test
    void repeatedOrOutOfOrderFragmentsAreIgnoredAndTheAckTellsWhatIsExpected() {
        sender.add(message(200, 5));
        List<byte[]> sent = drain(MAX);
        deliver(sent.get(0));
        deliver(sent.get(0));
        deliver(sent.get(2));
        assertEquals(1, receiver.ack(), "espera o segundo");
        assertEquals(-1, receiver.ack(), "nada mais a confirmar");
        assertTrue(completed.isEmpty());
    }

    @Test
    void oldAckIsIgnored() {
        sender.add(message(200, 6));
        drain(MAX);
        long before = sender.unconfirmed();
        sender.acknowledge(0, now); // nada recebido ainda
        sender.acknowledge(200, now); // fora da janela
        assertEquals(before, sender.unconfirmed());
    }

    @Test
    void messageLargerThanTheLimitIsRefusedAndTheNextArrives() {
        ReliableStream small = new ReliableStream(Segment.DATA, 100);
        sender.add(message(150, 7));
        sender.add(message(50, 8));
        boolean refused = false;
        for (int i = 0; i < 1000 && sender.pending(); i++) {
            for (byte[] f : drain(MAX)) {
                refused |= !small.receive(Segment.decode(f), completed);
            }
            int next = small.ack();
            if (next >= 0) {
                sender.acknowledge(next, now);
            }
        }
        assertTrue(refused);
        assertEquals(1, completed.size());
        assertArrayEquals(message(50, 8), completed.getFirst());
    }

    @Test
    void cancelledMessageIsDiscardedByThePeer() { // RF-136
        sender.add(message(500, 9));
        drain(MAX).forEach(this::deliver);
        acknowledge();
        sender.cancel();
        sender.add(message(20, 10));
        runToEnd(MAX);
        assertEquals(1, completed.size(), "a parte já recebida foi descartada");
        assertArrayEquals(message(20, 10), completed.getFirst());
    }

    @Test
    void cancelBeforeSendingSendsNothing() {
        sender.add(message(500, 11));
        sender.cancel();
        assertFalse(sender.pending());
        assertEquals(0, sender.unconfirmed());
    }

    @Test
    void numbersWrapAroundAfter255() {
        for (int i = 0; i < 300; i++) {
            sender.add(message(5, i));
        }
        runToEnd(MAX);
        assertEquals(300, completed.size());
        assertArrayEquals(message(5, 299), completed.getLast());
    }

    @Test
    void retransmitDeadlineCanBeShortened() { // RF-116, Anexo A.9
        sender.retransmitAfter(ReliableStream.CONTROL_RETRANSMIT_NANOS);
        sender.add(message(10, 7));
        byte[] sent = drain(MAX).getFirst(); // perdido
        now += ReliableStream.CONTROL_RETRANSMIT_NANOS - 1;
        assertTrue(drain(MAX).isEmpty());
        now += 2;
        assertArrayEquals(sent, sender.next(now, MAX));
    }

    @Test
    void fragmentCreatedBeforeTheLimitIsResentAsItIsAndTheRestUsesSmallBlocks() { // RF-119
        sender.add(message(100, 12));
        List<byte[]> sent = drain(MAX);
        now += ReliableStream.RETRANSMIT_NANOS + 1;
        sender.add(message(30, 13)); // como o posicionamento pedido na chegada
        assertArrayEquals(sent.get(0), sender.next(now, 16), "reenviado sem esperar o controle");
        assertArrayEquals(sent.get(1), sender.next(now, 16));
        List<byte[]> after = drain(16);
        assertFalse(after.isEmpty(), "o que vem depois não fica parado");
        assertTrue(after.stream().allMatch(f -> f.length <= 16), "em blocos pequenos");
        for (byte[] f : sent) {
            deliver(f);
        }
        for (byte[] f : after) {
            deliver(f);
        }
        acknowledge();
        runToEnd(16);
        assertEquals(2, completed.size());
        assertArrayEquals(message(30, 13), completed.getLast());
    }

    @Test
    void messagesArriveIntactDespiteLoss() { // RF-116
        Random random = new Random(13);
        List<byte[]> sent = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            sent.add(message(random.nextInt(300), 100 + i));
            sender.add(sent.getLast());
        }
        for (int i = 0; i < 100_000 && (sender.pending() || completed.size() < 50); i++) {
            for (byte[] f : drain(MAX)) {
                if (random.nextInt(4) != 0) {
                    deliver(f);
                }
            }
            if (random.nextInt(4) != 0) {
                acknowledge();
            }
            now += 1_000_000L;
        }
        assertEquals(sent.size(), completed.size());
        for (int i = 0; i < sent.size(); i++) {
            assertArrayEquals(sent.get(i), completed.get(i), "mensagem " + i);
        }
    }

    @Test
    void groupedAcksComeEveryFourFragmentsOrAfterTheDelay() { // Anexo A.9 e B
        receiver.delayAcks(ReliableStream.ACK_DELAY_NANOS);
        sender.add(message(1_000, 3));
        List<byte[]> fragments = drain(MAX);
        for (int i = 0; i < 3; i++) {
            receiver.receive(Segment.decode(fragments.get(i)), completed, now);
        }
        assertFalse(receiver.ackDue(now), "três ainda não pedem confirmação");
        assertEquals(-1, receiver.ack(now));
        receiver.receive(Segment.decode(fragments.get(3)), completed, now);
        assertEquals(4, receiver.ack(now), "a quarta, sim");
        receiver.receive(Segment.decode(fragments.get(4)), completed, now);
        assertEquals(-1, receiver.ack(now + ReliableStream.ACK_DELAY_NANOS - 1));
        assertEquals(5, receiver.ack(now + ReliableStream.ACK_DELAY_NANOS), "no prazo");
    }

    @Test
    void groupedAcksConfirmTheEndOfAMessageAtOnce() { // Anexo B
        receiver.delayAcks(ReliableStream.ACK_DELAY_NANOS);
        sender.add(message(10, 4));
        receiver.receive(Segment.decode(drain(MAX).getFirst()), completed, now);
        assertEquals(1, receiver.ack(now));
        assertEquals(1, completed.size());
    }

    @Test
    void withoutDelayEveryFragmentIsConfirmed() { // RF-116
        sender.add(message(1_000, 5));
        receiver.receive(Segment.decode(drain(MAX).getFirst()), completed, now);
        assertEquals(1, receiver.ack(now));
    }
}
