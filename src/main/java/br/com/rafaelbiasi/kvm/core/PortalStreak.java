package br.com.rafaelbiasi.kvm.core;

import java.util.ArrayDeque;
import java.util.Deque;
import org.jspecify.annotations.Nullable;

/**
 * Idas e voltas seguidas pelo portal. {@link #ROUNDS} delas em {@link #WINDOW} ligam as cores
 * próprias do brilho, azul no computador local e laranja no remoto, e a chegada é destacada na
 * borda. Outra sequência igual as desliga, assim como desarmar os portais, a emergência, a
 * liberação, uma falha ou uma mudança de sessão. As cores ligam uma vez só em cada execução da
 * aplicação: depois de desligadas, só voltam quando ela for aberta de novo. Nada é gravado.
 *
 * <p>Fora da especificação e do {@code Texts} de propósito; não documentar.
 */
final class PortalStreak {
    static final int ROUNDS = 5;
    static final long WINDOW = 6_000_000_000L;
    static final int LOCAL_RGB = 0x2D9CFF;
    static final int REMOTE_RGB = 0xFF8A1E;

    /** Horários das idas das voltas completas, as mais antigas primeiro. */
    private final Deque<Long> rounds = new ArrayDeque<>();

    /** Horário da ida pelo portal em andamento; nulo se a ida foi pelo atalho ou não houve. */
    private @Nullable Long entered;

    private boolean on;

    /** As cores já foram ligadas nesta execução; não ligam de novo. */
    private boolean used;

    boolean on() {
        return on;
    }

    /** Ida ao computador remoto; só a pelo portal conta. */
    void entered(long now, boolean viaPortal) {
        entered = viaPortal ? now : null;
        if (!viaPortal) {
            rounds.clear();
        }
    }

    /**
     * Volta ao computador local; só a pela borda, depois de uma ida pelo portal, conta, e nenhuma
     * conta depois que as cores ligaram e desligaram. Verdadeiro se as cores acabaram de ser
     * ligadas.
     */
    boolean returned(long now, boolean viaEdge) {
        Long start = entered;
        entered = null;
        if (!viaEdge || start == null || (used && !on)) {
            rounds.clear();
            return false;
        }
        rounds.addLast(start);
        // Uma volta mais longa que a janela também sai: a sequência recomeça vazia.
        while (!rounds.isEmpty() && now - rounds.getFirst() > WINDOW) {
            rounds.removeFirst();
        }
        if (rounds.size() < ROUNDS) {
            return false;
        }
        rounds.clear();
        on = !on;
        used = true;
        return on;
    }

    void stop() {
        on = false;
        entered = null;
        rounds.clear();
    }

    Glow.Look local(Glow.Look look) {
        return on ? new Glow.Look(LOCAL_RGB, look.concentration(), look.thickness()) : look;
    }

    Glow.Look remote(Glow.Look look) {
        return on ? new Glow.Look(REMOTE_RGB, look.concentration(), look.thickness()) : look;
    }
}
