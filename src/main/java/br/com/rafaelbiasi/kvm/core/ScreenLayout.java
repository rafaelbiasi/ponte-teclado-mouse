package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** Conjunto das telas do computador remoto, tratado como uma única superfície (RF-95 a RF-98). */
public final class ScreenLayout {
    public static final int MAX_SCREENS = 16;
    public static final ScreenLayout DEFAULT =
            new ScreenLayout(List.of(new Screen(new Box(0, 0, 1920, 1080), true, 1.0)));

    /** Trecho percorrido dentro de uma tela. */
    public record Leg(Screen screen, Point from, Point to) {}

    /** Resultado de um movimento; o excesso é o que ficou além do limite das telas. */
    public record Walk(Point end, List<Leg> legs, int overflowX, int overflowY) {}

    /**
     * Passagem entre telas vizinhas: último pixel de uma e o primeiro da outra ficam em [from, to).
     */
    public record Hop(Screen a, Screen b, Side direction, int from, int to) {
        /** Último pixel em {@code a}, na coordenada mais próxima da desejada. */
        public Point exit(Point wanted) {
            int margin = Math.min(16, (to - from) / 4);
            int along = direction.horizontal() ? wanted.y() : wanted.x();
            return a.box()
                    .nearEdge(direction, 0, Math.clamp(along, from + margin, to - 1 - margin));
        }

        public Point entry(Point exit) {
            return new Point(exit.x() + direction.dx, exit.y() + direction.dy);
        }
    }

    private final List<Screen> screens;
    private final Screen primary;
    private final Box bounds;

    public ScreenLayout(List<Screen> screens) {
        String error = problem(screens);
        if (error != null) {
            throw new IllegalArgumentException(error);
        }
        this.screens = List.copyOf(screens);
        this.primary = screens.stream().filter(Screen::primary).findFirst().orElseThrow();
        this.bounds = Box.union(screens.stream().map(Screen::box).toList());
    }

    /** Motivo pelo qual a disposição é inválida, ou {@code null}. */
    public static @Nullable String problem(List<Screen> screens) {
        if (screens.isEmpty() || screens.size() > MAX_SCREENS) {
            return Texts.get("screens.count", MAX_SCREENS);
        }
        if (screens.stream().filter(Screen::primary).count() != 1) {
            return Texts.get("screens.onePrimary");
        }
        for (Screen s : screens) {
            Box b = s.box();
            if (b.w() < 320 || b.w() > 15360 || b.h() < 200 || b.h() > 8640) {
                return Texts.get("screens.size");
            }
            if (Math.abs((long) b.x()) > 1_000_000 || Math.abs((long) b.y()) > 1_000_000) {
                return Texts.get("screens.position");
            }
            if (!(s.pixelsPerUnit() >= 0.1 && s.pixelsPerUnit() <= 10)) {
                return Texts.get("screens.scale");
            }
        }
        for (int i = 0; i < screens.size(); i++) {
            for (int j = i + 1; j < screens.size(); j++) {
                if (screens.get(i).box().overlaps(screens.get(j).box())) {
                    return Texts.get("screens.overlap", i + 1, j + 1);
                }
            }
        }
        List<Screen> reached = new ArrayList<>(List.of(screens.getFirst()));
        for (int i = 0; i < reached.size(); i++) {
            for (Screen s : screens) {
                if (!containsSame(reached, s) && hop(reached.get(i), s) != null) {
                    reached.add(s);
                }
            }
        }
        return reached.size() == screens.size() ? null : Texts.get("screens.apart");
    }

    private static boolean containsSame(List<Screen> list, Screen s) {
        return list.stream().anyMatch(o -> o == s);
    }

    public List<Screen> screens() {
        return screens;
    }

    public Screen primary() {
        return primary;
    }

    public Box bounds() {
        return bounds;
    }

    public boolean single() {
        return screens.size() == 1;
    }

    public @Nullable Screen at(int x, int y) {
        for (Screen s : screens) {
            if (s.box().contains(x, y)) {
                return s;
            }
        }
        return null;
    }

    /** O ponto das telas mais perto de (x, y); sempre há um, pois há ao menos uma tela. */
    public Point nearest(int x, int y) {
        Point wanted = new Point(x, y);
        @Nullable Point best = null;
        for (Screen s : screens) {
            Point p = s.box().clamp(x, y);
            if (best == null || p.distance(wanted) < best.distance(wanted)) {
                best = p;
            }
        }
        return Objects.requireNonNull(best);
    }

    /** Ponto da borda de retorno na posição proporcional (0 a 1) da extensão total. */
    public @Nullable Point returnEdge(Side remoteSide, double fraction) {
        Side back = remoteSide.opposite();
        int along =
                bounds.alongStart(back)
                        + (int)
                                Math.round(
                                        Math.clamp(fraction, 0, 1)
                                                * (bounds.alongLength(back) - 1));
        Point best = null;
        for (Screen s : screens) {
            int start = s.box().alongStart(back);
            if (along >= start && along < start + s.box().alongLength(back)) {
                Point p = s.box().nearEdge(back, 0, along);
                if (best == null || back.along(p.x() - best.x(), p.y() - best.y()) > 0) {
                    best = p;
                }
            }
        }
        return best;
    }

    /**
     * Trechos que formam a borda de retorno: os voltados para o computador local sem outra tela
     * adiante (RF-98).
     */
    public List<Glow.Strip> returnStrips(Side remoteSide) {
        return entryStrips(remoteSide, all());
    }

    /** Todas as telas, como conjunto de telas de chegada (RF-155). */
    public int all() {
        return (1 << screens.size()) - 1;
    }

    /**
     * Telas de chegada, com o bit {@code i} para a tela {@code i}, a partir dos números escolhidos,
     * contados de 1 (RF-155). Os números sem tela são desconsiderados; sem nenhuma tela, valem
     * todas, para que a ida nunca fique impossível.
     */
    public int entry(List<Integer> numbers) {
        int mask = 0;
        for (int n : numbers) {
            if (n >= 1 && n <= screens.size()) {
                mask |= 1 << (n - 1);
            }
        }
        return mask == 0 ? all() : mask;
    }

    /** Somente as telas que existem; sem nenhuma, todas (RF-155). */
    public int entryMask(int mask) {
        int valid = mask & all();
        return valid == 0 ? all() : valid;
    }

    private List<Screen> chosen(int entry) {
        int mask = entryMask(entry);
        List<Screen> out = new ArrayList<>();
        for (int i = 0; i < screens.size(); i++) {
            if ((mask & 1 << i) != 0) {
                out.add(screens.get(i));
            }
        }
        return out;
    }

    /**
     * Trechos de chegada: nas telas de chegada, a borda voltada para o computador local sem outra
     * tela de chegada adiante (RF-155). Com todas, é a borda de retorno.
     */
    public List<Glow.Strip> entryStrips(Side remoteSide, int entry) {
        Side back = remoteSide.opposite();
        List<Screen> chosen = chosen(entry);
        List<Glow.Strip> out = new ArrayList<>();
        for (Screen s : chosen) {
            Box b = s.box();
            int start = b.alongStart(back);
            List<int[]> parts = new ArrayList<>();
            parts.add(new int[] {start, start + b.alongLength(back)});
            Point edge = b.nearEdge(back, 0, start);
            for (Screen other : chosen) {
                Box o = other.box();
                Point beyond = o.nearEdge(back, 0, o.alongStart(back));
                if (other != s && back.along(beyond.x() - edge.x(), beyond.y() - edge.y()) > 0) {
                    int from = o.alongStart(back);
                    parts = PortalEdges.subtract(parts, from, from + o.alongLength(back));
                }
            }
            for (int[] p : parts) {
                out.add(Glow.Strip.of(b, back, p[0], p[1]));
            }
        }
        return out;
    }

    /**
     * Ponto de chegada na posição proporcional (0 a 1) da extensão das telas de chegada, ao longo
     * da borda voltada para o computador local (RF-34 e RF-155). Em um vão entre elas, o ponto mais
     * próximo de uma delas. Com todas, é o da borda de retorno.
     */
    public Point entryEdge(Side remoteSide, double fraction, int entry) {
        Side back = remoteSide.opposite();
        List<Screen> chosen = chosen(entry);
        Box span = Box.union(chosen.stream().map(Screen::box).toList());
        int along =
                span.alongStart(back)
                        + (int)
                                Math.round(
                                        Math.clamp(fraction, 0, 1) * (span.alongLength(back) - 1));
        @Nullable Point best = null;
        int gap = Integer.MAX_VALUE;
        for (Screen s : chosen) {
            Box b = s.box();
            int start = b.alongStart(back);
            int distance =
                    Math.max(0, Math.max(start - along, along - (start + b.alongLength(back) - 1)));
            Point p = b.nearEdge(back, 0, along);
            if (best == null
                    || distance < gap
                    || distance == gap && back.along(p.x() - best.x(), p.y() - best.y()) > 0) {
                best = p;
                gap = distance;
            }
        }
        return Objects.requireNonNull(best, "sempre há uma tela de chegada"); // entryMask nunca é 0
    }

    /**
     * Posição proporcional (0 a 1) de um ponto, na extensão das telas de chegada ao longo da borda
     * de retorno: a referência da volta, a mesma da ida (RF-59 e RF-155). Fora dessa extensão, a
     * extremidade mais próxima.
     */
    public double entryFraction(Side remoteSide, Point p, int entry) {
        Box span = Box.union(chosen(entry).stream().map(Screen::box).toList());
        return Math.clamp(span.fraction(remoteSide, p), 0, 1);
    }

    /** Posição proporcional (0 a 1) de um ponto, no eixo paralelo à borda de retorno. */
    public double fraction(Side remoteSide, Point p) {
        return bounds.fraction(remoteSide, p);
    }

    /** Distância até a borda de retorno, na linha do ponto. */
    public int distanceToReturnEdge(Side remoteSide, Point p) {
        Point edge = Objects.requireNonNull(returnEdge(remoteSide, fraction(remoteSide, p)));
        return remoteSide.opposite().along(edge.x() - p.x(), edge.y() - p.y());
    }

    /** Ponto da tela principal mais próximo do meio da borda de retorno (RF-03). */
    public Point restPoint(Side remoteSide) {
        Point middle = Objects.requireNonNull(returnEdge(remoteSide, 0.5));
        return primary.box().clamp(middle.x(), middle.y());
    }

    /**
     * Desloca um ponto pelas telas, passando de uma a outra somente pelas bordas em comum e
     * deslizando ao longo dos limites. {@code confine}, se informado, impede sair daquela tela.
     */
    public Walk walk(Point start, int dx, int dy, @Nullable Screen confine) {
        Screen current = Objects.requireNonNull(at(start.x(), start.y()), "início fora das telas");
        List<Leg> legs = new ArrayList<>();
        Point from = start;
        int overflowX = 0;
        int overflowY = 0;
        int tx = start.x() + dx;
        int ty = start.y() + dy;

        while (!current.box().contains(tx, ty)) {
            Box b = current.box();
            double timeX = exitTime(from.x(), tx, b.x(), b.right());
            double timeY = exitTime(from.y(), ty, b.y(), b.bottom());
            if (timeX <= timeY) {
                int nx = tx > from.x() ? b.right() : b.x() - 1;
                int ny =
                        Math.clamp(
                                Math.round(from.y() + (ty - from.y()) * timeX),
                                b.y(),
                                b.bottom() - 1);
                Screen next = confine != null ? null : at(nx, ny);
                int edge = tx > from.x() ? b.right() - 1 : b.x();
                if (next == null) {
                    overflowX += tx - edge;
                    tx = edge;
                } else {
                    legs.add(new Leg(current, from, new Point(edge, ny)));
                    from = new Point(nx, ny);
                    current = next;
                }
            } else {
                int ny = ty > from.y() ? b.bottom() : b.y() - 1;
                int nx =
                        Math.clamp(
                                Math.round(from.x() + (tx - from.x()) * timeY),
                                b.x(),
                                b.right() - 1);
                Screen next = confine != null ? null : at(nx, ny);
                int edge = ty > from.y() ? b.bottom() - 1 : b.y();
                if (next == null) {
                    overflowY += ty - edge;
                    ty = edge;
                } else {
                    legs.add(new Leg(current, from, new Point(nx, edge)));
                    from = new Point(nx, ny);
                    current = next;
                }
            }
        }
        Point end = new Point(tx, ty);
        legs.add(new Leg(current, from, end));
        return new Walk(end, legs, overflowX, overflowY);
    }

    private static double exitTime(int from, int to, int low, int high) {
        if (to >= high) {
            return (high - from) / (double) (to - from);
        }
        if (to < low) {
            return (from - low + 1) / (double) (from - to);
        }
        return Double.POSITIVE_INFINITY;
    }

    /** Menor sequência de passagens entre duas telas. */
    public List<Hop> path(Screen a, Screen b) {
        Map<Integer, Hop> arrivedBy = new HashMap<>();
        ArrayDeque<Screen> queue = new ArrayDeque<>(List.of(a));
        while (!queue.isEmpty()) {
            Screen s = queue.remove();
            if (s == b) {
                break;
            }
            for (Screen next : screens) {
                if (next != a && !arrivedBy.containsKey(screens.indexOf(next))) {
                    Hop h = hop(s, next);
                    if (h != null) {
                        arrivedBy.put(screens.indexOf(next), h);
                        queue.add(next);
                    }
                }
            }
        }
        List<Hop> hops = new ArrayList<>();
        for (Screen s = b; s != a; ) {
            Hop h = Objects.requireNonNull(arrivedBy.get(screens.indexOf(s)));
            hops.add(h);
            s = h.a();
        }
        Collections.reverse(hops);
        return hops;
    }

    private static @Nullable Hop hop(Screen a, Screen b) {
        Box p = a.box();
        Box q = b.box();
        for (Side d : Side.values()) {
            boolean touching =
                    switch (d) {
                        case LEFT -> q.right() == p.x();
                        case RIGHT -> q.x() == p.right();
                        case UP -> q.bottom() == p.y();
                        case DOWN -> q.y() == p.bottom();
                    };
            int from = Math.max(p.alongStart(d), q.alongStart(d));
            int to =
                    Math.min(
                            p.alongStart(d) + p.alongLength(d), q.alongStart(d) + q.alongLength(d));
            if (touching && to > from) {
                return new Hop(a, b, d, from, to);
            }
        }
        return null;
    }

    /**
     * Formato: {@code x,y,largura,altura,pixelsPorUnidade[,principal]}, com telas separadas por
     * ponto e vírgula.
     */
    public String format() {
        StringBuilder sb = new StringBuilder();
        for (Screen s : screens) {
            Box b = s.box();
            sb.append(sb.isEmpty() ? "" : ";")
                    .append(
                            String.format(
                                    Locale.ROOT,
                                    "%d,%d,%d,%d,%.5f%s",
                                    b.x(),
                                    b.y(),
                                    b.w(),
                                    b.h(),
                                    s.pixelsPerUnit(),
                                    s.primary() ? ",principal" : ""));
        }
        return sb.toString();
    }

    public static ScreenLayout parse(String text) {
        List<Screen> list = new ArrayList<>();
        try {
            for (String part : text.split(";")) {
                String[] f = part.trim().split(",");
                list.add(
                        new Screen(
                                new Box(
                                        Integer.parseInt(f[0]),
                                        Integer.parseInt(f[1]),
                                        Integer.parseInt(f[2]),
                                        Integer.parseInt(f[3])),
                                f.length > 5,
                                Double.parseDouble(f[4])));
            }
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(Texts.get("screens.invalid"));
        }
        return new ScreenLayout(list);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ScreenLayout l && l.screens.equals(screens);
    }

    @Override
    public int hashCode() {
        return screens.hashCode();
    }

    @Override
    public String toString() {
        return format();
    }
}
