package br.com.rafaelbiasi.kvm.core;

/** Monitor local, em pixels físicos (RF-70). */
public record Monitor(String id, Box box) {
    /** Nome curto, sem o prefixo do Windows. */
    public String name() {
        return id.replace("\\\\.\\", "");
    }

    @Override
    public String toString() {
        return name()
                + ": posição ("
                + box.x()
                + ", "
                + box.y()
                + "), "
                + box.w()
                + " × "
                + box.h();
    }
}
