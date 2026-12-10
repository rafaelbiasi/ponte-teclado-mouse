package br.com.rafaelbiasi.kvm.channel;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.function.Consumer;
import javax.crypto.KeyAgreement;

/**
 * Identidade deste computador no canal e a do computador pareado (RF-142 e RF-143). A identidade é
 * um par de chaves X25519, guardado no cofre, protegido pelo sistema. A chave pública do outro
 * computador só é guardada quando o usuário confirma o código.
 */
public final class Pairing {
    /** Onde a identidade fica gravada. */
    public interface Vault {
        /** Conteúdo gravado; nulo se ainda não houver. */
        byte[] read() throws IOException;

        void write(byte[] data) throws IOException;
    }

    /** Tamanho de uma chave pública X25519. */
    static final int KEY = 32;

    private static final byte[] X509 = HexFormat.of().parseHex("302a300506032b656e032100");
    private static final int FORMAT = 1;

    private final Vault vault;
    private final PrivateKey privateKey;
    private final byte[] publicKey;
    private byte[] trusted;

    private Pairing(Vault vault, PrivateKey privateKey, byte[] publicKey, byte[] trusted) {
        this.vault = vault;
        this.privateKey = privateKey;
        this.publicKey = publicKey;
        this.trusted = trusted;
    }

    /**
     * Lê a identidade gravada ou cria uma nova. Se a gravada não puder ser usada, ou a nova não
     * puder ser gravada, {@code problem} recebe o motivo; o pareamento será pedido de novo.
     */
    public static Pairing load(Vault vault, Consumer<String> problem) {
        try {
            byte[] data = vault.read();
            if (data != null) {
                return decode(vault, data);
            }
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            problem.accept(
                    "A identidade do canal não pôde ser lida ("
                            + e.getMessage()
                            + "). Uma nova foi criada, e o pareamento será pedido de novo.");
        }
        KeyPair pair = generate();
        Pairing p = new Pairing(vault, pair.getPrivate(), raw(pair.getPublic()), null);
        try {
            p.save();
        } catch (IOException e) {
            problem.accept(
                    "A identidade do canal não pôde ser gravada ("
                            + e.getMessage()
                            + "). O pareamento será pedido a cada execução.");
        }
        return p;
    }

    /** Identidade só na memória, sem cofre. */
    public static Pairing inMemory() {
        return load(
                new Vault() {
                    private byte[] data;

                    @Override
                    public byte[] read() {
                        return data;
                    }

                    @Override
                    public void write(byte[] d) {
                        data = d.clone();
                    }
                },
                m -> {});
    }

    /** Chave pública deste computador. */
    public byte[] publicKey() {
        return publicKey.clone();
    }

    /** Há um computador pareado. */
    public synchronized boolean paired() {
        return trusted != null;
    }

    /** {@code key} é a do computador pareado. */
    public synchronized boolean trusts(byte[] key) {
        return trusted != null && MessageDigest.isEqual(trusted, key);
    }

    /**
     * Passa a confiar em {@code key}, no lugar do computador pareado antes. Se não for possível
     * gravar, a confiança vale até o fim desta execução, e a exceção informa o motivo.
     */
    public synchronized void trust(byte[] key) throws IOException {
        if (key.length != KEY) {
            throw new IllegalArgumentException("chave inválida");
        }
        trusted = key.clone();
        save();
    }

    /** Acordo de chaves entre a identidade deste computador e a chave {@code peer}. */
    byte[] agree(byte[] peer) throws GeneralSecurityException {
        return agree(privateKey, peer);
    }

    // ---------------------------------------------------------------- X25519

    static KeyPair generate() {
        try {
            return KeyPairGenerator.getInstance("X25519").generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("X25519 indisponível", e);
        }
    }

    /**
     * Lança {@link GeneralSecurityException} se {@code peer} for inválida, inclusive um ponto que
     * levaria a um segredo nulo.
     */
    static byte[] agree(PrivateKey own, byte[] peer) throws GeneralSecurityException {
        if (peer.length != KEY) {
            throw new GeneralSecurityException("chave inválida");
        }
        KeyAgreement a = KeyAgreement.getInstance("X25519");
        a.init(own);
        a.doPhase(publicKey(peer), true);
        byte[] secret = a.generateSecret();
        if (MessageDigest.isEqual(secret, new byte[secret.length])) {
            throw new GeneralSecurityException("segredo nulo");
        }
        return secret;
    }

    /** Os 32 bytes da chave, sem o cabeçalho X.509. */
    static byte[] raw(PublicKey key) {
        byte[] encoded = key.getEncoded();
        return Arrays.copyOfRange(encoded, encoded.length - KEY, encoded.length);
    }

    private static PublicKey publicKey(byte[] raw) throws GeneralSecurityException {
        byte[] encoded = Arrays.copyOf(X509, X509.length + KEY);
        System.arraycopy(raw, 0, encoded, X509.length, KEY);
        return KeyFactory.getInstance("X25519").generatePublic(new X509EncodedKeySpec(encoded));
    }

    // ---------------------------------------------------------------- gravação

    private void save() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        byte[] secret = privateKey.getEncoded();
        out.writeByte(FORMAT);
        out.writeShort(secret.length);
        out.write(secret);
        out.write(publicKey);
        out.writeBoolean(trusted != null);
        if (trusted != null) {
            out.write(trusted);
        }
        vault.write(bytes.toByteArray());
    }

    private static Pairing decode(Vault vault, byte[] data)
            throws IOException, GeneralSecurityException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        if (in.readUnsignedByte() != FORMAT) {
            throw new IOException("formato desconhecido");
        }
        byte[] secret = in.readNBytes(in.readUnsignedShort());
        PrivateKey key =
                KeyFactory.getInstance("X25519").generatePrivate(new PKCS8EncodedKeySpec(secret));
        byte[] pub = in.readNBytes(KEY);
        byte[] trusted = in.readBoolean() ? in.readNBytes(KEY) : null;
        if (pub.length != KEY || trusted != null && trusted.length != KEY || in.available() > 0) {
            throw new IOException("conteúdo incompleto");
        }
        // A chave pública gravada precisa corresponder à privada.
        if (!MessageDigest.isEqual(raw(derivePublic(key)), pub)) {
            throw new IOException("chaves não correspondem");
        }
        return new Pairing(vault, key, pub, trusted);
    }

    /**
     * Pública correspondente à privada. O Java não a calcula diretamente; o acordo com o ponto de
     * base (9) devolve exatamente ela.
     */
    private static PublicKey derivePublic(PrivateKey key) throws GeneralSecurityException {
        byte[] base = new byte[KEY];
        base[0] = 9;
        KeyAgreement a = KeyAgreement.getInstance("X25519");
        a.init(key);
        a.doPhase(publicKey(base), true);
        return publicKey(a.generateSecret());
    }
}
