package br.com.rafaelbiasi.kvm.core;

import java.util.List;

/**
 * Brilho na borda por onde o ponteiro vai passar ao outro computador (RF-150), em pixels físicos do
 * computador em que aparece. Mais forte em {@code spot}, a coordenada do ponto de passagem no eixo
 * paralelo à borda, e tanto mais intenso quanto mais perto o ponteiro estiver da borda.
 *
 * @param side lado para onde a borda está voltada, isto é, o do outro computador
 * @param strips trechos da borda que brilham
 * @param strength intensidade, de 0 (exclusive) a 1
 */
public record Glow(Side side, List<Strip> strips, int spot, double strength) {
    /** Degraus de intensidade: menos atualizações, sem diferença visível (RF-150). */
    public static final int STEPS = 32;

    /** Maior distância do brilho, em pixels (RF-152). */
    public static final int MAX_REACH = 1000;

    /**
     * Trecho [from, to) da borda, no eixo paralelo a ela. {@code line} é a coordenada da última
     * coluna ou linha de pixels da tela, no eixo perpendicular.
     */
    public record Strip(int line, int from, int to) {
        /** Trecho de toda a borda de um retângulo. */
        public static Strip of(Box box, Side side) {
            int start = box.alongStart(side);
            return new Strip(line(box, side), start, start + box.alongLength(side));
        }

        /** Parte [from, to) da borda de um retângulo. */
        public static Strip of(Box box, Side side, int from, int to) {
            return new Strip(line(box, side), from, to);
        }

        private static int line(Box box, Side side) {
            return switch (side) {
                case LEFT -> box.x();
                case RIGHT -> box.right() - 1;
                case UP -> box.y();
                case DOWN -> box.bottom() - 1;
            };
        }
    }

    /**
     * Aparência do brilho (RF-152): a cor, em {@code 0xRRGGBB}, a concentração em volta do ponto de
     * passagem, de 0 (difuso, toda a borda acesa) a 100 (só em volta do ponto), e a espessura, em
     * pixels a partir da borda.
     */
    public record Look(int rgb, int concentration, int thickness) {
        public static final int MIN_THICKNESS = 2;
        public static final int MAX_THICKNESS = 200;

        static final double DIFFUSE_RADIUS = 480;
        static final double CONCENTRATED_RADIUS = 32;
        static final double DIFFUSE_BASE = 0.3;

        /**
         * Alcance do ponto mais forte, ao longo da borda, em pixels; menor quanto mais concentrado.
         */
        public double radius() {
            return DIFFUSE_RADIUS
                    * Math.pow(CONCENTRATED_RADIUS / DIFFUSE_RADIUS, concentration / 100.0);
        }

        /**
         * Opacidade do restante da borda, longe do ponto, com o ponteiro encostado nela; nenhuma
         * com a concentração máxima.
         */
        public double base() {
            return DIFFUSE_BASE * (1 - concentration / 100.0);
        }
    }

    public Glow {
        strips = List.copyOf(strips);
    }

    /** Intensidade proporcional à proximidade da borda; zero fora da distância do brilho. */
    public static double strength(int distance, int reach) {
        return distance < 0 || distance >= reach ? 0 : 1 - distance / (double) reach;
    }

    /** {@link #strength} em {@link #STEPS} degraus, arredondada para cima. */
    public static double stepped(int distance, int reach) {
        return Math.ceil(strength(distance, reach) * STEPS) / STEPS;
    }
}
