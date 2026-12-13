package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.ArrayList;
import java.util.List;

/**
 * Orientações ao usuário enquanto algo espera a soltura. Cada uma é tirada só por quem a mostrou, e
 * fica à mostra a mais recente das que estão em vigor: uma que termina não leva junto outra que
 * ainda espera.
 *
 * <p>Aceita qualquer thread: {@link Controller#fail} a limpa de onde estiver, e a janela lê o
 * texto. O bloqueio dura só a troca da lista.
 */
final class Hints {
    enum Kind {
        /** Reposicionar o ponteiro espera a soltura dos botões (RF-104). */
        RECENTER("controller.hint.recenter"),
        /** Alternar o controle espera a soltura de tudo (RF-62). */
        TOGGLE("controller.hint.toggle"),
        /** A ida pelo portal não acontece com algo pressionado (RF-33). */
        TO_REMOTE("controller.hint.toRemote"),
        /** A volta pela borda espera a soltura de tudo (RF-58). */
        TO_LOCAL("controller.hint.toLocal");

        private final String key;

        Kind(String key) {
            this.key = key;
        }

        String text() {
            return Texts.get(key);
        }
    }

    /** Em vigor, da mais antiga para a mais recente. */
    private final List<Kind> active = new ArrayList<>();

    private volatile String text = "";

    /** Mostra a orientação. Verdadeiro se ela não estava em vigor. */
    synchronized boolean show(Kind kind) {
        if (active.contains(kind)) {
            return false;
        }
        active.add(kind);
        refresh();
        return true;
    }

    /** Tira a orientação, se estiver em vigor; as outras continuam. */
    synchronized void drop(Kind kind) {
        if (active.remove(kind)) {
            refresh();
        }
    }

    /** Tira todas: o controle mudou de computador ou falhou. */
    synchronized void clear() {
        active.clear();
        text = "";
    }

    /** A orientação à mostra; vazia se não houver. */
    String text() {
        return text;
    }

    private void refresh() {
        text = active.isEmpty() ? "" : active.getLast().text();
    }
}
