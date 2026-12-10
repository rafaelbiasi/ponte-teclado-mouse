package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class EndpointTest {
    private static final long MILLI = 1_000_000L;
    private static final long ABSENCE = 3_000 * MILLI;

    /** Uma ponta com o que recebeu e as mudanças de situação. */
    static final class Side implements Endpoint.Listener {
        final List<Message> messages = new ArrayList<>();
        final List<Endpoint.State> states = new ArrayList<>();
        Endpoint endpoint;
        int max = 63;

        Side(int role) {
            endpoint =
                    new Endpoint(
                            role,
                            Endpoint.FEATURE_SCREENS | Endpoint.FEATURE_POSITION,
                            ABSENCE,
                            this);
        }

        @Override
        public void stateChanged(Endpoint.State state, int features) {
            states.add(state);
        }

        @Override
        public void received(Message message) {
            messages.add(message);
        }
    }

    private final Side local = new Side(Endpoint.ROLE_LOCAL);
    private final Side remote = new Side(Endpoint.ROLE_REMOTE);
    private long now = 1_000_000_000_000L;
    private final Random random = new Random(7);
    private double loss;
    private double corruption;
    private int largest;

    /**
     * Troca o que estiver pronto, nos dois sentidos, por {@code millis} ms simulados, em passos de
     * 1 ms.
     */
    private void run(long millis) {
        for (long i = 0; i < millis; i++) {
            now += MILLI;
            transfer(local, remote);
            transfer(remote, local);
        }
    }

    private void transfer(Side from, Side to) {
        for (byte[] s; (s = from.endpoint.next(now, from.max)) != null; ) {
            largest = Math.max(largest, s.length);
            if (random.nextDouble() < loss) {
                continue;
            }
            if (random.nextDouble() < corruption) {
                s[random.nextInt(s.length)] ^= (byte) (1 << random.nextInt(8));
            }
            to.endpoint.receive(s, now);
        }
    }

    private static Message.Screens screens(int count) {
        List<Message.ScreenInfo> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(
                    new Message.ScreenInfo(
                            1920 * i,
                            0,
                            1920,
                            1080,
                            125,
                            i == 0,
                            "DISPLAY" + (i + 1),
                            "Monitor genérico número " + i + " (GSM5B7F)"));
        }
        return new Message.Screens(list);
    }

    @Test
    void connectsInEitherOrder() { // EV-03
        run(1500);
        assertEquals(Endpoint.State.CONNECTED, local.endpoint.state());
        assertEquals(Endpoint.State.CONNECTED, remote.endpoint.state());
        assertEquals(
                Endpoint.FEATURE_SCREENS | Endpoint.FEATURE_POSITION, local.endpoint.features());
    }

    @Test
    void reliableMessagesArriveIntactAndInOrderDespiteLossAndCorruption() { // EV-07, EV-12, CE-03
        run(1500);
        loss = 0.2;
        corruption = 0.1;
        local.max = 16;
        remote.max = 16;
        List<Message> sent = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            Message m = i % 3 == 0 ? screens(1 + i % 16) : new Message.Place(i, i * 10, -i);
            sent.add(m);
            assertTrue((i % 3 == 0 ? remote : local).endpoint.send(m));
        }
        run(120_000); // com essas perdas, os ~575 fragmentos das telas levam dezenas de segundos
        assertEquals(
                sent.stream().filter(m -> !(m instanceof Message.Screens)).toList(),
                remote.messages);
        assertEquals(
                sent.stream().filter(m -> m instanceof Message.Screens).toList(), local.messages);
        assertTrue(
                local.endpoint.invalid() + remote.endpoint.invalid() > 0,
                "corrompidos foram descartados");
        assertEquals(Endpoint.State.CONNECTED, local.endpoint.state());
        assertTrue(largest <= 16, "blocos de até 16 bytes (EV-10)");
    }

    private static Message.ClipboardText text(int length, char c) {
        return new Message.ClipboardText(String.valueOf(c).repeat(length));
    }

    @Test
    void bulkMessagesArriveIntactDespiteLossAndCorruption() { // RF-135, EV-07
        run(1500);
        loss = 0.2;
        corruption = 0.1;
        Message.ClipboardText big = text(20_000, 'ç');
        assertTrue(local.endpoint.sendBulk(big));
        assertTrue(remote.endpoint.sendBulk(text(300, 'x')));
        run(120_000);
        assertEquals(List.of(big), remote.messages);
        assertEquals(List.of(text(300, 'x')), local.messages);
        assertEquals(0, local.endpoint.bulkUnconfirmed());
    }

    @Test
    void bulkDoesNotDelayOtherMessages() { // RF-118
        run(1500);
        local.endpoint.sendBulk(text(60_000, 'a'));
        run(50);
        local.endpoint.send(new Message.Place(9, 1, 2));
        run(20);
        assertEquals(new Message.Place(9, 1, 2), remote.messages.getFirst());
        assertTrue(local.endpoint.bulkUnconfirmed() > 20_000, "o texto ainda está a caminho");
        run(20_000);
        assertEquals(text(60_000, 'a'), remote.messages.getLast());
    }

    @Test
    void cancelledBulkIsDiscardedByThePeer() { // RF-136
        run(1500);
        local.endpoint.sendBulk(text(10_000, 'a'));
        run(30);
        long before = local.endpoint.bulkUnconfirmed();
        assertTrue(before > 0 && before < 10_000, "metade do caminho: " + before);
        local.endpoint.cancelBulk();
        local.endpoint.sendBulk(text(50, 'b'));
        run(1000);
        assertEquals(List.of(text(50, 'b')), remote.messages);
        assertEquals(0, local.endpoint.bulkUnconfirmed());
        assertEquals(0, remote.endpoint.invalid());
    }

    @Test
    void bulkKeepsItsIntervalDuringControl() { // EV-11
        run(1500);
        local.endpoint.bulkInterval(Endpoint.CONTROL_BULK_NANOS);
        local.max = 16;
        local.endpoint.sendBulk(text(1_000, 'a'));
        int[] blocks = {0};
        for (int i = 0; i < 1_000; i++) {
            now += MILLI;
            for (byte[] s; (s = local.endpoint.next(now, local.max)) != null; ) {
                if (Segment.decode(s).kind() == Segment.BULK) {
                    blocks[0]++;
                }
                remote.endpoint.receive(s, now);
            }
            transfer(remote, local);
        }
        assertTrue(blocks[0] <= 51, blocks[0] + " blocos em 1 s");
        assertTrue(blocks[0] >= 45, blocks[0] + " blocos em 1 s");
    }

    @Test
    void onlyTheLatestPositionIsSent() { // EV-08
        run(1500);
        for (int i = 0; i < 10; i++) {
            remote.endpoint.latest(new Message.Position(i, i, 0, true));
        }
        run(10);
        assertEquals(List.of(new Message.Position(9, 9, 0, true)), local.messages);
    }

    @Test
    void lostPositionIsNotResent() { // EV-08
        run(1500);
        loss = 1;
        remote.endpoint.latest(new Message.Position(1, 1, 0, true));
        run(10);
        loss = 0;
        run(1000);
        assertTrue(local.messages.isEmpty());
    }

    @Test
    void absenceIsNoticedWithinThreeSeconds() { // EV-05
        run(1500);
        loss = 1;
        run(3100);
        assertEquals(Endpoint.State.ABSENT, local.endpoint.state());
        assertEquals(Endpoint.State.ABSENT, local.states.getLast());
        assertFalse(local.endpoint.send(new Message.Place(1, 0, 0)), "sem conexão, nada é enviado");
        loss = 0;
        run(2500);
        assertEquals(Endpoint.State.CONNECTED, local.endpoint.state());
    }

    @Test
    void restartedPeerStartsANewSession() { // EV-03
        run(1500);
        remote.endpoint.send(screens(2));
        run(100);
        assertEquals(1, local.messages.size());
        remote.endpoint =
                new Endpoint(Endpoint.ROLE_REMOTE, Endpoint.FEATURE_SCREENS, ABSENCE, remote);
        run(2500);
        assertEquals(
                List.of(Endpoint.State.CONNECTED, Endpoint.State.ABSENT, Endpoint.State.CONNECTED),
                local.states);
        assertEquals(
                Endpoint.FEATURE_SCREENS, local.endpoint.features(), "só o que os dois suportam");
        remote.endpoint.send(screens(3));
        run(100);
        assertEquals(screens(3), local.messages.getLast());
    }

    @Test
    void otherVersionIsIncompatible() { // EV-04
        byte[] hello =
                new Segment(Segment.HELLO, 0, new byte[] {9, 2, 0, 0, 0, 1, 0, 0, 0, 0, 3})
                        .encode();
        local.endpoint.receive(hello, now);
        assertEquals(Endpoint.State.INCOMPATIBLE, local.endpoint.state());
        assertFalse(local.endpoint.send(new Message.Place(1, 0, 0)));
    }

    @Test
    void foreignDataIsDiscarded() { // EV-12, princípio 4
        run(1500);
        local.endpoint.receive(new byte[] {1, 2, 3, 4, 5}, now);
        local.endpoint.receive(new Segment(Segment.DATAGRAM, 0, new byte[] {99, 1}).encode(), now);
        local.endpoint.receive(
                new Segment(Segment.DATAGRAM, 0, new byte[] {Message.POSITION, 1}).encode(), now);
        assertEquals(3, local.endpoint.invalid());
        assertTrue(local.messages.isEmpty());
        assertEquals(Endpoint.State.CONNECTED, local.endpoint.state());
    }
}
