package br.com.rafaelbiasi.kvm.core;

public enum ControlState implements Labeled {
    DISCONNECTED("Desconectado"),
    LOCAL("Local"),
    REMOTE("Remoto"),
    FAILED("Falha");

    private final String label;

    ControlState(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
