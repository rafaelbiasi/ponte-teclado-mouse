package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Atalho formado por modificadoras, de qualquer lado, e uma tecla final (RF-65). */
public record Hotkey(int modifiers, int vk) {
    public static final int CTRL = 1;
    public static final int SHIFT = 2;
    public static final int ALT = 4;
    public static final int WIN = 8;
    public static final Hotkey NONE = new Hotkey(0, 0);

    /**
     * Teclas aceitas como final de um atalho, com o nome gravado nas configurações. Os nomes em
     * português são mostrados no idioma em uso por {@link #keyLabel}.
     */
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
    public @Nullable String problem() {
        if (none()) {
            return null;
        }
        if (modifiers == 0 || !KEYS.containsKey(vk)) {
            return Texts.get("hotkey.incomplete");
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
        return reserved ? Texts.get("hotkey.reserved", label()) : null;
    }

    public static Hotkey parse(String text) {
        if (text.isBlank() || text.equalsIgnoreCase("nenhum")) {
            return NONE;
        }
        int modifiers = 0;
        int vk = 0;
        for (String part : text.split("\\+")) {
            String p = part.trim();
            switch (p.toLowerCase(Locale.ROOT)) { // em turco, "SHIFT" viraria "shıft"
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
                                                    Texts.get("hotkey.unknown", p)));
                    if (vk != 0) {
                        throw new IllegalArgumentException(Texts.get("hotkey.twoKeys"));
                    }
                    vk = found;
                }
            }
        }
        Hotkey h = new Hotkey(modifiers, vk);
        String problem = vk == 0 ? Texts.get("hotkey.noKey") : h.problem();
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        return h;
    }

    /** Forma gravada nas configurações, igual em todos os idiomas. */
    @Override
    public String toString() {
        return none() ? "Nenhum" : text(KEYS.getOrDefault(vk, "?"));
    }

    /** Forma mostrada na interface, no idioma em uso (RF-149). */
    public String label() {
        return none() ? Texts.get("hotkey.none") : text(keyLabel(vk));
    }

    private String text(String key) {
        List<String> parts = new ArrayList<>();
        if ((modifiers & CTRL) != 0) parts.add("Ctrl");
        if ((modifiers & ALT) != 0) parts.add("Alt");
        if ((modifiers & SHIFT) != 0) parts.add("Shift");
        if ((modifiers & WIN) != 0) parts.add("Windows");
        parts.add(key);
        return String.join(" + ", parts);
    }

    /** Nome da tecla na interface: o texto {@code key.<nome>}, se houver, ou o próprio nome. */
    public static String keyLabel(int vk) {
        String name = KEYS.getOrDefault(vk, "?");
        return Texts.has("key." + name) ? Texts.get("key." + name) : name;
    }
}
