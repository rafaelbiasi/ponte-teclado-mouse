package br.com.rafaelbiasi.kvm.channel;

import java.util.HashSet;
import java.util.Set;

/**
 * Mensagens do teste do canal (etapa 0 da evolução): numeradas, com conteúdo conferível, alternando
 * tamanhos pequeno e máximo. O computador remoto devolve as do computador local, para medir os dois
 * sentidos.
 *
 * <pre>
 * 0     'T'
 * 1     origem: 'L' (computador local), 'R' (computador remoto) ou 'E' (devolvida pelo computador remoto)
 * 2..3  número
 * 4..   padrão que depende do número e da posição
 * </pre>
 */
public final class Probe {
    public static final int LOCAL = 'L';
    public static final int REMOTE = 'R';
    public static final int ECHO = 'E';
    public static final int[] SIZES = {8, 63};

    /** Contagem de um sentido. */
    public static final class Tally {
        private final Set<Integer> seen = new HashSet<>();
        private int highest = -1;
        private int duplicates;

        public synchronized void add(int seq) {
            if (!seen.add(seq)) {
                duplicates++;
            }
            highest = Math.max(highest, seq);
        }

        public synchronized int received() {
            return seen.size();
        }

        /** Faltantes até o maior número recebido. */
        public synchronized int missing() {
            return highest + 1 - seen.size();
        }

        public synchronized int duplicates() {
            return duplicates;
        }
    }

    private Probe() {}

    public static byte[] message(int origin, int seq) {
        byte[] m = new byte[SIZES[seq % SIZES.length]];
        m[0] = 'T';
        m[1] = (byte) origin;
        m[2] = (byte) (seq >> 8);
        m[3] = (byte) seq;
        for (int i = 4; i < m.length; i++) {
            m[i] = (byte) (seq * 31 + i);
        }
        return m;
    }

    /** Número da mensagem, ou -1 se ela não estiver íntegra. */
    public static int check(byte[] m, int origin) {
        if (m.length < 4 || m[0] != 'T' || m[1] != origin) {
            return -1;
        }
        int seq = (m[2] & 0xFF) << 8 | m[3] & 0xFF;
        if (m.length != SIZES[seq % SIZES.length]) {
            return -1;
        }
        for (int i = 4; i < m.length; i++) {
            if (m[i] != (byte) (seq * 31 + i)) {
                return -1;
            }
        }
        return seq;
    }

    /** Origem de uma mensagem do teste, ou -1. */
    public static int origin(byte[] m) {
        return m.length >= 4 && m[0] == 'T' ? m[1] : -1;
    }

    /** Cópia devolvida, com a origem trocada. */
    public static byte[] echo(byte[] m) {
        byte[] e = m.clone();
        e[1] = (byte) ECHO;
        return e;
    }
}
