package br.com.rafaelbiasi.kvm.core;

/** Tratamento das fontes de posição, como a Área de Trabalho Remota (RF-52). */
public enum MotionMode implements Labeled {
    AUTO("Automático"),
    DISPLACEMENT("Deslocamento"),
    PROPORTIONAL("Proporcional");

    private final String label;

    MotionMode(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
