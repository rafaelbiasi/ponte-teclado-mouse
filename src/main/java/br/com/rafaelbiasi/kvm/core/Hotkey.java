package br.com.rafaelbiasi.kvm.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Atalho formado por modificadoras, de qualquer lado, e uma tecla final (RF-65). */
public record Hotkey(int modifiers, int vk) {
    public static final int CTRL = 1;
    public static final int SHIFT = 2;
    public static final int ALT = 4;
    public static final int WIN = 8;
    public static final Hotkey NONE = new Hotkey(0, 0);

    /** Teclas aceitas como final de um atalho. */
    public static final Map<Integer, String> KEYS = new LinkedHashMap<>();

    static {
        for (int i = 1; i <= 12; i++) {
            KEYS.put(0x6F + i, "F" + i);
        }
        for (char c = 'A'; c <= 'Z'; c++) {
            KEYS.put((int) c, String.valueOf(c));
        }
        for (char c = '0'; c <= '9'; c++) {
            KEYS.put((int) c, String.valueOf(c));
        }
        Object[] others = {
            0x1B,
            "Esc",
            0x09,
            "Tab",
            0x20,
            "Espaço",
            0x0D,
            "Enter",
            0x08,
            "Backspace",
            0x2D,
            "Insert",
            0x2E,
            "Delete",
            0x24,
            "Home",
            0x23,
            "End",
            0x21,
            "PageUp",
            0x22,
            "PageDown",
            0x25,
            "SetaEsquerda",
            0x26,
            "SetaAcima",
            0x27,
            "SetaDireita",
            0x28,
            "SetaAbaixo",
            0x2C,
            "PrintScreen",
            0x91,
            "ScrollLock",
            0x13,
            "Pause"
        };
        for (int i = 0; i < others.length; i += 2) {
            KEYS.put((Integer) others[i], (String) others[i + 1]);
        }
    }

    public boolean none() {
        return vk == 0;
    }

    /** Modificadoras de um atalho a partir dos bits do adaptador (esquerdas e direitas). */
    public static int fromHid(int hid) {
        return (hid | hid >>> 4) & 0x0F;
    }

    /** Motivo pelo qual a combinação não pode ser usada, ou {@code null}. */
    public String problem() {
        if (none()) {
            return null;
        }
        if (modifiers == 0 || !KEYS.containsKey(vk)) {
            return "O atalho deve combinar ao menos uma modificadora e uma tecla.";
        }
        boolean ctrlAlt = (modifiers & (CTRL | ALT)) == (CTRL | ALT);
        boolean reserved =
                (modifiers & WIN) != 0
                        || vk == 0x2E && ctrlAlt
                        || vk == 0x09 && (modifiers & ALT) != 0
                        || vk == 0x1B && modifiers != (CTRL | ALT | SHIFT)
                        || vk == 0x20 && modifiers == ALT
                        || vk == 0x73 && modifiers == ALT
                        || vk == 0x2C && (modifiers & ALT) != 0;
        return reserved ? "A combinação " + this + " é reservada pelo Windows." : null;
    }

    public static Hotkey parse(String text) {
        if (text.isBlank() || text.equalsIgnoreCase("nenhum")) {
            return NONE;
        }
        int modifiers = 0;
        int vk = 0;
        for (String part : text.split("\\+")) {
            String p = part.trim();
            switch (p.toLowerCase()) {
                case "ctrl" -> modifiers |= CTRL;
                case "shift" -> modifiers |= SHIFT;
                case "alt" -> modifiers |= ALT;
                case "windows", "win" -> modifiers |= WIN;
                default -> {
                    int found =
                            KEYS.entrySet().stream()
                                    .filter(e -> e.getValue().equalsIgnoreCase(p))
                                    .map(Map.Entry::getKey)
                                    .findFirst()
                                    .orElseThrow(() ->
                                            new IllegalArgumentException(
                                                    "Tecla de atalho desconhecida: " + p));
                    if (vk != 0) {
                        throw new IllegalArgumentException(
                                "O atalho deve ter uma única tecla final.");
                    }
                    vk = found;
                }
            }
        }
        Hotkey h = new Hotkey(modifiers, vk);
        String problem = vk == 0 ? "O atalho precisa de uma tecla final." : h.problem();
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        return h;
    }

    @Override
    public String toString() {
        if (none()) {
            return "Nenhum";
        }
        List<String> parts = new ArrayList<>();
        if ((modifiers & CTRL) != 0) parts.add("Ctrl");
        if ((modifiers & ALT) != 0) parts.add("Alt");
        if ((modifiers & SHIFT) != 0) parts.add("Shift");
        if ((modifiers & WIN) != 0) parts.add("Windows");
        parts.add(KEYS.getOrDefault(vk, "?"));
        return String.join(" + ", parts);
    }
}
