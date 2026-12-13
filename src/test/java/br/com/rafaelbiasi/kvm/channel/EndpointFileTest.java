package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** A sequência dos arquivos no canal, abaixo da área de transferência (RF-162). */
class EndpointFileTest {
    private static final long MILLI = 1_000_000L;

    private final EndpointTest.Side local = new EndpointTest.Side(Endpoint.ROLE_LOCAL);
    private final EndpointTest.Side remote = new EndpointTest.Side(Endpoint.ROLE_REMOTE);
    private long now = 1_000_000_000_000L;
    private final Random random = new Random(3);
    private double loss;
    private double corruption;

    /** Tipos dos blocos enviados pelo computador local, na ordem. */
    private final List<Integer> sent = new ArrayList<>();

    /** Tipos dos blocos enviados pelo computador remoto, na ordem. */
    private final List<Integer> answered = new ArrayList<>();

    /** Um bloco por ms em cada sentido. */
    private void run(long millis) {
        for (long i = 0; i < millis; i++) {
            now += MILLI;
            transfer(local, remote, true);
            transfer(remote, local, false);
        }
    }

    private void transfer(EndpointTest.Side from, EndpointTest.Side to, boolean record) {
        byte[] s = from.endpoint.next(now, from.max);
        if (s == null) {
            return;
        }
        (record ? sent : answered).add(Segment.decode(s).kind());
        if (random.nextDouble() < loss) {
            return;
        }
        if (random.nextDouble() < corruption) {
            s[random.nextInt(s.length)] ^= (byte) (1 << random.nextInt(8));
        }
        to.endpoint.receive(s, now);
    }

    private static Message.FileData part(int offset, int length, long seed) {
        byte[] data = new byte[length];
        new Random(seed).nextBytes(data);
        return new Message.FileData(7, offset, data);
    }

    private static Endpoint.Packed packed(Message m) {
        return Endpoint.pack(m);
    }

    @Test
    void filePartsArriveIntactDespiteLossAndCorruption() { // RF-161, RF-116
        run(1500);
        loss = 0.2;
        corruption = 0.1;
        List<Message> parts = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Message.FileData p = part(i * Message.FILE_CHUNK, Message.FILE_CHUNK, i);
            parts.add(p);
            assertTrue(local.endpoint.files().send(packed(p)));
        }
        run(120_000);
        assertEquals(parts, remote.messages);
        assertEquals(0, local.endpoint.files().unconfirmed());
    }

    @Test
    void clipboardPausesTheFileWhichContinuesAfterIt() { // RF-162, CA-89
        run(1500);
        Message.FileData p = part(0, Message.FILE_CHUNK, 1);
        local.endpoint.files().send(packed(p));
        run(100);
        assertTrue(sent.contains(Segment.FILE), "o arquivo começou");
        assertTrue(local.endpoint.files().unconfirmed() > 0);

        Message.ClipboardText text = new Message.ClipboardText(TestText.noise(3_000, 2));
        local.endpoint.bulk().send(text);
        sent.clear();
        run(1);
        assertTrue(local.endpoint.files().paused());
        while (local.endpoint.bulk().unconfirmed() > 0) {
            run(1);
        }
        int lastBulk = sent.lastIndexOf(Segment.BULK);
        assertTrue(lastBulk > 0);
        assertFalse(
                sent.subList(0, lastBulk).contains(Segment.FILE),
                "uma só transmissão de dados por vez: o arquivo espera o texto");
        assertEquals(List.of(text), remote.messages);

        run(10_000);
        assertFalse(local.endpoint.files().paused());
        assertEquals(List.of(text, p), remote.messages, "o arquivo continua sozinho");
    }

    @Test
    void fileDoesNotDelayOtherMessages() { // RF-118, RF-162
        run(1500);
        local.endpoint.files().send(packed(part(0, Message.FILE_CHUNK, 4)));
        run(50);
        Message.Place place = new Message.Place(9, 1, 2);
        local.endpoint.send(place);
        run(10);
        assertEquals(place, remote.messages.getFirst());
    }

    @Test
    void receiverOfAFileStillSendsItsOwnMessages() { // RF-162
        run(1500);
        for (int i = 0; i < 4; i++) {
            local.endpoint
                    .files()
                    .send(packed(part(i * Message.FILE_CHUNK, Message.FILE_CHUNK, i)));
        }
        run(100);
        // Cada bloco recebido pede uma confirmação, mas elas não ocupam todas as vagas.
        Message.Place reply = new Message.Place(3, 4, 5);
        remote.endpoint.send(reply);
        run(20);
        assertEquals(List.of(reply), local.messages);
    }

    @Test
    void cancelledFileIsDiscardedByThePeer() { // RF-161
        run(1500);
        local.endpoint.files().send(packed(part(0, Message.FILE_CHUNK, 5)));
        run(30);
        long before = local.endpoint.files().unconfirmed();
        assertTrue(before > 0 && before < Message.FILE_CHUNK, "a caminho: " + before);
        local.endpoint.files().cancel();
        Message.FileData other = part(0, 100, 6);
        local.endpoint.files().send(packed(other));
        run(1000);
        assertEquals(List.of(other), remote.messages);
        assertEquals(0, remote.endpoint.invalid());
    }

    @Test
    void fileKeepsTheBulkIntervalDuringControl() { // RF-120
        run(1500);
        local.endpoint.control(true);
        local.max = 16;
        local.endpoint.files().send(packed(part(0, 2_000, 7)));
        sent.clear();
        run(1_000);
        long blocks = sent.stream().filter(k -> k == Segment.FILE).count();
        assertTrue(blocks <= 51 && blocks >= 45, blocks + " blocos em 1 s");
    }

    @Test
    void fileAcksAreGroupedOutsideControlOnly() { // Anexo A.9 e B
        run(1500);
        local.endpoint.files().send(packed(part(0, Message.FILE_CHUNK, 8)));
        answered.clear();
        run(3_000);
        long fragments = sent.stream().filter(k -> k == Segment.FILE).count();
        long acks = answered.stream().filter(k -> k == Segment.SEALED_FILE_ACK).count();
        assertTrue(fragments > 200, fragments + " fragmentos");
        assertTrue(acks * 3 < fragments, acks + " confirmações para " + fragments + " fragmentos");

        local.endpoint.control(true);
        remote.endpoint.control(true);
        local.max = 16;
        local.endpoint.files().send(packed(part(0, 2_000, 9)));
        sent.clear();
        answered.clear();
        run(1_000);
        fragments = sent.stream().filter(k -> k == Segment.FILE).count();
        acks = answered.stream().filter(k -> k == Segment.SEALED_FILE_ACK).count();
        assertTrue(fragments > 20, fragments + " fragmentos durante o controle");
        assertEquals(fragments, acks, "durante o controle, uma confirmação para cada um");
    }
}
