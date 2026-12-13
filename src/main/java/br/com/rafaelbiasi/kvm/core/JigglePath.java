package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.ArrayList;
import java.util.List;

/**
 * Movimento personalizado do movimento automático (RF-167): deslocamentos sucessivos, em pixels do
 * computador remoto, como {@code 10,0; 0,10}. Ao ser usado, o caminho é fechado, para que o
 * ponteiro volte ao ponto de partida e não vá se deslocando a cada movimento.
 */
public record JigglePath(List<Point> steps) {
    /** Passos no máximo, sem contar o que fecha o caminho. */
    public static final int MAX_STEPS = 128;

    /** Maior deslocamento de um passo, em cada eixo. */
    public static final int MAX_STEP = 10_000;

    public JigglePath {
        steps = List.copyOf(steps);
    }

    /**
     * Pares {@code x,y} separados por ponto e vírgula ou quebra de linha. Lança {@link
     * IllegalArgumentException} com a explicação.
     */
    public static JigglePath parse(String text) {
        List<Point> steps = new ArrayList<>();
        for (String pair : text.split("[;\\n]+")) {
            if (pair.isBlank()) {
                continue;
            }
            String[] parts = pair.trim().split("\\s*,\\s*");
            try {
                if (parts.length != 2) {
                    throw new NumberFormatException();
                }
                int x = Integer.parseInt(parts[0].trim());
                int y = Integer.parseInt(parts[1].trim());
                if (Math.abs(x) > MAX_STEP || Math.abs(y) > MAX_STEP) {
                    throw new NumberFormatException();
                }
                if (x != 0 || y != 0) {
                    steps.add(new Point(x, y));
                }
            } catch (NumberFormatException e) {
                throw invalid();
            }
        }
        if (steps.isEmpty() || steps.size() > MAX_STEPS) {
            throw invalid();
        }
        return new JigglePath(steps);
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException(
                Texts.get("setting.movimento.personalizado.invalid", MAX_STEPS, MAX_STEP));
    }

    public String format() {
        return String.join("; ", steps.stream().map(p -> p.x() + "," + p.y()).toList());
    }

    /** Os passos e, se for preciso, o que leva de volta ao ponto de partida. */
    public List<Point> closed() {
        int x = 0;
        int y = 0;
        for (Point p : steps) {
            x += p.x();
            y += p.y();
        }
        if (x == 0 && y == 0) {
            return steps;
        }
        List<Point> out = new ArrayList<>(steps);
        out.add(new Point(-x, -y));
        return List.copyOf(out);
    }
}
