package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Labeled;
import java.util.ArrayList;
import java.util.List;

/**
 * Movimentos predefinidos do movimento automático (RF-167). Todos terminam onde começaram, para que
 * o ponteiro não vá se deslocando.
 */
public enum JigglePattern implements Labeled {
    /** Um pixel para o lado e de volta. */
    MINIMAL,
    /** Um pequeno quadrado. */
    SQUARE,
    /** Um pequeno círculo. */
    CIRCLE,
    /** Zigue-zague para o lado e de volta. */
    ZIGZAG,
    /** O desenhado ou escrito pelo usuário. */
    CUSTOM;

    private static final int CIRCLE_RADIUS = 12;
    private static final int CIRCLE_STEPS = 16;

    /**
     * Os passos, cada um enviado numa verificação, cerca de 100 ms depois do anterior. Os
     * predefinidos se afastam da borda de retorno do lado {@code side}: depois da volta, o ponteiro
     * remoto fica encostado nela, e um passo em direção a ela seria cortado, deslocando o ponteiro.
     */
    public List<Point> steps(JigglePath custom, Side side) {
        if (this == CUSTOM) {
            return custom.closed();
        }
        // Os desenhos abaixo avançam no sentido de x positivo, que passa a ser o do local para o
        // remoto.
        return base().stream()
                .map(p ->
                        side.horizontal()
                                ? new Point(p.x() * side.dx, p.y())
                                : new Point(p.y(), p.x() * side.dy))
                .toList();
    }

    private List<Point> base() {
        return switch (this) {
            case MINIMAL -> List.of(new Point(1, 0), new Point(-1, 0));
            case SQUARE ->
                    List.of(
                            new Point(10, 0),
                            new Point(0, 10),
                            new Point(-10, 0),
                            new Point(0, -10));
            case CIRCLE -> circle();
            case ZIGZAG ->
                    List.of(
                            new Point(8, 6),
                            new Point(8, -6),
                            new Point(8, 6),
                            new Point(8, -6),
                            new Point(-8, 6),
                            new Point(-8, -6),
                            new Point(-8, 6),
                            new Point(-8, -6));
            case CUSTOM -> List.of();
        };
    }

    /**
     * Passos entre pontos inteiros do círculo, que começa no ponto mais à esquerda dele: a soma é
     * exatamente zero.
     */
    private static List<Point> circle() {
        List<Point> out = new ArrayList<>();
        Point previous = new Point(0, 0);
        for (int k = 1; k <= CIRCLE_STEPS; k++) {
            double angle = 2 * Math.PI * k / CIRCLE_STEPS;
            Point p =
                    new Point(
                            CIRCLE_RADIUS - (int) Math.round(CIRCLE_RADIUS * Math.cos(angle)),
                            (int) Math.round(CIRCLE_RADIUS * Math.sin(angle)));
            out.add(new Point(p.x() - previous.x(), p.y() - previous.y()));
            previous = p;
        }
        return List.copyOf(out);
    }
}
