package br.com.rafaelbiasi.kvm.core;

import java.util.List;

/**
 * Mensagem para o computador remoto, ainda independente dos bytes do adaptador. {@code motion}
 * marca movimentos contínuos, que podem ser reunidos na fila de envio (RF-41).
 */
public sealed interface Report {

    /** Estado completo do teclado: modificadoras (bits do Anexo A.3) e até 6 teclas. */
    record Keyboard(int modifiers, List<Integer> keys) implements Report {
        public static final Keyboard NEUTRAL = new Keyboard(0, List.of());
    }

    /** Estado completo das teclas multimídia: 24 bits, do 1º ao 3º byte do Anexo A.6. */
    record Media(int bits) implements Report {
        public static final Media NEUTRAL = new Media(0);
    }

    /** Posição de 0 a 4095 em cada eixo. */
    record Absolute(int x, int y, int buttons, int wheel, boolean motion) implements Report {}

    /** Deslocamento de qualquer tamanho; o envio o divide nos limites do adaptador. */
    record Relative(int dx, int dy, int buttons, int wheel, boolean motion) implements Report {}
}
