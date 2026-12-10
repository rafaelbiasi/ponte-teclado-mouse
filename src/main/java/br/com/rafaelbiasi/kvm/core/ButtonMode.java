package br.com.rafaelbiasi.kvm.core;

/** Tipo de mensagem usado para os botões do mouse (Anexo A.8). */
public enum ButtonMode implements Labeled {
    AUTO("Automático"),
    ABSOLUTE("Absoluto"),
    RELATIVE("Relativo");

    private final String label;

    ButtonMode(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
