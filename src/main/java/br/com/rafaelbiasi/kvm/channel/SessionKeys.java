package br.com.rafaelbiasi.kvm.channel;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.ChaCha20ParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;

/**
 * Chaves de uma conexão do canal, novas a cada apresentação (RF-141). Uma chave por sentido. As
 * mensagens usam ChaCha20-Poly1305, com marca de 16 bytes; as posições e as confirmações, ChaCha20
 * e HMAC-SHA256 cortado em 4 bytes, para caber nos blocos de 16 bytes durante o controle (RF-145).
 *
 * <p>Cada envio usa um número próprio, que nunca se repete com a mesma chave. Ele entra no nonce,
 * junto com a sequência a que pertence, e só é aceito se for maior que o último recebido dela:
 * dados repetidos ou reordenados são recusados.
 */
final class SessionKeys {
    static final int TAG = 16;
    static final int SHORT_TAG = 4;

    /** Sequências, cada uma com sua numeração. */
    static final int MAIN = 1;

    static final int BULK = 2;
    static final int SHORT = 3;

    /** Arquivos, abaixo da área de transferência (RF-158). */
    static final int FILE = 4;

    private static final byte[] LABEL =
            "PonteTecladoMouse canal 2".getBytes(StandardCharsets.US_ASCII);

    /** Código de 6 dígitos que o usuário compara nos dois computadores (RF-142). */
    final String code;

    private final SecretKeySpec sendKey;
    private final SecretKeySpec receiveKey;
    private final SecretKeySpec sendMac;
    private final SecretKeySpec receiveMac;
    private final long[] sent = new long[5];
    private final long[] received = {-1, -1, -1, -1, -1};

    private SessionKeys(byte[] okm, int role) {
        boolean local = role == Endpoint.ROLE_LOCAL;
        SecretKeySpec localToRemote = key(okm, 0, "ChaCha20");
        SecretKeySpec remoteToLocal = key(okm, 32, "ChaCha20");
        SecretKeySpec macLocalToRemote = key(okm, 64, "HmacSHA256");
        SecretKeySpec macRemoteToLocal = key(okm, 96, "HmacSHA256");
        sendKey = local ? localToRemote : remoteToLocal;
        receiveKey = local ? remoteToLocal : localToRemote;
        sendMac = local ? macLocalToRemote : macRemoteToLocal;
        receiveMac = local ? macRemoteToLocal : macLocalToRemote;
        int n = ByteBuffer.wrap(okm, 128, 4).getInt() & 0x7FFF_FFFF;
        int digits = n % 1_000_000;
        code = String.format("%03d %03d", digits / 1000, digits % 1000);
    }

    /**
     * {@code transcript}: tudo o que as duas pontas apresentaram, na ordem dos papéis. {@code dh}:
     * os acordos entre as chaves temporárias e entre cada temporária e a identidade do outro lado,
     * também na ordem dos papéis.
     */
    static SessionKeys derive(int role, byte[] transcript, byte[]... dh) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(LABEL);
            byte[] salt = sha.digest(transcript);
            Mac extract = Mac.getInstance("HmacSHA256");
            extract.init(new SecretKeySpec(salt, "HmacSHA256"));
            for (byte[] d : dh) {
                extract.update(d);
            }
            byte[] prk = extract.doFinal();
            return new SessionKeys(expand(prk, 132), role);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("criptografia indisponível", e);
        }
    }

    /** HKDF-Expand (RFC 5869), com o rótulo do protocolo. */
    private static byte[] expand(byte[] prk, int length) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        byte[] out = new byte[length];
        byte[] block = new byte[0];
        for (int done = 0, i = 1; done < length; i++) {
            mac.update(block);
            mac.update(LABEL);
            mac.update((byte) i);
            block = mac.doFinal();
            int n = Math.min(block.length, length - done);
            System.arraycopy(block, 0, out, done, n);
            done += n;
        }
        return out;
    }

    private static SecretKeySpec key(byte[] okm, int at, String algorithm) {
        return new SecretKeySpec(Arrays.copyOfRange(okm, at, at + 32), algorithm);
    }

    private static byte[] nonce(int sequence, long number) {
        return ByteBuffer.allocate(12).put((byte) sequence).position(4).putLong(number).array();
    }

    // ---------------------------------------------------------------- numeração

    /** Próximo número de envio da sequência. */
    long next(int sequence) {
        return sent[sequence]++;
    }

    /**
     * Número completo a partir dos {@code bits} mais baixos recebidos, o primeiro maior que o
     * último aceito. Os dados chegam na ordem, com perdas: o salto nunca chega ao limite.
     */
    long widen(int sequence, long low, int bits) {
        long mask = (1L << bits) - 1;
        long last = received[sequence];
        long delta = low - (last & mask) & mask;
        return delta == 0 ? -1 : last + delta;
    }

    /** O número foi aceito: os menores ou iguais passam a ser recusados. */
    void accept(int sequence, long number) {
        received[sequence] = number;
    }

    // ---------------------------------------------------------------- mensagens

    /** Conteúdo cifrado, seguido da marca de 16 bytes. */
    byte[] seal(int sequence, long number, byte[] plain) {
        try {
            Cipher c = Cipher.getInstance("ChaCha20-Poly1305");
            c.init(Cipher.ENCRYPT_MODE, sendKey, new IvParameterSpec(nonce(sequence, number)));
            return c.doFinal(plain);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("criptografia indisponível", e);
        }
    }

    /** {@code null} se a marca não conferir: dado alterado, forjado ou de outra conexão. */
    byte @Nullable [] open(int sequence, long number, byte[] sealed, int offset, int length) {
        if (length < TAG) {
            return null;
        }
        try {
            Cipher c = Cipher.getInstance("ChaCha20-Poly1305");
            c.init(Cipher.DECRYPT_MODE, receiveKey, new IvParameterSpec(nonce(sequence, number)));
            return c.doFinal(sealed, offset, length);
        } catch (AEADBadTagException e) {
            return null;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("criptografia indisponível", e);
        }
    }

    // ---------------------------------------------------------------- marca curta

    /**
     * Conteúdo cifrado, seguido da marca de 4 bytes, que também cobre {@code header}, a parte do
     * bloco que segue aberta.
     */
    byte[] sealShort(long number, byte[] header, byte[] plain) {
        byte[] nonce = nonce(SHORT, number);
        byte[] out = Arrays.copyOf(stream(sendKey, nonce, plain), plain.length + SHORT_TAG);
        byte[] tag = mac(sendMac, nonce, header, out, plain.length);
        System.arraycopy(tag, 0, out, plain.length, SHORT_TAG);
        return out;
    }

    /** {@code null} se a marca não conferir. */
    byte @Nullable [] openShort(long number, byte[] header, byte[] sealed) {
        if (sealed.length < SHORT_TAG) {
            return null;
        }
        int length = sealed.length - SHORT_TAG;
        byte[] nonce = nonce(SHORT, number);
        byte[] expected = Arrays.copyOf(mac(receiveMac, nonce, header, sealed, length), SHORT_TAG);
        if (!MessageDigest.isEqual(expected, Arrays.copyOfRange(sealed, length, sealed.length))) {
            return null;
        }
        return stream(receiveKey, nonce, Arrays.copyOf(sealed, length));
    }

    private static byte[] stream(SecretKeySpec key, byte[] nonce, byte[] data) {
        try {
            Cipher c = Cipher.getInstance("ChaCha20");
            c.init(Cipher.ENCRYPT_MODE, key, new ChaCha20ParameterSpec(nonce, 1));
            return c.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("criptografia indisponível", e);
        }
    }

    private static byte[] mac(
            SecretKeySpec key, byte[] nonce, byte[] header, byte[] data, int length) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(key);
            m.update(nonce);
            m.update(header);
            m.update(data, 0, length);
            return m.doFinal();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("criptografia indisponível", e);
        }
    }
}
