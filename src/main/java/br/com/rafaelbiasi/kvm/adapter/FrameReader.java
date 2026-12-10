package br.com.rafaelbiasi.kvm.adapter;

import java.util.Arrays;

/**
 * Separa as mensagens do adaptador em um fluxo contínuo de bytes. O que sobra de uma leitura é
 * guardado para a seguinte. Bytes que não formam uma mensagem válida são descartados, sem derrubar
 * a conexão (RF-121): um resto de dados do canal pode conter {@code 57 AB} e parecer um cabeçalho.
 */
final class FrameReader {
    /** Sem novos bytes por esse tempo, um cabeçalho incompleto é tratado como falso. */
    static final long STALE_NANOS = 50_000_000L;

    private static final int MAX_DATA = 64;
    private static final int LIMIT = 4096;

    private byte[] buffer = new byte[256];
    private int start;
    private int end;
    private long lastByte;
    private long discarded;

    void feed(byte[] data, int n, long now) {
        if (n <= 0) {
            return;
        }
        if (end - start + n > LIMIT) {
            // Lixo acumulado sem nenhuma mensagem válida: só o mais recente interessa.
            discarded += end - start;
            start = end;
        }
        if (end + n > buffer.length) {
            int size = end - start;
            byte[] target =
                    size + n > buffer.length
                            ? new byte[Math.max(buffer.length * 2, size + n)]
                            : buffer;
            System.arraycopy(buffer, start, target, 0, size);
            buffer = target;
            start = 0;
            end = size;
        }
        System.arraycopy(data, 0, buffer, end, n);
        end += n;
        lastByte = now;
    }

    /** Próxima mensagem completa e com verificação correta, ou {@code null}. */
    byte[] next(long now) {
        boolean stale = now - lastByte > STALE_NANOS;
        while (true) {
            int i = start;
            while (i + 1 < end && !(buffer[i] == 0x57 && buffer[i + 1] == (byte) 0xAB)) {
                i++;
            }
            if (i + 1 >= end) {
                // Um 57 no fim pode ser o início de um cabeçalho ainda incompleto.
                int keep = i < end && buffer[i] == 0x57 && !stale ? i : end;
                discarded += keep - start;
                start = keep;
                return null;
            }
            discarded += i - start;
            start = i;
            if (end - start < 5) {
                if (stale) {
                    skip();
                    continue;
                }
                return null;
            }
            int length = buffer[start + 4] & 0xFF;
            if (length > MAX_DATA) {
                skip();
                continue;
            }
            int total = length + 6;
            if (end - start < total) {
                if (stale) {
                    skip();
                    continue;
                }
                return null;
            }
            byte[] frame = Arrays.copyOfRange(buffer, start, start + total);
            if (frame[total - 1] == Ch9329.checksum(frame)) {
                start += total;
                return frame;
            }
            skip();
        }
    }

    private void skip() {
        start++;
        discarded++;
    }

    /** Bytes descartados até agora. */
    long discarded() {
        return discarded;
    }

    boolean empty() {
        return start == end;
    }
}
