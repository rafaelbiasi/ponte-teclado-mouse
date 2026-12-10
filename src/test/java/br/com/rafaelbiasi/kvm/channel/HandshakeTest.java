package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Troca de chaves do Anexo B.3, sem o restante do canal. */
class HandshakeTest {
    private static final int LOCAL_SESSION = 0x11111111;
    private static final int REMOTE_SESSION = 0x22222222;

    private final Handshake local =
            new Handshake(
                    Endpoint.ROLE_LOCAL,
                    TestKeys.of(Endpoint.ROLE_LOCAL),
                    LOCAL_SESSION,
                    REMOTE_SESSION);
    private final Handshake remote =
            new Handshake(
                    Endpoint.ROLE_REMOTE,
                    TestKeys.of(Endpoint.ROLE_REMOTE),
                    REMOTE_SESSION,
                    LOCAL_SESSION);

    /** Entrega {@code m} e devolve a única resposta. */
    private static byte[] deliver(Handshake to, byte[] m) {
        List<byte[]> replies = new ArrayList<>();
        assertTrue(to.receive(m, replies));
        assertEquals(1, replies.size());
        return replies.getFirst();
    }

    private static boolean refused(Handshake to, byte[] m) {
        List<byte[]> replies = new ArrayList<>();
        boolean accepted = to.receive(m, replies);
        assertEquals(accepted, !replies.isEmpty(), "só o que é aceito tem resposta");
        return !accepted;
    }

    /** As três mensagens, na ordem do Anexo B.3. Devolve a última, a do computador remoto. */
    private byte[] exchange(Handshake local, Handshake remote) {
        byte[] commit = remote.start();
        byte[] localKeys = deliver(local, commit);
        byte[] remoteKeys = deliver(remote, localKeys);
        List<byte[]> none = new ArrayList<>();
        assertTrue(local.receive(remoteKeys, none));
        assertTrue(none.isEmpty());
        return remoteKeys;
    }

    private static void assertSameSession(SessionKeys a, SessionKeys b) {
        assertEquals(a.code, b.code);
        byte[] sealed = a.seal(SessionKeys.MAIN, 1, new byte[] {1, 2, 3});
        assertArrayEquals(
                new byte[] {1, 2, 3}, b.open(SessionKeys.MAIN, 1, sealed, 0, sealed.length));
    }

    @Test
    void messagesFollowTheOrderAndSizesOfTheAnnex() { // Anexo B.3
        assertNull(local.start(), "o computador local espera o compromisso");
        byte[] commit = remote.start();
        assertEquals(1 + 32, commit.length);
        assertEquals('C', commit[0]);

        byte[] localKeys = deliver(local, commit);
        assertEquals(1 + 2 * Pairing.KEY, localKeys.length);
        assertEquals('K', localKeys[0]);
        assertArrayEquals(
                TestKeys.of(Endpoint.ROLE_LOCAL).publicKey(),
                Arrays.copyOfRange(localKeys, 1, 1 + Pairing.KEY));
        assertNull(local.keys());

        byte[] remoteKeys = deliver(remote, localKeys);
        assertEquals('K', remoteKeys[0]);
        assertNotNull(remote.keys(), "o computador remoto já tem as chaves");

        List<byte[]> none = new ArrayList<>();
        assertTrue(local.receive(remoteKeys, none));
        assertTrue(none.isEmpty());
        assertSameSession(local.keys(), remote.keys());
        assertSameSession(remote.keys(), local.keys());
    }

    @Test
    void pairedComputersTrustEachOther() { // RF-142
        exchange(local, remote);
        assertTrue(local.trusted());
        assertTrue(remote.trusted());
        assertFalse(local.replacing());
        assertArrayEquals(TestKeys.of(Endpoint.ROLE_REMOTE).publicKey(), local.peerIdentity());
    }

    @Test
    void unknownIdentityIsNotTrustedUntilTheUserConfirms() throws IOException { // RF-142, RF-143
        Pairing stranger = Pairing.inMemory();
        Handshake other =
                new Handshake(Endpoint.ROLE_REMOTE, stranger, REMOTE_SESSION, LOCAL_SESSION);
        exchange(local, other);
        assertEquals(local.keys().code, other.keys().code, "o mesmo código nos dois");
        assertFalse(local.trusted());
        assertTrue(local.replacing(), "o computador local já tinha um pareado");
        assertFalse(other.trusted());
        assertFalse(other.replacing(), "o estranho não tinha ninguém pareado");
        local.trust();
        assertTrue(local.trusted());
    }

    @Test
    void keysChangedAfterTheCommitmentAreRefused() { // RF-142: ninguém no meio escolhe o código
        byte[] commit = remote.start();
        byte[] localKeys = deliver(local, commit);
        // Outra ponta, com outras chaves, responde no lugar da que se comprometeu.
        Handshake impostor =
                new Handshake(
                        Endpoint.ROLE_REMOTE,
                        TestKeys.of(Endpoint.ROLE_REMOTE),
                        REMOTE_SESSION,
                        LOCAL_SESSION);
        byte[] forged = deliver(impostor, localKeys);
        assertTrue(refused(local, forged));
        assertNull(local.keys());
        // A resposta verdadeira continua aceita.
        assertTrue(local.receive(deliver(remote, localKeys), new ArrayList<>()));
        assertSameSession(local.keys(), remote.keys());
    }

    @Test
    void messagesOutOfOrderAreRefused() { // Anexo B.3
        byte[] commit = remote.start();
        byte[] remoteKeys = Arrays.copyOf(commit, 1 + 2 * Pairing.KEY);
        remoteKeys[0] = 'K';
        assertTrue(refused(local, remoteKeys), "chaves antes do compromisso");
        assertTrue(refused(remote, commit), "o computador remoto não recebe compromisso");

        byte[] localKeys = deliver(local, commit);
        assertTrue(refused(local, commit), "um segundo compromisso");
        byte[] last = deliver(remote, localKeys);
        assertTrue(refused(remote, localKeys), "chaves depois do fim da troca");
        assertTrue(local.receive(last, new ArrayList<>()));
        assertTrue(refused(local, last), "chaves depois do fim da troca");
    }

    @Test
    void sessionsTakePartInTheKeys() { // Anexo B.3, passo 4: uma troca gravada não serve depois
        exchange(local, remote);
        Handshake laterLocal =
                new Handshake(
                        Endpoint.ROLE_LOCAL,
                        TestKeys.of(Endpoint.ROLE_LOCAL),
                        LOCAL_SESSION + 1,
                        REMOTE_SESSION);
        Handshake laterRemote =
                new Handshake(
                        Endpoint.ROLE_REMOTE,
                        TestKeys.of(Endpoint.ROLE_REMOTE),
                        REMOTE_SESSION,
                        LOCAL_SESSION + 1);
        exchange(laterLocal, laterRemote);
        assertSameSession(laterLocal.keys(), laterRemote.keys());
        byte[] sealed = local.keys().seal(SessionKeys.MAIN, 1, new byte[] {1});
        assertNull(laterRemote.keys().open(SessionKeys.MAIN, 1, sealed, 0, sealed.length));
    }

    /** Pontos de ordem pequena, que levariam a um segredo nulo, em 32 bytes. */
    private static final String[] WEAK_KEYS = {
        "0000000000000000000000000000000000000000000000000000000000000000",
        "0100000000000000000000000000000000000000000000000000000000000000",
        "e0eb7a7c3b41b8ae1656e3faf19fc46ada098deb9c32b1fd866205165f49b800",
        "5f9c95bca3508c24b1d0b1559c83ef5b04445cc4581c8e86d8224eddd09f1157",
        "ecffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f",
        "edffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f",
        "eeffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f",
    };

    @Test
    void weakKeysAreRefusedWithoutExceptions() { // RF-121, RF-141
        for (String hex : WEAK_KEYS) {
            byte[] weak = HexFormat.of().parseHex(hex);
            byte[] m = new byte[1 + 2 * Pairing.KEY];
            m[0] = 'K';
            // Como chave temporária, com a identidade verdadeira, e como identidade.
            System.arraycopy(TestKeys.of(Endpoint.ROLE_LOCAL).publicKey(), 0, m, 1, Pairing.KEY);
            System.arraycopy(weak, 0, m, 1 + Pairing.KEY, Pairing.KEY);
            Handshake a = fresh(Endpoint.ROLE_REMOTE);
            assertTrue(refused(a, m), "temporária " + hex);
            assertNull(a.keys());

            Handshake b = fresh(Endpoint.ROLE_REMOTE);
            byte[] valid = deliver(fresh(Endpoint.ROLE_LOCAL), b.start());
            System.arraycopy(weak, 0, valid, 1, Pairing.KEY);
            assertTrue(refused(b, valid), "identidade " + hex);
        }
    }

    @Test
    void randomBytesNeverThrow() { // RF-121
        Random random = new Random(41);
        for (int i = 0; i < 2000; i++) {
            int size =
                    switch (random.nextInt(4)) {
                        case 0 -> 1 + 32;
                        case 1 -> 1 + 2 * Pairing.KEY;
                        default -> random.nextInt(80);
                    };
            byte[] m = new byte[size];
            random.nextBytes(m);
            if (size > 0 && random.nextBoolean()) {
                m[0] = (byte) (random.nextBoolean() ? 'C' : 'K');
            }
            for (int role : new int[] {Endpoint.ROLE_LOCAL, Endpoint.ROLE_REMOTE}) {
                Handshake h = fresh(role);
                List<byte[]> replies = new ArrayList<>();
                boolean accepted = h.receive(m, replies);
                // Só o que não é conferível pode ser aceito: o compromisso, pelo computador local,
                // e as chaves, pelo remoto. A identidade é conferida depois, pelo pareamento.
                boolean expected =
                        role == Endpoint.ROLE_LOCAL
                                ? size == 1 + 32 && m[0] == 'C'
                                : size == 1 + 2 * Pairing.KEY && m[0] == 'K';
                if (!expected) {
                    assertFalse(accepted, HexFormat.of().formatHex(m));
                }
                assertEquals(accepted, !replies.isEmpty());
                if (accepted && role == Endpoint.ROLE_REMOTE) {
                    assertFalse(h.trusted(), "identidade desconhecida");
                }
            }
        }
    }

    private static Handshake fresh(int role) {
        return new Handshake(
                role,
                TestKeys.of(role),
                role == Endpoint.ROLE_LOCAL ? LOCAL_SESSION : REMOTE_SESSION,
                role == Endpoint.ROLE_LOCAL ? REMOTE_SESSION : LOCAL_SESSION);
    }
}
