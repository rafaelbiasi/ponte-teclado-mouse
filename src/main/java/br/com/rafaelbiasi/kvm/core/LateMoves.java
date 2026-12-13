package br.com.rafaelbiasi.kvm.core;

import java.util.Objects;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Movimentos em trânsito ao devolver o controle (RF-59). Quando o controle volta, costuma haver
 * movimentos já calculados pelo Windows a partir de onde o ponteiro oculto estava. Aceitos, eles
 * desfariam o reposicionamento. Usado pela thread de captura.
 */
final class LateMoves {
    /** Depois disso, nenhum movimento antigo ainda chega. */
    static final long WINDOW_NANOS = 100_000_000L;

    /** Quantos movimentos atrasados podem chegar: um por dispositivo em uso. */
    static final int MAX = 4;

    private @Nullable Point from;
    private @Nullable Point to;
    private long time;
    private int remaining;

    /** O ponteiro foi levado de {@code from} a {@code to} no instante {@code now}. */
    void handedBack(Point from, Point to, long now) {
        this.from = from;
        this.to = to;
        time = now;
        remaining = MAX;
    }

    /**
     * O movimento para {@code p} foi calculado a partir da posição antiga e deve ser descartado. Um
     * movimento atrasado fica mais perto de onde o ponteiro estava do que de onde ele está. {@code
     * cursor} só é consultado logo após uma devolução, para não pesar em cada movimento.
     */
    boolean late(Point p, Supplier<Point> cursor, long now) {
        if (remaining == 0 || p.equals(to) || now - time > WINDOW_NANOS) {
            return false;
        }
        // Com movimentos a esperar, a devolução já registrou de onde e para onde.
        Point f = Objects.requireNonNull(from);
        Point t = Objects.requireNonNull(to);
        Point at = cursor.get();
        boolean late = 2 * p.distance(f) < p.distance(at.equals(f) ? t : at);
        if (late) {
            remaining--;
        }
        return late;
    }
}
