package br.com.rafaelbiasi.kvm.core;

import java.util.List;

/** O que as regras precisam do computador local. Permite testá-las sem Windows (RQ-05). */
public interface LocalDesktop {
    /** Combinação de teclas que produz parte de um caractere: modificadoras HID e código HID. */
    record Stroke(int modifiers, int usage) {}

    Point cursor();

    void moveCursor(Point p);

    void hideCursor();

    /** Pode ser chamado de qualquer thread. */
    void showCursor();

    /** Alguma tecla ou botão pressionado, segundo o próprio sistema. */
    boolean anythingPressed();

    /** Modificadoras pressionadas, com os bits de {@link Hotkey}. */
    int modifiersDown();

    /** Travas ligadas no computador local. Bits 0 a 2: Num, Caps e Scroll Lock. */
    int locks();

    /** Inverte as travas indicadas, com os mesmos bits. */
    void toggleLocks(int bits);

    /**
     * Liga ou desliga o recebimento de movimentos enquanto o computador remoto está no controle.
     */
    void captureMotion(boolean on);

    /** Evita que o sistema interprete as modificadoras de um atalho como um toque isolado. */
    void maskModifiers();

    /** Teclas que produzem o caractere no layout local; vazio se não houver. */
    List<Stroke> strokesFor(char c);

    /** A sessão está visível, sem tela de bloqueio ou área de trabalho segura. */
    boolean sessionAvailable();

    /** Motivo pelo qual o Windows deixou de entregar as entradas à aplicação, ou {@code null}. */
    String captureProblem();

    long nanoTime();
}
