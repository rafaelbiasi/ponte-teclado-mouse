package br.com.rafaelbiasi.kvm.core;

import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Conversão da tecla física (scan code do conjunto 1) para os códigos do computador remoto (Anexos
 * A.5 e A.6).
 */
public final class KeyMap {
    /** Códigos de Num, Caps e Scroll Lock, na ordem dos bits das luzes do teclado. */
    static final int[] LOCKS = {0x53, 0x39, 0x47};

    public enum Kind {
        MODIFIER,
        KEY,
        MEDIA
    }

    /** {@code code}: bit da modificadora, código HID da tecla ou bit multimídia. */
    public record Target(Kind kind, int code) {}

    public static final int MEDIA_BACK = 1 << 12;
    public static final int MEDIA_FORWARD = 1 << 13;

    private static final Map<Integer, Integer> USAGES = new HashMap<>();
    private static final Map<Integer, Integer> MEDIA =
            Map.ofEntries(
                    Map.entry(0xAF, 1), // aumentar volume
                    Map.entry(0xAE, 1 << 1), // diminuir volume
                    Map.entry(0xAD, 1 << 2), // mudo
                    Map.entry(0xB3, 1 << 3), // reproduzir/pausar
                    Map.entry(0xB0, 1 << 4), // próxima faixa
                    Map.entry(0xB1, 1 << 5), // faixa anterior
                    Map.entry(0xB2, 1 << 6), // parar reprodução
                    Map.entry(0xB4, 1 << 8), // e-mail
                    Map.entry(0xAA, 1 << 9), // pesquisar
                    Map.entry(0xAB, 1 << 10), // favoritos
                    Map.entry(0xAC, 1 << 11), // página inicial
                    Map.entry(0xA6, MEDIA_BACK),
                    Map.entry(0xA7, MEDIA_FORWARD),
                    Map.entry(0xA9, 1 << 14), // parar navegação
                    Map.entry(0xA8, 1 << 15), // atualizar
                    Map.entry(0xB5, 1 << 16), // reprodutor
                    Map.entry(0xB7, 1 << 18), // calculadora
                    Map.entry(0xB6, 1 << 20)); // meu computador

    static {
        int[] letters = {
            0x1E, 0x30, 0x2E, 0x20, 0x12, 0x21, 0x22, 0x23, 0x17, 0x24, 0x25, 0x26, 0x32, 0x31,
            0x18, 0x19, 0x10, 0x13, 0x1F, 0x14, 0x16, 0x2F, 0x11, 0x2D, 0x15, 0x2C
        };
        for (int i = 0; i < letters.length; i++) {
            USAGES.put(letters[i], 0x04 + i);
        }
        for (int i = 0; i < 10; i++) {
            USAGES.put(0x02 + i, 0x1E + i); // 1 a 9 e 0
            USAGES.put(0x3B + i, 0x3A + i); // F1 a F10
        }
        // Pares {scan, código HID}; 0x100 indica tecla estendida.
        int[][] others = {
            {0x1C, 0x28},
            {0x01, 0x29},
            {0x0E, 0x2A},
            {0x0F, 0x2B},
            {0x39, 0x2C},
            {0x0C, 0x2D},
            {0x0D, 0x2E},
            {0x1A, 0x2F},
            {0x1B, 0x30},
            {0x2B, 0x31},
            {0x27, 0x33},
            {0x28, 0x34},
            {0x29, 0x35},
            {0x33, 0x36},
            {0x34, 0x37},
            {0x35, 0x38},
            {0x3A, 0x39},
            {0x57, 0x44},
            {0x58, 0x45},
            {0x137, 0x46},
            {0x54, 0x46},
            {0x46, 0x47},
            {0x146, 0x48},
            {0x152, 0x49},
            {0x147, 0x4A},
            {0x149, 0x4B},
            {0x153, 0x4C},
            {0x14F, 0x4D},
            {0x151, 0x4E},
            {0x14D, 0x4F},
            {0x14B, 0x50},
            {0x150, 0x51},
            {0x148, 0x52},
            {0x145, 0x53},
            {0x135, 0x54},
            {0x37, 0x55},
            {0x4A, 0x56},
            {0x4E, 0x57},
            {0x11C, 0x58},
            {0x4F, 0x59},
            {0x50, 0x5A},
            {0x51, 0x5B},
            {0x4B, 0x5C},
            {0x4C, 0x5D},
            {0x4D, 0x5E},
            {0x47, 0x5F},
            {0x48, 0x60},
            {0x49, 0x61},
            {0x52, 0x62},
            {0x53, 0x63},
            {0x56, 0x64},
            {0x15D, 0x65},
            {0x7E, 0x85},
            {0x73, 0x87}, // ABNT2: ponto do teclado numérico e "/ ?"
            {0x1D, 0xE0},
            {0x2A, 0xE1},
            {0x38, 0xE2},
            {0x15B, 0xE3},
            {0x11D, 0xE4},
            {0x36, 0xE5},
            {0x136, 0xE5},
            {0x138, 0xE6},
            {0x15C, 0xE7}
        };
        for (int[] p : others) {
            USAGES.put(p[0], p[1]);
        }
    }

    private KeyMap() {}

    /** {@code null} se a tecla não tiver correspondência. */
    public static @Nullable Target lookup(int vk, int scan, boolean extended) {
        Integer media = MEDIA.get(vk);
        if (media != null) {
            return new Target(Kind.MEDIA, media);
        }
        int usage =
                switch (vk) {
                    case 0x13 -> 0x48; // Pause compartilha o scan code com Num Lock
                    case 0x90 -> 0x53;
                    case 0x2C -> 0x46;
                    default -> USAGES.getOrDefault(scan & 0xFF | (extended ? 0x100 : 0), 0);
                };
        if (usage == 0) {
            return null;
        }
        return usage >= 0xE0
                ? new Target(Kind.MODIFIER, 1 << usage - 0xE0)
                : new Target(Kind.KEY, usage);
    }
}
