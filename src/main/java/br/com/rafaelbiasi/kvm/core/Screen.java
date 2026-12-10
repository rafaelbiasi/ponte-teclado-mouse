package br.com.rafaelbiasi.kvm.core;

/** Tela do computador remoto. {@code pixelsPerUnit} é a relação obtida na calibração (RF-102). */
public record Screen(Box box, boolean primary, double pixelsPerUnit) {
    public Screen withBox(Box b) {
        return new Screen(b, primary, pixelsPerUnit);
    }

    public Screen withPrimary(boolean p) {
        return new Screen(box, p, pixelsPerUnit);
    }

    public Screen withPixelsPerUnit(double ppu) {
        return new Screen(box, primary, ppu);
    }
}
