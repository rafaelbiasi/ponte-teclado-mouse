package br.com.rafaelbiasi.kvm.core;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * Teclas e botões retidos até a soltura: pressionados durante uma passagem de controle ou um
 * atalho, já não pertencem a nenhum dos computadores, e o que vier deles até a soltura não chega a
 * nenhum (RF-69). Os horários vêm de quem chama, em nanossegundos.
 *
 * <p>Usado só pela thread de captura.
 */
final class Drain {
    private static final long MILLI = 1_000_000L;

    /** Maior intervalo entre repetições de uma tecla mantida; acima disso, é um novo toque. */
    static final long REPEAT_LIMIT = 1_100 * MILLI;

    /** Tecla retida sem notícia há mais tempo que isso é esquecida: a soltura se perdeu. */
    static final long LIMIT = 10_000 * MILLI;

    /** O que fazer com uma tecla, segundo a retenção. */
    enum Key {
        /** Não está retida: segue as regras de sempre. */
        FREE,
        /** Repetição da tecla mantida: retida. */
        REPEATED,
        /** Soltura da tecla retida: retida, e a tecla deixa de ser. */
        RELEASED
    }

    /** Tecla e horário do último evento dela. */
    private final Map<Integer, Long> keys = new HashMap<>();

    private int buttons;

    /** Retém as teclas e os botões ainda pressionados ao fim do controle do computador remoto. */
    void hold(Collection<Integer> keyIds, int buttonMask, long now) {
        keyIds.forEach(id -> keys.putIfAbsent(id, now));
        buttons |= buttonMask;
    }

    /** Retém a tecla de um atalho até a soltura. */
    void holdKey(int id, long now) {
        keys.put(id, now);
    }

    Key key(int id, boolean down, long now) {
        Long last = keys.get(id);
        if (last == null) {
            return Key.FREE;
        }
        if (!down) {
            keys.remove(id);
            return Key.RELEASED;
        }
        if (now - last < REPEAT_LIMIT) {
            keys.put(id, now);
            return Key.REPEATED;
        }
        keys.remove(id); // a soltura se perdeu: este é um novo toque
        return Key.FREE;
    }

    /**
     * Deixa de reter os botões de {@code mask}, pressionados ou soltos. Verdadeiro se algum deles
     * estava retido.
     */
    boolean button(int mask) {
        if ((buttons & mask) == 0) {
            return false;
        }
        buttons &= ~mask;
        return true;
    }

    boolean empty() {
        return keys.isEmpty() && buttons == 0;
    }

    /** Esquece as teclas sem notícia há mais de {@link #LIMIT}. */
    void expire(long now) {
        keys.values().removeIf(t -> now - t > LIMIT);
    }

    /** Esquece tudo; no computador local, vale o que o sistema informa (RF-69). */
    void forget() {
        keys.clear();
        buttons = 0;
    }
}
