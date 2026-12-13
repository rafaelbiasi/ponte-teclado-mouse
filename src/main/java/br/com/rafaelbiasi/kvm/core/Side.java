package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Labeled;

/**
 * Lado do computador remoto em relação aos monitores locais (RF-22). O vetor aponta do local para o
 * remoto.
 */
public enum Side implements Labeled {
    LEFT(-1, 0),
    RIGHT(1, 0),
    UP(0, -1),
    DOWN(0, 1);
    public final int dx;
    public final int dy;

    Side(int dx, int dy) {
        this.dx = dx;
        this.dy = dy;
    }

    public boolean horizontal() {
        return dx != 0;
    }

    public Side opposite() {
        return switch (this) {
            case LEFT -> RIGHT;
            case RIGHT -> LEFT;
            case UP -> DOWN;
            case DOWN -> UP;
        };
    }

    /** Componente de um deslocamento nesta direção; positivo significa "em direção a". */
    public int along(int x, int y) {
        return x * dx + y * dy;
    }
}
