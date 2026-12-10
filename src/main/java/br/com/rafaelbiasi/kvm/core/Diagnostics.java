package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.config.Settings;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Relatórios dos testes do diagnóstico e da calibração (RF-102), sem as condições de uso, que ficam
 * com o {@link Controller}. Usado pela thread de captura.
 */
final class Diagnostics {
    private static final long TOUR_STEP_NANOS = 1_000_000_000L;

    private final Settings settings;

    /** Centros das telas ainda a visitar no passeio, um por segundo. */
    private final ArrayDeque<Point> tour = new ArrayDeque<>();

    private long tourNext;

    Diagnostics(Settings settings) {
        this.settings = settings;
    }

    /**
     * Relatórios do teste. O passeio pelas telas começa agora e continua por {@link #nextStop}. A
     * soltura de tudo depende do estado mantido e fica com quem chama.
     */
    List<Report> reports(DiagnosticTest test, RemotePointer pointer, long now) {
        Box p = pointer.layout().primary().box();
        int right = p.w() - 1;
        int bottom = p.h() - 1;
        Side direction = settings.get(Settings.TEST_DIRECTION);
        Point edge =
                new Box(0, 0, p.w(), p.h())
                        .nearEdge(direction, 0, direction.horizontal() ? p.h() / 2 : p.w() / 2);
        return switch (test) {
            case TOP_LEFT -> at(pointer, 0, 0);
            case TOP_RIGHT -> at(pointer, right, 0);
            case BOTTOM_LEFT -> at(pointer, 0, bottom);
            case BOTTOM_RIGHT -> at(pointer, right, bottom);
            case LAST_ROW -> at(pointer, p.w() / 2, bottom);
            case BEYOND_LAST_ROW -> {
                at(pointer, p.w() / 2, bottom); // o limite esperado passa a ser a posição virtual
                yield List.of(pointer.probe(p.w() / 2, p.h()));
            }
            case KEY_A -> List.of(new Report.Keyboard(0, List.of(0x04)), Report.Keyboard.NEUTRAL);
            case LEFT_BUTTON -> click(pointer, 1);
            case RIGHT_BUTTON -> click(pointer, 2);
            case MIDDLE_BUTTON -> click(pointer, 4);
            case WHEEL -> List.of(pointer.wheel(1));
            case RELEASE_ALL -> throw new IllegalArgumentException("depende do estado mantido");
            case HYBRID_ABSOLUTE, HYBRID_RETURN -> at(pointer, edge.x(), edge.y());
            case HYBRID_RELATIVE -> {
                int units = settings.get(Settings.TEST_UNITS);
                yield List.of(
                        new Report.Relative(
                                direction.dx * units, direction.dy * units, 0, 0, false));
            }
            case TOUR -> {
                Screen primary = pointer.layout().primary();
                pointer.layout().screens().stream()
                        .filter(s -> s != primary)
                        .forEach(s -> tour.add(s.box().center()));
                tour.add(primary.box().center());
                tourNext = now;
                yield List.of();
            }
        };
    }

    /** O passeio tem uma parada para agora. */
    boolean tourDue(long now) {
        return !tour.isEmpty() && now >= tourNext;
    }

    /** Próxima parada do passeio, quando {@link #tourDue}. */
    Point nextStop(long now) {
        tourNext = now + TOUR_STEP_NANOS;
        return tour.remove();
    }

    void stopTour() {
        tour.clear();
    }

    /** Leva o ponteiro à borda inicial da tela e o desloca em direção à oposta (RF-102). */
    static List<Report> calibration(Calibration c, Side side, int units) {
        // Usa as relações já obtidas nas telas anteriores, ainda não gravadas.
        RemotePointer probe = new RemotePointer(c.layout(), side, false, ButtonMode.RELATIVE);
        List<Report> out = new ArrayList<>(probe.placeAt(c.start()));
        out.add(
                new Report.Relative(
                        c.direction().dx * units, c.direction().dy * units, 0, 0, false));
        return out;
    }

    private static List<Report> at(RemotePointer pointer, int x, int y) {
        Box p = pointer.layout().primary().box();
        return pointer.placeAt(new Point(p.x() + x, p.y() + y));
    }

    private static List<Report> click(RemotePointer pointer, int mask) {
        List<Report> out = new ArrayList<>(pointer.button(mask, true));
        out.addAll(pointer.button(mask, false));
        return out;
    }
}
