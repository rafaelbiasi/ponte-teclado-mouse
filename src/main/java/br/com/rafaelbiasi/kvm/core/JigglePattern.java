package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Labeled;
import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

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
    /** Uma reta para o lado e de volta pelo mesmo caminho. */
    BACK_AND_FORTH,
    /** Alguns pontos sorteados a cada vez, perto do ponto de partida, e de volta a ele. */
    RANDOM_SMALL,
    /** Como {@link #RANDOM_SMALL}, mais longe. */
    RANDOM_MEDIUM,
    /** Como {@link #RANDOM_SMALL}, bem mais longe. */
    RANDOM_LARGE,
    /** O desenhado ou escrito pelo usuário. */
    CUSTOM;

    private static final int CIRCLE_RADIUS = 12;
    private static final int CIRCLE_STEPS = 16;

    /** Pontos sorteados em cada movimento aleatório. */
    static final int RANDOM_POINTS = 5;

    /**
     * Os passos, cada um enviado numa verificação, cerca de 100 ms depois do anterior. Os
     * predefinidos se afastam da borda de retorno do lado {@code side}: depois da volta, o ponteiro
     * remoto fica encostado nela, e um passo em direção a ela seria cortado. Os aleatórios usam
     * {@code random}.
     */
    public List<Point> steps(JigglePath custom, Side side, RandomGenerator random) {
        if (this == CUSTOM) {
            return custom.closed();
        }
        // Os desenhos abaixo avançam no sentido de x positivo, que passa a ser o do local para o
        // remoto.
        return base(random).stream()
                .map(p ->
                        side.horizontal()
                                ? new Point(p.x() * side.dx, p.y())
                                : new Point(p.y(), p.x() * side.dy))
                .toList();
    }

    /** Distância máxima do ponto de partida, nos movimentos aleatórios; 0 nos demais. */
    int reach() {
        return switch (this) {
            case RANDOM_SMALL -> 15;
            case RANDOM_MEDIUM -> 80;
            case RANDOM_LARGE -> 300;
            default -> 0;
        };
    }

    private List<Point> base(RandomGenerator random) {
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
            case BACK_AND_FORTH ->
                    List.of(
                            new Point(10, 0),
                            new Point(10, 0),
                            new Point(10, 0),
                            new Point(10, 0),
                            new Point(-10, 0),
                            new Point(-10, 0),
                            new Point(-10, 0),
                            new Point(-10, 0));
            case RANDOM_SMALL, RANDOM_MEDIUM, RANDOM_LARGE -> wander(reach(), random);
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

    /**
     * Passa por pontos sorteados até {@code reach} pixels do de partida, só do lado oposto à borda
     * de retorno, e volta a ele.
     */
    private static List<Point> wander(int reach, RandomGenerator random) {
        List<Point> out = new ArrayList<>();
        Point previous = new Point(0, 0);
        for (int k = 0; k < RANDOM_POINTS; k++) {
            Point p;
            do {
                p = new Point(random.nextInt(0, reach + 1), random.nextInt(-reach, reach + 1));
            } while (p.equals(previous));
            out.add(new Point(p.x() - previous.x(), p.y() - previous.y()));
            previous = p;
        }
        if (!previous.equals(new Point(0, 0))) {
            out.add(new Point(-previous.x(), -previous.y()));
        }
        return List.copyOf(out);
    }
}
