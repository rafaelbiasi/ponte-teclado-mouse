package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

public class EndpointTest {
    private static final long MILLI = 1_000_000L;
    private static final long ABSENCE = 3_000 * MILLI;

    /** Uma ponta com o que recebeu e as mudanças de situação. */
    public static final class Side implements Endpoint.Listener {
        public final List<Message> messages = new ArrayList<>();
        final List<Endpoint.State> states = new ArrayList<>();
        public Endpoint endpoint;
        int max = 63;

        final List<String> warnings = new ArrayList<>();

        public Side(int role) {
            this(role, TestKeys.of(role));
        }

        Side(int role, Pairing pairing) {
            endpoint =
                    new Endpoint(
                            role,
                            Endpoint.FEATURE_SCREENS | Endpoint.FEATURE_POSITION,
                            ABSENCE,
                            pairing,
                            this);
        }

        @Override
        public void warning(String text) {
            warnings.add(text);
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
    void connectsInEitherOrder() { // RF-112
        run(1500);
        assertEquals(Endpoint.State.CONNECTED, local.endpoint.state());
        assertEquals(Endpoint.State.CONNECTED, remote.endpoint.state());
        assertEquals(
                Endpoint.FEATURE_SCREENS | Endpoint.FEATURE_POSITION, local.endpoint.features());
    }

    @Test
    void reliableMessagesArriveIntactAndInOrderDespiteLossAndCorruption() { // RF-116, RF-121, CA-45
        run(1500);
        loss = 0.2;
        corruption = 0.1;
        local.max = 16;
        remote.max = 16;
        largest = 0; // a troca de chaves, antes do controle, usa blocos maiores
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
        assertTrue(largest <= 16, "blocos de até 16 bytes (RF-119)");
    }

    private static Message.ClipboardText text(int length, char c) {
        return new Message.ClipboardText(String.valueOf(c).repeat(length));
    }

    @Test
    void bulkMessagesArriveIntactDespiteLossAndCorruption() { // RF-135, RF-116
        run(1500);
        loss = 0.2;
        corruption = 0.1;
        Message.ClipboardText big = text(20_000, 'ç');
        assertTrue(local.endpoint.bulk().send(big));
        assertTrue(remote.endpoint.bulk().send(text(300, 'x')));
        run(120_000);
        assertEquals(List.of(big), remote.messages);
        assertEquals(List.of(text(300, 'x')), local.messages);
        assertEquals(0, local.endpoint.bulk().unconfirmed());
    }

    @Test
    void bulkDoesNotDelayOtherMessages() { // RF-118
        run(1500);
        Message.ClipboardText big = new Message.ClipboardText(TestText.noise(120_000, 1));
        local.endpoint.bulk().send(big);
        run(50);
        local.endpoint.send(new Message.Place(9, 1, 2));
        run(20);
        assertEquals(new Message.Place(9, 1, 2), remote.messages.getFirst());
        assertTrue(local.endpoint.bulk().unconfirmed() > 20_000, "o texto ainda está a caminho");
        run(20_000);
        assertEquals(big, remote.messages.getLast());
    }

    @Test
    void cancelledBulkIsDiscardedByThePeer() { // RF-136
        run(1500);
        local.endpoint.bulk().send(new Message.ClipboardText(TestText.noise(20_000, 2)));
        run(30);
        long before = local.endpoint.bulk().unconfirmed();
        assertTrue(before > 0 && before < 20_000, "metade do caminho: " + before);
        local.endpoint.bulk().cancel();
        local.endpoint.bulk().send(text(50, 'b'));
        run(1000);
        assertEquals(List.of(text(50, 'b')), remote.messages);
        assertEquals(0, local.endpoint.bulk().unconfirmed());
        assertEquals(0, remote.endpoint.invalid());
    }

    @Test
    void bulkKeepsItsIntervalDuringControl() { // RF-120
        run(1500);
        local.endpoint.control(true);
        local.max = 16;
        local.endpoint.bulk().send(new Message.ClipboardText(TestText.noise(1_000, 3)));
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
    void lostDataIsResentSoonerDuringControl() { // RF-116, RF-130, Anexo A.9
        run(1500);
        boolean[] dropNext = {true};
        java.util.function.UnaryOperator<byte[]> loseFirstData =
                s -> {
                    if (dropNext[0] && Segment.decode(s).kind() == Segment.DATA) {
                        dropNext[0] = false;
                        return null;
                    }
                    return s;
                };
        Message.Place during = new Message.Place(1, 10, 20);
        local.endpoint.control(true);
        local.endpoint.send(during);
        run(60, local, remote, loseFirstData);
        assertTrue(remote.messages.contains(during), "durante o controle, em até 60 ms");

        Message.Place after = new Message.Place(2, 30, 40);
        local.endpoint.control(false);
        dropNext[0] = true;
        local.endpoint.send(after);
        run(150, local, remote, loseFirstData);
        assertFalse(remote.messages.contains(after), "fora do controle, o prazo é maior");
        run(100, local, remote, loseFirstData);
        assertTrue(remote.messages.contains(after));
    }

    @Test
    void onlyTheLatestPositionIsSent() { // RF-117
        run(1500);
        for (int i = 0; i < 10; i++) {
            remote.endpoint.latest(new Message.Position(i, i, 0, true));
        }
        run(10);
        assertEquals(List.of(new Message.Position(9, 9, 0, true)), local.messages);
    }

    @Test
    void lostPositionIsNotResent() { // RF-117
        run(1500);
        loss = 1;
        remote.endpoint.latest(new Message.Position(1, 1, 0, true));
        run(10);
        loss = 0;
        run(1000);
        assertTrue(local.messages.isEmpty());
    }

    @Test
    void absenceIsNoticedWithinThreeSeconds() { // RF-114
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
    void restartedPeerStartsANewSession() { // RF-112
        run(1500);
        remote.endpoint.send(screens(2));
        run(100);
        assertEquals(1, local.messages.size());
        remote.endpoint =
                new Endpoint(
                        Endpoint.ROLE_REMOTE,
                        Endpoint.FEATURE_SCREENS,
                        ABSENCE,
                        TestKeys.of(Endpoint.ROLE_REMOTE),
                        remote);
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

    /** Uma ponta com os recursos indicados, em vez dos de {@link Side}. */
    private static void features(Side side, int role, int features) {
        side.endpoint = new Endpoint(role, features, ABSENCE, TestKeys.of(role), side);
    }

    @Test
    void featuresBeyondTheFirstByteReachTheOtherSide() {
        int both = Endpoint.FEATURE_SCREENS | Endpoint.FEATURE_ARRIVAL;
        features(local, Endpoint.ROLE_LOCAL, both);
        features(remote, Endpoint.ROLE_REMOTE, both);
        run(1500);
        assertEquals(both, local.endpoint.features());
        assertEquals(both, remote.endpoint.features());
    }

    @Test
    void aPeerWithOnlyTheFirstFeatureByteConnectsWithoutTheOthers() {
        int both = Endpoint.FEATURE_SCREENS | Endpoint.FEATURE_ARRIVAL;
        features(local, Endpoint.ROLE_LOCAL, both);
        features(remote, Endpoint.ROLE_REMOTE, both);
        // A apresentação das versões anteriores tem 11 bytes.
        run(
                1500,
                remote,
                local,
                s -> {
                    Segment seg = Segment.decode(s);
                    return seg.kind() == Segment.HELLO
                            ? new Segment(Segment.HELLO, 0, Arrays.copyOf(seg.body(), 11)).encode()
                            : s;
                });
        assertEquals(Endpoint.State.CONNECTED, local.endpoint.state());
        assertEquals(Endpoint.FEATURE_SCREENS, local.endpoint.features());
        assertEquals(0, local.endpoint.invalid());
    }

    @Test
    void otherVersionIsIncompatible() { // RF-113
        byte[] hello =
                new Segment(Segment.HELLO, 0, new byte[] {9, 2, 0, 0, 0, 1, 0, 0, 0, 0, 3})
                        .encode();
        local.endpoint.receive(hello, now);
        assertEquals(Endpoint.State.INCOMPATIBLE, local.endpoint.state());
        assertFalse(local.endpoint.send(new Message.Place(1, 0, 0)));
    }

    @Test
    void foreignDataIsDiscarded() { // RF-121, seção 1.1
        run(1500);
        local.endpoint.receive(new byte[] {1, 2, 3, 4, 5}, now);
        local.endpoint.receive(new Segment(Segment.DATAGRAM, 0, new byte[] {99, 1}).encode(), now);
        local.endpoint.receive(
                new Segment(Segment.DATAGRAM, 0, new byte[] {(byte) Message.Kind.POSITION.id, 1})
                        .encode(),
                now);
        assertEquals(3, local.endpoint.invalid());
        assertTrue(local.messages.isEmpty());
        assertEquals(Endpoint.State.CONNECTED, local.endpoint.state());
    }

    // ---------------------------------------------------------------- cifra e pareamento

    /** Todos os blocos de {@code from} passam por {@code tap} antes de chegar a {@code to}. */
    private void run(long millis, Side a, Side b, java.util.function.UnaryOperator<byte[]> tap) {
        for (long i = 0; i < millis; i++) {
            now += MILLI;
            for (byte[] s; (s = a.endpoint.next(now, a.max)) != null; ) {
                byte[] t = tap.apply(s);
                if (t != null) {
                    b.endpoint.receive(t, now);
                }
            }
            for (byte[] s; (s = b.endpoint.next(now, b.max)) != null; ) {
                a.endpoint.receive(s, now);
            }
        }
    }

    @Test
    void unpairedComputersShowTheSameCodeAndConnectOnlyAfterBothConfirm() { // RF-142, CA-60
        Pairing localKeys = Pairing.inMemory();
        Pairing remoteKeys = Pairing.inMemory();
        Side l = new Side(Endpoint.ROLE_LOCAL, localKeys);
        Side r = new Side(Endpoint.ROLE_REMOTE, remoteKeys);
        run(1500, l, r, s -> s);
        Endpoint.PairingRequest a = l.endpoint.pairingRequest();
        Endpoint.PairingRequest b = r.endpoint.pairingRequest();
        assertNotNull(a);
        assertEquals(a.code(), b.code());
        assertTrue(a.code().matches("\\d{3} \\d{3}"), a.code());
        assertFalse(a.replacing());
        assertFalse(l.endpoint.send(new Message.Place(1, 0, 0)), "nada vai antes do pareamento");

        l.endpoint.confirmPairing(a.code(), true);
        run(500, l, r, s -> s);
        assertTrue(l.endpoint.pairingRequest().confirmedHere());
        assertEquals(Endpoint.State.PAIRING, l.endpoint.state(), "aguarda o outro computador");

        r.endpoint.confirmPairing(b.code(), true);
        run(500, l, r, s -> s);
        assertEquals(Endpoint.State.CONNECTED, l.endpoint.state());
        assertEquals(Endpoint.State.CONNECTED, r.endpoint.state());
        assertTrue(localKeys.trusts(remoteKeys.publicKey()));
        assertTrue(remoteKeys.trusts(localKeys.publicKey()));

        // Na próxima conexão, sem perguntar de novo.
        Side again = new Side(Endpoint.ROLE_REMOTE, remoteKeys);
        run(4000, l, again, s -> s);
        assertEquals(Endpoint.State.CONNECTED, again.endpoint.state());
        assertFalse(again.states.contains(Endpoint.State.PAIRING));
    }

    @Test
    void rejectedCodeKeepsTheChannelUnused() { // RF-142
        Side l = new Side(Endpoint.ROLE_LOCAL, Pairing.inMemory());
        Pairing remoteKeys = Pairing.inMemory();
        Side r = new Side(Endpoint.ROLE_REMOTE, remoteKeys);
        run(1500, l, r, s -> s);
        String code = r.endpoint.pairingRequest().code();
        l.endpoint.confirmPairing(code, true);
        r.endpoint.confirmPairing(code, false);
        run(2000, l, r, s -> s);
        assertEquals(Endpoint.State.REJECTED, r.endpoint.state());
        assertEquals(Endpoint.State.PAIRING, l.endpoint.state());
        assertFalse(remoteKeys.paired());
        l.endpoint.confirmPairing("000 000", true); // código de outra conexão: ignorado
        assertFalse(r.endpoint.send(new Message.Place(1, 0, 0)));
    }

    @Test
    void manInTheMiddleShowsDifferentCodes() { // RF-142
        // O intermediário tem uma ponta para cada lado e repassa tudo o que pode.
        Side l = new Side(Endpoint.ROLE_LOCAL, Pairing.inMemory());
        Side r = new Side(Endpoint.ROLE_REMOTE, Pairing.inMemory());
        Side fakeRemote = new Side(Endpoint.ROLE_REMOTE, Pairing.inMemory());
        Side fakeLocal = new Side(Endpoint.ROLE_LOCAL, Pairing.inMemory());
        for (int i = 0; i < 1500; i++) {
            now += MILLI;
            transfer(l, fakeRemote);
            transfer(fakeRemote, l);
            transfer(fakeLocal, r);
            transfer(r, fakeLocal);
        }
        assertNotEquals(
                l.endpoint.pairingRequest().code(),
                r.endpoint.pairingRequest().code(),
                "o usuário percebe a diferença e recusa");
    }

    @Test
    void anotherIdentityMustBePairedAgain() { // RF-142, RF-143, CA-61
        Side impostor = new Side(Endpoint.ROLE_REMOTE, Pairing.inMemory());
        run(1500, local, impostor, s -> s);
        Endpoint.PairingRequest r = local.endpoint.pairingRequest();
        assertNotNull(r, "a identidade não é a pareada");
        assertTrue(r.replacing());
        assertTrue(local.messages.isEmpty());
    }

    @Test
    void contentTravelsEncrypted() { // RF-141
        run(1500);
        String secret = "conteúdo da área de transferência";
        local.endpoint.bulk().send(new Message.ClipboardText(secret));
        local.endpoint.send(new Message.Place(7, 1234, 5678));
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        run(
                1000,
                local,
                remote,
                s -> {
                    wire.writeBytes(s);
                    return s;
                });
        assertEquals(
                List.of(new Message.Place(7, 1234, 5678), new Message.ClipboardText(secret)),
                remote.messages);
        String seen = wire.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(seen.contains("área de transferência"));
        assertFalse(seen.contains("conte"));
    }

    @Test
    void alteredDataIsRefusedAndCounted() { // RF-141, CA-62
        run(1500);
        int[] altered = {0};
        remote.endpoint.send(screens(2));
        run(
                1000,
                remote,
                local,
                s -> {
                    Segment g = Segment.decode(s);
                    if (g.kind() != Segment.DATA || altered[0]++ > 0) {
                        return s;
                    }
                    // Altera um byte e refaz a verificação, como faria alguém com acesso ao canal.
                    byte[] body = g.body();
                    body[body.length - 1] ^= 1;
                    return new Segment(g.kind(), g.flags(), body).encode();
                });
        assertTrue(local.messages.isEmpty(), "a mensagem alterada não é entregue");
        assertTrue(local.endpoint.forged() > 0);
        assertEquals(Endpoint.State.CONNECTED, local.endpoint.state());
    }

    @Test
    void repeatedPositionIsRefused() { // RF-141, RF-145
        run(1500);
        List<byte[]> positions = new ArrayList<>();
        remote.endpoint.latest(new Message.Position(10, 20, 3, true));
        run(
                20,
                remote,
                local,
                s -> {
                    if (Segment.decode(s).kind() == Segment.SEALED_DATAGRAM) {
                        positions.add(s.clone());
                    }
                    return s;
                });
        assertEquals(List.of(new Message.Position(10, 20, 3, true)), local.messages);
        local.endpoint.receive(positions.getFirst(), now);
        assertEquals(1, local.messages.size(), "repetida");
        assertEquals(1, local.endpoint.forged());
    }

    @Test
    void sealedPositionFitsTheSmallBlock() { // RF-119, RF-145
        run(1500);
        local.max = 16;
        remote.max = 16;
        remote.endpoint.latest(new Message.Position(-1_000_000, 1_000_000, 255, false));
        largest = 0;
        run(20);
        assertEquals(
                List.of(new Message.Position(-1_000_000, 1_000_000, 255, false)), local.messages);
        assertTrue(largest <= 16, largest + " bytes");
    }

    @Test
    void onlyTheLatestGlowIsSentInTheSmallBlockApartFromThePosition() { // RF-150, RF-119
        run(1500);
        local.max = 16;
        remote.max = 16;
        for (int i = 0; i < 5; i++) {
            local.endpoint.latest(new Message.GlowSpot(i, 1_000_000, 255));
        }
        local.endpoint.latest(new Message.GlowSpot(-1_000_000, 1_000_000, 255));
        remote.endpoint.latest(new Message.Position(7, 8, 9, true));
        largest = 0;
        run(20);
        assertEquals(List.of(new Message.GlowSpot(-1_000_000, 1_000_000, 255)), remote.messages);
        assertEquals(List.of(new Message.Position(7, 8, 9, true)), local.messages);
        assertTrue(largest <= 16, largest + " bytes");
    }

    @Test
    void reliableMessagesGoBeforeAGlowThatKeepsChanging() { // RF-118, RF-152
        run(1500);
        local.max = 16;
        remote.max = 16;
        Message.GlowStyle style =
                new Message.GlowStyle(
                        br.com.rafaelbiasi.kvm.core.Side.LEFT,
                        new br.com.rafaelbiasi.kvm.core.Glow.Look(0xFF0000, 90, 40));
        assertTrue(local.endpoint.send(style));
        for (int i = 0; i < 20; i++) {
            // O ponto muda a cada movimento, e o canal tem vez a cada 50 ms (RF-118).
            local.endpoint.latest(new Message.GlowSpot(i, 0, 255));
            now += 50 * MILLI;
            byte[] s = local.endpoint.next(now, local.max);
            if (s != null) {
                remote.endpoint.receive(s, now);
            }
            transfer(remote, local);
        }
        assertTrue(remote.messages.contains(style), remote.messages.toString());
        assertTrue(
                remote.messages.stream().anyMatch(Message.GlowSpot.class::isInstance),
                "o brilho continua chegando");
    }

    @Test
    void manyForgedBlocksRestartWithNewKeys() { // RF-145
        run(1500);
        for (int i = 0; i < Endpoint.FORGERY_LIMIT; i++) {
            byte[] body = {(byte) i, 1, 2, 3, 4, 5}; // número, confirmação e marca inventada
            local.endpoint.receive(new Segment(Segment.SEALED_ACK, 0, body).encode(), now);
        }
        assertEquals(Endpoint.State.ABSENT, local.endpoint.state());
        assertEquals(1, local.warnings.size());
        run(2000);
        assertEquals(Endpoint.State.CONNECTED, local.endpoint.state(), "pareados: volta sozinho");
        assertEquals(Endpoint.State.CONNECTED, remote.endpoint.state());
    }

    private void forgeUntilRestart(Side side) {
        for (int i = 0; i < Endpoint.FORGERY_LIMIT; i++) {
            byte[] body = {(byte) i, 1, 2, 3, 4, 5};
            side.endpoint.receive(new Segment(Segment.SEALED_ACK, 0, body).encode(), now);
        }
    }

    @Test
    void forgedBlocksAgainAndAgainDisableTheChannel() { // RF-145
        run(1500);
        for (int i = 1; i < Endpoint.FORGERY_RESTARTS; i++) {
            forgeUntilRestart(local);
            run(2000);
            assertEquals(Endpoint.State.CONNECTED, local.endpoint.state(), "recomeço " + i);
        }
        forgeUntilRestart(local);
        assertEquals(Endpoint.State.BLOCKED, local.endpoint.state());
        assertEquals(Endpoint.FORGERY_RESTARTS, local.warnings.size());
        assertTrue(local.warnings.getLast().contains("foi desativado"), local.warnings.getLast());

        long forged = local.endpoint.forged();
        run(5000);
        assertEquals(Endpoint.State.BLOCKED, local.endpoint.state(), "vale até o fim da ponta");
        assertEquals(
                Endpoint.State.ABSENT, remote.endpoint.state(), "a outra ponta deixa de ouvir");
        assertNull(local.endpoint.next(now, 63), "nada mais é enviado");
        forgeUntilRestart(local);
        assertEquals(forged, local.endpoint.forged(), "nada mais é recebido");
        assertFalse(local.endpoint.send(screens(1)));
    }

    @Test
    void repetitiveTextIsCompressed() { // RF-144
        run(1500);
        Message.ClipboardText text = new Message.ClipboardText("abc".repeat(100_000));
        Endpoint.Packed packed = Endpoint.pack(text);
        assertEquals(300_001, packed.original());
        assertTrue(packed.wireSize() < 2_000, packed.wireSize() + " bytes");
        local.endpoint.bulk().send(packed);
        assertEquals(packed.wireSize(), local.endpoint.bulk().unconfirmed());
        run(2000);
        assertEquals(List.of(text), remote.messages);
    }

    @Test
    void decompressionStopsAtTheLimit() { // RF-144
        java.util.zip.Deflater d = new java.util.zip.Deflater();
        d.setInput(new byte[Message.MAX_BULK_SIZE + 10]);
        d.finish();
        byte[] buffer = new byte[64 * 1024];
        int n = d.deflate(buffer);
        assertTrue(d.finished());
        byte[] plain = new byte[n + 1];
        plain[0] = 2; // comprimida
        System.arraycopy(buffer, 0, plain, 1, n);
        assertNull(Endpoint.unpack(plain, Message.MAX_BULK_SIZE));
    }

    // ---------------------------------------------------------------- dados aleatórios (RF-121)

    /** Um bloco estranho: aleatório, alterado ou montado com verificação correta. */
    private static byte[] garbage(Random random, List<byte[]> seen) {
        byte[] base = seen.get(random.nextInt(seen.size())).clone();
        switch (random.nextInt(4)) {
            case 0 -> {
                byte[] b = new byte[random.nextInt(64)];
                random.nextBytes(b);
                return b;
            }
            case 1 -> {
                base[random.nextInt(base.length)] ^= (byte) (1 + random.nextInt(255));
                return base;
            }
            case 2 -> {
                // Conteúdo alterado, com a verificação refeita: chega às regras do canal.
                Segment s = Segment.decode(base);
                byte[] body = s.body();
                if (body.length > 0) {
                    body[random.nextInt(body.length)] ^= (byte) (1 + random.nextInt(255));
                }
                if (random.nextInt(4) == 0) {
                    body = Arrays.copyOf(body, random.nextInt(body.length + 2));
                }
                return new Segment(s.kind(), s.flags(), body).encode();
            }
            default -> {
                byte[] body = new byte[random.nextInt(60)];
                random.nextBytes(body);
                return new Segment(random.nextInt(16), random.nextInt(16), body).encode();
            }
        }
    }

    @Test
    void garbageNeverThrowsAndTheChannelRecovers() { // RF-121
        Random fuzz = new Random(43);
        List<byte[]> seen = new ArrayList<>();
        Side[][] directions = {{local, remote}, {remote, local}};
        for (int ms = 0; ms < 30_000; ms++) {
            now += MILLI;
            if (ms % 300 == 0) {
                local.endpoint.send(new Message.Place(ms % 256, ms, -ms));
                remote.endpoint.latest(new Message.Position(ms, ms, 0, true));
                remote.endpoint.bulk().send(new Message.ClipboardText("abc".repeat(ms % 50)));
            }
            for (Side[] d : directions) {
                for (byte[] s; (s = d[0].endpoint.next(now, d[0].max)) != null; ) {
                    if (seen.size() < 2000) {
                        seen.add(s.clone());
                    }
                    d[1].endpoint.receive(s, now);
                }
                if (ms % 20 == 0 && !seen.isEmpty()) {
                    d[1].endpoint.receive(garbage(fuzz, seen), now);
                }
            }
        }
        assertTrue(local.endpoint.invalid() > 0 && remote.endpoint.invalid() > 0);
        assertNotEquals(Endpoint.State.BLOCKED, local.endpoint.state());
        assertNotEquals(Endpoint.State.BLOCKED, remote.endpoint.state());

        run(5000);
        assertEquals(Endpoint.State.CONNECTED, local.endpoint.state());
        assertEquals(Endpoint.State.CONNECTED, remote.endpoint.state());
        remote.messages.clear();
        Message m = new Message.Place(1, 2, 3);
        assertTrue(local.endpoint.send(m));
        run(1000);
        assertEquals(List.of(m), remote.messages);
    }

    @Test
    void randomContentNeverThrows() { // RF-121, RF-144
        Random random = new Random(44);
        byte[] text = Message.encode(new Message.ClipboardText("texto ".repeat(40)));
        for (int i = 0; i < 20_000; i++) {
            byte[] plain = new byte[1 + random.nextInt(i % 2 == 0 ? 40 : 400)];
            random.nextBytes(plain);
            plain[0] = (byte) random.nextInt(4);
            if (i % 3 == 0) {
                // Compressão válida de dados aleatórios ou repetidos, depois alterada.
                java.util.zip.Deflater d = new java.util.zip.Deflater();
                d.setInput(random.nextBoolean() ? plain : text);
                d.finish();
                byte[] buffer = new byte[2048];
                int n = d.deflate(buffer);
                d.end();
                plain = new byte[n + 1];
                plain[0] = 2;
                System.arraycopy(buffer, 0, plain, 1, n);
                if (random.nextBoolean()) {
                    plain[1 + random.nextInt(n)] ^= (byte) (1 + random.nextInt(255));
                }
            }
            Endpoint.unpack(plain, random.nextBoolean() ? Message.MAX_SIZE : 64);
        }
    }
}
