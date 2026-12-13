package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Labeled;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Trechos de borda que funcionam como portal (RF-23 a RF-25 e RF-30). */
public record PortalEdges(Side side, List<Edge> edges) {

    public enum Scope implements Labeled {
        ALL,
        OUTER;
    }

    /** Trecho [from, to) da borda do monitor, no eixo paralelo a ela. */
    public record Edge(Monitor monitor, int from, int to) {}

    /** {@code participants} vazio significa todos os monitores. */
    public static PortalEdges of(
            List<Monitor> monitors,
            Side side,
            Scope scope,
            Collection<String> participants,
            int corner) {
        List<Edge> result = new ArrayList<>();
        for (Monitor m : monitors) {
            if (!participants.isEmpty() && !participants.contains(m.id())) {
                continue;
            }
            int start = m.box().alongStart(side);
            List<int[]> parts = new ArrayList<>();
            parts.add(new int[] {start, start + m.box().alongLength(side)});
            if (scope == Scope.OUTER) {
                for (Monitor other : monitors) {
                    if (other != m && touches(m.box(), other.box(), side)) {
                        int from = other.box().alongStart(side);
                        parts = subtract(parts, from, from + other.box().alongLength(side));
                    }
                }
            }
            for (int[] p : parts) {
                if (p[1] - corner > p[0] + corner) {
                    result.add(new Edge(m, p[0] + corner, p[1] - corner));
                }
            }
        }
        return new PortalEdges(side, List.copyOf(result));
    }

    public boolean contains(Monitor monitor, int along) {
        for (Edge e : edges) {
            if (e.monitor().equals(monitor) && along >= e.from() && along < e.to()) {
                return true;
            }
        }
        return false;
    }

    /** Trechos de portal de um monitor, para o brilho (RF-150). */
    public List<Glow.Strip> strips(Monitor monitor) {
        return edges.stream()
                .filter(e -> e.monitor().equals(monitor))
                .map(e -> Glow.Strip.of(monitor.box(), side, e.from(), e.to()))
                .toList();
    }

    /**
     * Ponto da borda do monitor em que encosta o movimento de {@code from} a {@code (x, y)}, se ele
     * chegar à borda dentro de um portal; senão, nulo. Um movimento rápido pode passar da borda:
     * vale o ponto em que a trajetória a cruza.
     */
    public @Nullable Point crossing(Monitor monitor, Point from, int x, int y) {
        Box box = monitor.box();
        int distance = box.distanceToEdge(side, from.x(), from.y());
        int advance = side.along(x - from.x(), y - from.y());
        if (advance <= 0 || distance - advance > 1) {
            return null;
        }
        double t = Math.min(1, distance / (double) advance);
        int along =
                (int)
                        Math.round(
                                side.horizontal()
                                        ? from.y() + (y - from.y()) * t
                                        : from.x() + (x - from.x()) * t);
        return contains(monitor, along) ? box.nearEdge(side, 0, along) : null;
    }

    private static boolean touches(Box m, Box other, Side side) {
        return switch (side) {
            case LEFT -> other.right() == m.x();
            case RIGHT -> other.x() == m.right();
            case UP -> other.bottom() == m.y();
            case DOWN -> other.y() == m.bottom();
        };
    }

    /** Partes de {@code parts} fora de [from, to). */
    static List<int[]> subtract(List<int[]> parts, int from, int to) {
        List<int[]> out = new ArrayList<>();
        for (int[] p : parts) {
            if (to <= p[0] || from >= p[1]) {
                out.add(p);
                continue;
            }
            if (from > p[0]) {
                out.add(new int[] {p[0], from});
            }
            if (to < p[1]) {
                out.add(new int[] {to, p[1]});
            }
        }
        return out;
    }
}
