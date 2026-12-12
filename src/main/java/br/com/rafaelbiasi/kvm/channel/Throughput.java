package br.com.rafaelbiasi.kvm.channel;

import br.com.rafaelbiasi.kvm.i18n.Texts;

/**
 * Tamanhos e tempos estimados do que passa pelo canal, para a área de transferência e os arquivos
 * (RF-136 e RF-159). O conteúdo nunca é mostrado, só o tamanho.
 */
public final class Throughput {
    /** Vazão do canal a 115200, com o mouse parado (Anexo A.9). */
    public static final int BYTES_PER_SECOND = 7_000;

    /** Com o mouse em uso, o envio fica de 5 a 9 vezes mais lento (Anexo A.9). */
    public static final int SLOWER_MIN = 5;

    public static final int SLOWER_MAX = 9;

    private Throughput() {}

    /** Tamanho para o registro e a interface. */
    public static String size(long bytes) {
        if (bytes < 1024) {
            return Texts.get(bytes == 1 ? "transfer.byte" : "transfer.bytes", bytes);
        }
        if (bytes < 1024 * 1024) {
            return Texts.get("transfer.kb", bytes / 1024.0);
        }
        return Texts.get("transfer.mb", bytes / (1024.0 * 1024));
    }

    /** Segundos para enviar {@code wire} bytes pelo canal, com o mouse parado; ao menos 1. */
    public static long seconds(long wire) {
        return Math.max(1, (wire + BYTES_PER_SECOND - 1) / BYTES_PER_SECOND);
    }

    /** Duração arredondada para cima, em segundos, minutos ou horas. */
    public static String duration(long seconds) {
        if (seconds < 60) {
            return Texts.get("transfer.seconds", seconds);
        }
        long minutes = (seconds + 59) / 60;
        if (minutes < 60) {
            return Texts.get("transfer.minutes", minutes);
        }
        return Texts.get("transfer.hours", minutes / 60, minutes % 60);
    }

    /** Tamanho comprimido e tempo estimado, com o mouse parado e em uso (RF-136 e RF-159). */
    public static String estimate(long wire) {
        long s = seconds(wire);
        return Texts.get(
                "transfer.estimate",
                size(wire),
                duration(s),
                duration(s * SLOWER_MIN),
                duration(s * SLOWER_MAX));
    }

    /**
     * Aviso de que o envio será lento, com a vazão em que a estimativa se baseia (RF-159), para
     * quem confirma um envio acima do limite.
     */
    public static String slowWarning() {
        return Texts.get("transfer.slow", BYTES_PER_SECOND / 1000, SLOWER_MIN, SLOWER_MAX);
    }
}
