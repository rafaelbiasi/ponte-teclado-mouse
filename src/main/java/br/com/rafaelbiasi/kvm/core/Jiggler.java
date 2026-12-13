package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.config.Settings;
import java.util.ArrayDeque;
import java.util.random.RandomGenerator;
import org.jspecify.annotations.Nullable;

/**
 * Quando acontece o movimento automático e quais são os passos de cada um (RF-166 a RF-168). Quem
 * decide se um passo pode ir ao computador remoto agora é o {@link Controller}.
 *
 * <p>Usado pela thread de captura; {@link #on} e {@link #secondsLeft} aceitam qualquer thread.
 */
final class Jiggler {
    private static final long SECOND = 1_000_000_000L;

    private final Settings settings;
    private final RandomGenerator random;

    private volatile boolean on;

    /** Quando começa o próximo movimento. */
    private volatile long due;

    /** Passos ainda por enviar do movimento em curso. */
    private final ArrayDeque<Point> steps = new ArrayDeque<>();

    Jiggler(Settings settings, RandomGenerator random) {
        this.settings = settings;
        this.random = random;
    }

    boolean on() {
        return on;
    }

    void start(long now) {
        on = true;
        steps.clear();
        schedule(now);
    }

    void stop() {
        on = false;
        steps.clear();
    }

    /**
     * O usuário usou o computador remoto: a contagem recomeça, e o movimento em curso é abandonado
     * (RF-168).
     */
    void activity(long now) {
        if (on) {
            steps.clear();
            schedule(now);
        }
    }

    /** O movimento em curso se perde, como numa nova conexão; a contagem continua. */
    void interrupt() {
        steps.clear();
    }

    /** Vale o intervalo configurado agora, contado a partir deste momento. */
    void settingsChanged(long now) {
        if (on && steps.isEmpty()) {
            schedule(now);
        }
    }

    /**
     * O passo a enviar agora, ou nulo. O intervalo até o próximo movimento conta a partir do começo
     * deste.
     */
    @Nullable Point next(long now) {
        if (!on) {
            return null;
        }
        if (steps.isEmpty()) {
            if (now - due < 0) {
                return null;
            }
            steps.addAll(
                    settings.get(Settings.JIGGLE_PATTERN)
                            .steps(
                                    settings.get(Settings.JIGGLE_CUSTOM),
                                    settings.get(Settings.SIDE)));
            schedule(now);
        }
        return steps.poll();
    }

    /** Segundos até o próximo movimento, arredondados para cima; 0 se já for a hora. */
    long secondsLeft(long now) {
        long left = due - now;
        return left <= 0 ? 0 : (left + SECOND - 1) / SECOND;
    }

    /** Fixo ou sorteado entre o mínimo e o máximo, com precisão de milissegundos (RF-168). */
    long interval() {
        if (settings.get(Settings.JIGGLE_TIMING) == Settings.JiggleTiming.FIXED) {
            return settings.get(Settings.JIGGLE_INTERVAL) * SECOND;
        }
        long a = settings.get(Settings.JIGGLE_MIN) * 1000L;
        long b = settings.get(Settings.JIGGLE_MAX) * 1000L;
        long millis = random.nextLong(Math.min(a, b), Math.max(a, b) + 1);
        return millis * 1_000_000L;
    }

    private void schedule(long now) {
        due = now + interval();
    }
}
