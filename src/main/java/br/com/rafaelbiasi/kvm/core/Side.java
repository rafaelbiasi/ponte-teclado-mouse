package br.com.rafaelbiasi.kvm.core;

/**
 * Lado do computador remoto em relação aos monitores locais (RF-22). O vetor aponta do local para o
 * remoto.
 */
public enum Side implements Labeled {
    LEFT("Esquerda", -1, 0),
    RIGHT("Direita", 1, 0),
    UP("Acima", 0, -1),
    DOWN("Abaixo", 0, 1);

    private final String label;
    public final int dx;
    public final int dy;

    Side(String label, int dx, int dy) {
        this.label = label;
        this.dx = dx;
        this.dy = dy;
    }

    @Override
    public String label() {
        return label;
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
