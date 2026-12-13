package br.com.rafaelbiasi.kvm.core;

import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/**
 * Intervalos entre movimentos enviados ao adaptador com o mouse em uso contínuo (RF-133, CA-46).
 * Pode ser usado de qualquer thread.
 */
public final class MotionTimes {
    /** Resumo de um período: quantidade de intervalos, 99% até, e o maior, em milissegundos. */
    public record Summary(int count, double p99Millis, double maxMillis) {}

    /** Menos que isso é pouco movimento para um resumo útil. */
    public static final int MIN_COUNT = 100;

    private static final long BUCKET_NANOS = 100_000L;
    private static final int BUCKETS = 1_000; // até 100 ms; acima, conta no último

    private final int[] histogram = new int[BUCKETS];
    private int count;
    private long max;

    public synchronized void add(long nanos) {
        histogram[(int) Math.min(BUCKETS - 1, Math.max(0, nanos) / BUCKET_NANOS)]++;
        count++;
        max = Math.max(max, nanos);
    }

    /** Resumo desde a última chamada, ou nulo com menos de {@link #MIN_COUNT} intervalos. */
    public synchronized @Nullable Summary take() {
        Summary s = null;
        if (count >= MIN_COUNT) {
            int wanted = (int) Math.ceil(count * 0.99);
            int seen = 0;
            int bucket = 0;
            while ((seen += histogram[bucket]) < wanted) {
                bucket++;
            }
            double p99 =
                    bucket == BUCKETS - 1
                            ? max / 1e6
                            : Math.min(max, (bucket + 1) * BUCKET_NANOS) / 1e6;
            s = new Summary(count, p99, max / 1e6);
        }
        Arrays.fill(histogram, 0);
        count = 0;
        max = 0;
        return s;
    }
}
