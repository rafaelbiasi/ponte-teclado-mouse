package br.com.rafaelbiasi.kvm.core;

/** Testes da seção 7, na ordem do documento. */
public enum DiagnosticTest implements Labeled {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    LAST_ROW,
    BEYOND_LAST_ROW,
    KEY_A,
    LEFT_BUTTON,
    RIGHT_BUTTON,
    MIDDLE_BUTTON,
    WHEEL,
    RELEASE_ALL,
    HYBRID_ABSOLUTE,
    HYBRID_RELATIVE,
    HYBRID_RETURN,
    TOUR;

    /** Número e nome, no idioma em uso. */
    @Override
    public String toString() {
        return (ordinal() + 1) + ". " + label();
    }
}
