package br.com.rafaelbiasi.kvm.core;

/** Retângulo em pixels; direita e base são exclusivas. */
public record Box(int x, int y, int w, int h) {
    public int right() {
        return x + w;
    }

    public int bottom() {
        return y + h;
    }

    public boolean contains(int px, int py) {
        return px >= x && px < right() && py >= y && py < bottom();
    }

    public boolean overlaps(Box o) {
        return x < o.right() && o.x < right() && y < o.bottom() && o.y < bottom();
    }

    public Point clamp(int px, int py) {
        return new Point(Math.clamp(px, x, right() - 1), Math.clamp(py, y, bottom() - 1));
    }

    public Point center() {
        return new Point(x + w / 2, y + h / 2);
    }

    /** Distância, em pixels, de um ponto interno até a borda do lado indicado (0 = encostado). */
    public int distanceToEdge(Side side, int px, int py) {
        return switch (side) {
            case LEFT -> px - x;
            case RIGHT -> right() - 1 - px;
            case UP -> py - y;
            case DOWN -> bottom() - 1 - py;
        };
    }

    /** Ponto a {@code inset} pixels da borda do lado, na coordenada {@code along} do outro eixo. */
    public Point nearEdge(Side side, int inset, int along) {
        return switch (side) {
            case LEFT -> clamp(x + inset, along);
            case RIGHT -> clamp(right() - 1 - inset, along);
            case UP -> clamp(along, y + inset);
            case DOWN -> clamp(along, bottom() - 1 - inset);
        };
    }

    /** Início do eixo paralelo à borda do lado. */
    public int alongStart(Side side) {
        return side.horizontal() ? y : x;
    }

    /** Comprimento do eixo paralelo à borda do lado. */
    public int alongLength(Side side) {
        return side.horizontal() ? h : w;
    }

    /** Posição proporcional (0 a 1) de um ponto, no eixo paralelo à borda do lado. */
    public double fraction(Side side, Point p) {
        return ((side.horizontal() ? p.y() : p.x()) - alongStart(side))
                / (double) (alongLength(side) - 1);
    }

    /** Ponto a {@code inset} pixels da borda do lado, na posição proporcional (0 a 1). */
    public Point atFraction(Side side, int inset, double fraction) {
        return nearEdge(
                side,
                inset,
                alongStart(side) + (int) Math.round(fraction * (alongLength(side) - 1)));
    }

    /** Menor retângulo que contém todos. */
    public static Box union(Iterable<Box> boxes) {
        int l = Integer.MAX_VALUE;
        int t = Integer.MAX_VALUE;
        int r = Integer.MIN_VALUE;
        int b = Integer.MIN_VALUE;
        for (Box o : boxes) {
            l = Math.min(l, o.x);
            t = Math.min(t, o.y);
            r = Math.max(r, o.right());
            b = Math.max(b, o.bottom());
        }
        return new Box(l, t, r - l, b - t);
    }
}
