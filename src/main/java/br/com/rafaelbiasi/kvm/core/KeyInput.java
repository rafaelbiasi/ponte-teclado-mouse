package br.com.rafaelbiasi.kvm.core;

/** Evento de teclado já normalizado pela camada do Windows. */
public record KeyInput(int vk, int scan, boolean extended, boolean down) {
    /** Código virtual usado por programas que enviam um caractere em vez de uma tecla. */
    public static final int VK_PACKET = 0xE7;

    /**
     * Ctrl do AltGr e Shift do teclado numérico, criados pelo próprio Windows: não são teclas
     * físicas.
     */
    public boolean synthetic() {
        return vk != VK_PACKET && (scan & 0x200) != 0;
    }

    int id() {
        return scan == 0 ? vk | 0x10000 : scan & 0xFF | (extended ? 0x100 : 0);
    }
}
