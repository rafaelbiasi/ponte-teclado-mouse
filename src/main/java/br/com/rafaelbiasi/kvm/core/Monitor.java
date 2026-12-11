package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Texts;

/** Monitor local, em pixels físicos (RF-70). */
public record Monitor(String id, Box box) {
    /** Nome curto, sem o prefixo do Windows. */
    public String name() {
        return id.replace("\\\\.\\", "");
    }

    /** Nome para a interface, como "Monitor 1" no lugar de "DISPLAY1". */
    public String shortName() {
        String name = name();
        return name.startsWith("DISPLAY")
                ? Texts.get("monitor.short", name.substring("DISPLAY".length()))
                : name;
    }

    @Override
    public String toString() {
        return Texts.get("monitor.describe", name(), box.x(), box.y(), box.w(), box.h());
    }
}
