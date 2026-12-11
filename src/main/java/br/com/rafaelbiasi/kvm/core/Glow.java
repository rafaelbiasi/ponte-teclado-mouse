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

    public Glow {
        strips = List.copyOf(strips);
    }

    /** Intensidade proporcional à proximidade da borda; zero fora da distância do brilho. */
    public static double strength(int distance, int reach) {
        return distance < 0 || distance >= reach ? 0 : 1 - distance / (double) reach;
    }
}
