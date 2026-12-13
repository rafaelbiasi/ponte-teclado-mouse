package br.com.rafaelbiasi.kvm.channel;

import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/**
 * Bloco trocado pelo canal, entregue inteiro pelo adaptador em um relatório HID (Anexo A.9).
 *
 * <pre>
 * 0       marca 4B
 * 1       tipo (4 bits altos) e indicadores (4 bits baixos)
 * 2..n-3  conteúdo
 * n-2,n-1 verificação CRC-16, byte mais significativo primeiro
 * </pre>
 */
public record Segment(int kind, int flags, byte[] body) {
    public static final int MAGIC = 0x4B;

    /** Marca, tipo e verificação. */
    public static final int OVERHEAD = 4;

    public static final int HELLO = 1;

    /** Mensagem avulsa sem cifra, da versão 1; não é mais aceita. */
    public static final int DATAGRAM = 2;

    public static final int DATA = 3;

    /** Confirmação aberta, aceita só durante a troca de chaves. */
    public static final int ACK = 4;

    /** Dados e confirmação da sequência de menor prioridade, como a área de transferência. */
    public static final int BULK = 5;

    public static final int BULK_ACK = 6;

    /** Posição, com número, cifra e marca de 4 bytes (RF-145). */
    public static final int SEALED_DATAGRAM = 7;

    /** Confirmações com número e marca de 4 bytes, depois da troca de chaves (RF-145). */
    public static final int SEALED_ACK = 8;

    public static final int SEALED_BULK_ACK = 9;

    /**
     * Dados da sequência dos arquivos, abaixo da área de transferência (RF-158), e a confirmação
     * deles, sempre com marca: a sequência só é usada com a conexão estabelecida.
     */
    public static final int FILE = 10;

    public static final int SEALED_FILE_ACK = 11;

    /** Último fragmento de uma mensagem confiável. */
    public static final int LAST = 1;

    /** A mensagem em andamento foi cancelada: a outra ponta descarta o que já recebeu dela. */
    public static final int ABORT = 2;

    public byte[] encode() {
        byte[] out = new byte[body.length + OVERHEAD];
        out[0] = MAGIC;
        out[1] = (byte) (kind << 4 | flags & 0x0F);
        System.arraycopy(body, 0, out, 2, body.length);
        int crc = crc16(out, out.length - 2);
        out[out.length - 2] = (byte) (crc >> 8);
        out[out.length - 1] = (byte) crc;
        return out;
    }

    /** {@code null} se os bytes não forem um bloco íntegro deste protocolo (RF-121). */
    public static @Nullable Segment decode(byte[] data) {
        if (data == null || data.length < OVERHEAD || (data[0] & 0xFF) != MAGIC) {
            return null;
        }
        int crc = (data[data.length - 2] & 0xFF) << 8 | data[data.length - 1] & 0xFF;
        if (crc != crc16(data, data.length - 2)) {
            return null;
        }
        return new Segment(
                (data[1] & 0xFF) >> 4,
                data[1] & 0x0F,
                Arrays.copyOfRange(data, 2, data.length - 2));
    }

    /** CRC-16/CCITT-FALSE. */
    static int crc16(byte[] data, int length) {
        int crc = 0xFFFF;
        for (int i = 0; i < length; i++) {
            crc ^= (data[i] & 0xFF) << 8;
            for (int b = 0; b < 8; b++) {
                crc = (crc & 0x8000) != 0 ? crc << 1 ^ 0x1021 : crc << 1;
            }
        }
        return crc & 0xFFFF;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Segment s
                && s.kind == kind
                && s.flags == flags
                && Arrays.equals(s.body, body);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * kind + flags) + Arrays.hashCode(body);
    }
}
