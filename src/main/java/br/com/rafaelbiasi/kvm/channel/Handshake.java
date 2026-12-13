package br.com.rafaelbiasi.kvm.channel;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Troca de chaves de uma sessão do canal (RF-141 e RF-142; Anexo B.3). Uma por sessão: as duas
 * pontas já se reconheceram, e cada uma sabe o número da sessão da outra. Não usa threads nem
 * travas; o {@link Endpoint} a usa sob a trava dele e entrega as mensagens pela sequência dos
 * dados, ainda sem cifra.
 *
 * <ol>
 *   <li>O computador remoto envia o compromisso: o SHA-256 da sua identidade e da sua chave
 *       temporária ({@link #start}).
 *   <li>O computador local, ao recebê-lo, envia sua identidade e sua chave temporária.
 *   <li>O computador remoto responde com as suas, e o local confere o compromisso.
 * </ol>
 *
 * Com o compromisso, o computador remoto escolhe suas chaves antes de ver as do local, e ninguém no
 * meio consegue escolher chaves que repitam o código (RF-142). Fora dessa ordem, nada é aceito.
 */
final class Handshake {
    static final int COMMIT = 'C';
    static final int KEYS = 'K';

    private static final int COMMIT_SIZE = 1 + 32;
    private static final int KEYS_SIZE = 1 + 2 * Pairing.KEY;

    private final int role;
    private final Pairing pairing;
    private final int session;
    private final int peerSession;

    /** Chave temporária desta ponta; esquecida ao fim da troca. */
    private @Nullable KeyPair ephemeral;

    private final byte[] ephemeralKey;
    private byte @Nullable [] commitment;
    private byte @Nullable [] peerIdentity;
    private @Nullable SessionKeys keys;
    private boolean trusted;
    private boolean replacing;

    /** {@code session}: o número desta ponta; {@code peerSession}: o da outra. */
    Handshake(int role, Pairing pairing, int session, int peerSession) {
        this.role = role;
        this.pairing = pairing;
        this.session = session;
        this.peerSession = peerSession;
        KeyPair pair = Pairing.generate();
        ephemeral = pair;
        ephemeralKey = Pairing.raw(pair.getPublic());
    }

    /** Primeira mensagem desta ponta: o compromisso, no computador remoto; nada, no local. */
    byte @Nullable [] start() {
        if (role != Endpoint.ROLE_REMOTE) {
            return null;
        }
        byte[] out = new byte[COMMIT_SIZE];
        out[0] = COMMIT;
        System.arraycopy(sha256(pairing.publicKey(), ephemeralKey), 0, out, 1, 32);
        return out;
    }

    /**
     * Mensagem recebida da outra ponta. Falso se ela não couber neste ponto da troca ou trouxer uma
     * chave inválida; nesse caso, nada muda. As respostas vão para {@code replies}, e as chaves
     * ficam prontas em {@link #keys} ao fim da troca.
     */
    boolean receive(byte[] m, List<byte[]> replies) {
        if (keys != null) {
            return false;
        }
        boolean keysMessage = m.length == KEYS_SIZE && m[0] == KEYS;
        if (role == Endpoint.ROLE_LOCAL) {
            if (m.length == COMMIT_SIZE && m[0] == COMMIT && commitment == null) {
                commitment = Arrays.copyOfRange(m, 1, m.length);
                replies.add(keysMessage());
                return true;
            }
            if (!keysMessage || commitment == null) {
                return false;
            }
            byte[] identity = Arrays.copyOfRange(m, 1, 1 + Pairing.KEY);
            byte[] temporary = Arrays.copyOfRange(m, 1 + Pairing.KEY, m.length);
            return MessageDigest.isEqual(commitment, sha256(identity, temporary))
                    && derive(identity, temporary);
        }
        if (!keysMessage
                || !derive(
                        Arrays.copyOfRange(m, 1, 1 + Pairing.KEY),
                        Arrays.copyOfRange(m, 1 + Pairing.KEY, m.length))) {
            return false;
        }
        replies.add(keysMessage());
        return true;
    }

    /** Chaves da sessão; nulas até o fim da troca. */
    @Nullable SessionKeys keys() {
        return keys;
    }

    /** Identidade apresentada pela outra ponta, depois da troca. */
    byte[] peerIdentity() {
        return Objects.requireNonNull(peerIdentity, "troca não concluída").clone();
    }

    /** Esta ponta confia na identidade da outra: pareada antes ou confirmada pelo usuário. */
    boolean trusted() {
        return trusted;
    }

    /** A outra ponta não é a pareada, e havia uma (RF-143). */
    boolean replacing() {
        return replacing;
    }

    /** O usuário confirmou o código (RF-142). */
    void trust() {
        trusted = true;
    }

    private byte[] keysMessage() {
        byte[] out = new byte[KEYS_SIZE];
        out[0] = KEYS;
        System.arraycopy(pairing.publicKey(), 0, out, 1, Pairing.KEY);
        System.arraycopy(ephemeralKey, 0, out, 1 + Pairing.KEY, Pairing.KEY);
        return out;
    }

    /**
     * Chaves da sessão a partir dos acordos entre as temporárias e entre cada temporária e a
     * identidade do outro lado: só quem tem a identidade apresentada chega às mesmas chaves.
     */
    private boolean derive(byte[] identity, byte[] temporary) {
        boolean local = role == Endpoint.ROLE_LOCAL;
        byte[] own = pairing.publicKey();
        byte[][] dh;
        KeyPair mine = Objects.requireNonNull(ephemeral, "troca já concluída");
        try {
            byte[] shared = Pairing.agree(mine.getPrivate(), temporary);
            byte[] withPeerIdentity = Pairing.agree(mine.getPrivate(), identity);
            byte[] withOwnIdentity = pairing.agree(temporary);
            dh =
                    local
                            ? new byte[][] {shared, withOwnIdentity, withPeerIdentity}
                            : new byte[][] {shared, withPeerIdentity, withOwnIdentity};
        } catch (GeneralSecurityException e) {
            return false;
        }
        ByteBuffer transcript = ByteBuffer.allocate(8 + 4 * Pairing.KEY);
        transcript.putInt(local ? session : peerSession).putInt(local ? peerSession : session);
        transcript.put(local ? own : identity).put(local ? ephemeralKey : temporary);
        transcript.put(local ? identity : own).put(local ? temporary : ephemeralKey);
        keys = SessionKeys.derive(role, transcript.array(), dh);
        ephemeral = null;
        peerIdentity = identity;
        trusted = pairing.trusts(identity);
        replacing = !trusted && pairing.paired();
        return true;
    }

    private static byte[] sha256(byte[]... parts) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            for (byte[] p : parts) {
                d.update(p);
            }
            return d.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
