package br.com.rafaelbiasi.kvm.core;

/**
 * Botões e rodas do mouse durante o controle do computador remoto: os botões pressionados e o que
 * sobra das rodas entre um evento e outro. Usada só na thread de captura.
 */
final class RemoteMouse {
    /** Um passo físico da roda, como o Windows o informa. */
    static final int STEP = 120;

    private int buttons;
    private int wheelRest;
    private int horizontalRest;

    /** Registra o botão; falso se ele já estava assim, e nada deve ser enviado. */
    boolean button(int mask, boolean down) {
        int before = buttons;
        buttons = down ? before | mask : before & ~mask;
        return buttons != before;
    }

    boolean idle() {
        return buttons == 0;
    }

    /** Devolve os botões pressionados e os esquece, ao devolver o controle. */
    int release() {
        int held = buttons;
        buttons = 0;
        return held;
    }

    /** Passos inteiros da roda vertical; o resto fica para o próximo evento. */
    int wheel(int delta) {
        wheelRest += delta;
        int steps = wheelRest / STEP;
        wheelRest %= STEP;
        return steps;
    }

    /** Passos inteiros da roda horizontal; o resto fica para o próximo evento. */
    int horizontal(int delta) {
        horizontalRest += delta;
        int steps = horizontalRest / STEP;
        horizontalRest %= STEP;
        return steps;
    }

    /** Uma nova ida ao computador remoto começa sem os restos da anterior. */
    void resetWheels() {
        wheelRest = 0;
        horizontalRest = 0;
    }
}
