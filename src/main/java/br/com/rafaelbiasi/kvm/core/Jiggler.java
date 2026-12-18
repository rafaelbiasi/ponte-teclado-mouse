package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.config.JiggleTiming;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import java.util.ArrayDeque;
import java.util.List;
import java.util.random.RandomGenerator;
import org.jspecify.annotations.Nullable;

/**
 * Quando acontece o movimento automático e quais são os passos de cada um (RF-167 e RF-168). Quem
 * decide se um passo pode ir ao computador remoto agora é o {@link Controller}.
 *
 * <p>Usado pela thread de captura; {@link #on} e {@link #secondsLeft} aceitam qualquer thread.
 */
final class Jiggler {
    private static final long SECOND = 1_000_000_000L;

    /**
     * Maior deslocamento de cada verificação, em cada eixo: um passo maior é dividido, para que o
     * movimento seja visto e possa ser interrompido pelo usuário no meio (RF-167).
     */
    static final int SPAN = 50;

    private enum Phase {
        IDLE,
        MOVING,
        /** Os passos cortados por uma borda são compensados, para voltar ao ponto de partida. */
        CORRECTING
    }

    private final Settings settings;
    private final RandomGenerator random;

    private volatile boolean on;

    /** Quando começa o próximo movimento. */
    private volatile long due;

    /** Passos ainda por enviar do movimento em curso. */
    private final ArrayDeque<Point> steps = new ArrayDeque<>();

    private Phase phase = Phase.IDLE;

    /** O que os passos enviados deixaram de andar, por esbarrar na borda das telas. */
    private int lostX;

    private int lostY;

    Jiggler(Settings settings, RandomGenerator random) {
        this.settings = settings;
        this.random = random;
    }

    boolean on() {
        return on;
    }

    void start(long now) {
        on = true;
        drop();
        schedule(now);
    }

    void stop() {
        on = false;
        drop();
    }

    /**
     * O usuário usou o computador remoto: a contagem recomeça, e o movimento em curso é abandonado
     * na hora, onde estiver (RF-168).
     */
    void activity(long now) {
        if (on) {
            drop();
            schedule(now);
        }
    }

    /** O movimento em curso se perde, como numa nova conexão; a contagem continua. */
    void interrupt() {
        drop();
    }

    /** Vale o intervalo configurado agora, contado a partir deste momento. */
    void settingsChanged(long now) {
        if (on && phase == Phase.IDLE) {
            schedule(now);
        }
    }

    /**
     * O passo a enviar agora, ou nulo. O intervalo até o próximo movimento conta a partir do começo
     * deste. Depois do último passo, se algum foi cortado ({@link #sent}), vem a compensação.
     */
    @Nullable Point next(long now) {
        if (!on) {
            return null;
        }
        if (steps.isEmpty() && phase == Phase.MOVING && (lostX != 0 || lostY != 0)) {
            phase = Phase.CORRECTING;
            split(List.of(new Point(lostX, lostY)));
        }
        if (steps.isEmpty()) {
            phase = Phase.IDLE;
            if (now - due < 0) {
                return null;
            }
            split(
                    settings.get(SettingDefs.JIGGLE_PATTERN)
                            .steps(
                                    settings.get(SettingDefs.JIGGLE_CUSTOM),
                                    settings.get(SettingDefs.SIDE),
                                    random));
            phase = Phase.MOVING;
            lostX = 0;
            lostY = 0;
            schedule(now);
        }
        return steps.poll();
    }

    /**
     * O passo {@code planned} foi enviado e moveu o ponteiro {@code actual}: menos, se esbarrou na
     * borda das telas. A diferença é compensada no fim do movimento, uma vez.
     */
    void sent(Point planned, Point actual) {
        if (phase == Phase.MOVING) {
            lostX += planned.x() - actual.x();
            lostY += planned.y() - actual.y();
        }
    }

    /** Segundos até o próximo movimento, arredondados para cima; 0 se já for a hora. */
    long secondsLeft(long now) {
        long left = due - now;
        return left <= 0 ? 0 : (left + SECOND - 1) / SECOND;
    }

    /** Fixo ou sorteado entre o mínimo e o máximo, com precisão de milissegundos (RF-168). */
    long interval() {
        if (settings.get(SettingDefs.JIGGLE_TIMING) == JiggleTiming.FIXED) {
            return settings.get(SettingDefs.JIGGLE_INTERVAL) * SECOND;
        }
        long a = settings.get(SettingDefs.JIGGLE_MIN) * 1000L;
        long b = settings.get(SettingDefs.JIGGLE_MAX) * 1000L;
        long millis = random.nextLong(Math.min(a, b), Math.max(a, b) + 1);
        return millis * 1_000_000L;
    }

    private void schedule(long now) {
        due = now + interval();
    }

    private void drop() {
        steps.clear();
        phase = Phase.IDLE;
    }

    /** Põe os passos na fila, divididos em partes de até {@link #SPAN}, com a mesma soma. */
    private void split(List<Point> planned) {
        for (Point p : planned) {
            int parts = Math.max(1, (Math.max(Math.abs(p.x()), Math.abs(p.y())) + SPAN - 1) / SPAN);
            int doneX = 0;
            int doneY = 0;
            for (int k = 1; k <= parts; k++) {
                int x = (int) Math.round((double) p.x() * k / parts);
                int y = (int) Math.round((double) p.y() * k / parts);
                if (x != doneX || y != doneY) {
                    steps.add(new Point(x - doneX, y - doneY));
                }
                doneX = x;
                doneY = y;
            }
        }
    }
}
