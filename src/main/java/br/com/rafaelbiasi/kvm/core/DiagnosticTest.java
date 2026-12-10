package br.com.rafaelbiasi.kvm.core;

/** Testes da seção 7, na ordem do documento. */
public enum DiagnosticTest {
    TOP_LEFT("Canto superior esquerdo"),
    TOP_RIGHT("Canto superior direito"),
    BOTTOM_LEFT("Canto inferior esquerdo"),
    BOTTOM_RIGHT("Canto inferior direito"),
    LAST_ROW("Centro horizontal, última linha"),
    BEYOND_LAST_ROW("Centro horizontal, uma linha além do limite"),
    KEY_A("Tecla A"),
    LEFT_BUTTON("Botão esquerdo"),
    RIGHT_BUTTON("Botão direito"),
    MIDDLE_BUTTON("Botão central"),
    WHEEL("Roda, um passo para cima"),
    RELEASE_ALL("Liberar tudo"),
    HYBRID_ABSOLUTE("Híbrido 1: posição absoluta"),
    HYBRID_RELATIVE("Híbrido 2: deslocamento relativo"),
    HYBRID_RETURN("Híbrido 3: posição absoluta novamente"),
    TOUR("Percorrer telas");

    private final String label;

    DiagnosticTest(String label) {
        this.label = label;
    }

    @Override
    public String toString() {
        return (ordinal() + 1) + ". " + label;
    }
}
