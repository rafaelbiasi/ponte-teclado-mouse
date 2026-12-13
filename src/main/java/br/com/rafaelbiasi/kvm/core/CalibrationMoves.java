package br.com.rafaelbiasi.kvm.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Movimentos da calibração e da volta pelas telas que a conclui (RF-102), sem as condições de uso,
 * que ficam com o {@link Controller}. Usado pela thread de captura.
 */
final class CalibrationMoves {
    private static final long TOUR_STEP_NANOS = 1_000_000_000L;

    /** Centros das telas ainda a visitar na volta pelas telas, um por segundo. */
    private final ArrayDeque<Point> tour = new ArrayDeque<>();

    private long tourNext;

    /**
     * Começa agora a volta pelas telas, terminando na principal; continua por {@link #nextStop}.
     */
    void startTour(ScreenLayout layout, long now) {
        tour.clear();
        Screen primary = layout.primary();
        layout.screens().stream()
                .filter(s -> s != primary)
                .forEach(s -> tour.add(s.box().center()));
        tour.add(primary.box().center());
        tourNext = now;
    }

    /** A volta pelas telas tem uma parada para agora. */
    boolean tourDue(long now) {
        return !tour.isEmpty() && now >= tourNext;
    }

    /** Próxima parada da volta pelas telas, quando {@link #tourDue}. */
    Point nextStop(long now) {
        tourNext = now + TOUR_STEP_NANOS;
        return tour.remove();
    }

    void stopTour() {
        tour.clear();
    }

    /** A volta pelas telas ainda tem paradas. */
    boolean touring() {
        return !tour.isEmpty();
    }

    /** Leva o ponteiro à borda inicial da tela e o desloca em direção à oposta (RF-102). */
    static List<Report> step(Calibration c, Side side, int units) {
        // Usa as relações já obtidas nas telas anteriores, ainda não gravadas.
        RemotePointer probe = new RemotePointer(c.layout(), side, false, ButtonMode.RELATIVE);
        List<Report> out = new ArrayList<>(probe.placeAt(c.start()));
        out.add(
                new Report.Relative(
                        c.direction().dx * units, c.direction().dy * units, 0, 0, false));
        return out;
    }
}
