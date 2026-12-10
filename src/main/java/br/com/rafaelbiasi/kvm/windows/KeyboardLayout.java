package br.com.rafaelbiasi.kvm.windows;

import br.com.rafaelbiasi.kvm.core.KeyMap;
import br.com.rafaelbiasi.kvm.core.LocalDesktop.Stroke;
import com.sun.jna.Pointer;
import java.text.Normalizer;
import java.util.List;
import java.util.Map;

/** Teclas que produzem um caractere no layout do computador local (RF-55). */
final class KeyboardLayout {
    private static final int VK_TO_SCAN_EX = 4;
    private static final Stroke SPACE = new Stroke(0, 0x2C);

    /**
     * Acento combinante e os caracteres das teclas que podem produzi-lo. No layout americano
     * internacional, o agudo fica no apóstrofo e o trema nas aspas.
     */
    private static final Map<Character, String> ACCENTS =
            Map.of(
                    '\u0300', "`", '\u0301', "´'", '\u0302', "^", '\u0303', "~", '\u0308', "¨\"",
                    '\u0327', "¸'");

    private record Key(Stroke stroke, boolean dead) {}

    private KeyboardLayout() {}

    /** Layout da janela em primeiro plano. */
    static Pointer current() {
        Pointer window = Win32.GetForegroundWindow();
        return Win32.GetKeyboardLayout(
                window == null ? 0 : Win32.GetWindowThreadProcessId(window, null));
    }

    /** Scan code de uma tecla virtual; 0x100 indica tecla estendida. */
    static int scanOf(int vk, Pointer layout) {
        int scan = Win32.MapVirtualKeyExW(vk, VK_TO_SCAN_EX, layout);
        return scan & 0xFF | ((scan & 0xFF00) == 0xE000 ? 0x100 : 0);
    }

    static List<Stroke> strokesFor(char c) {
        return strokesFor(c, current());
    }

    static List<Stroke> strokesFor(char c, Pointer layout) {
        Key direct = key(c == '\n' ? '\r' : c, layout);
        if (direct != null) {
            // Um acento isolado só aparece depois do espaço.
            return direct.dead ? List.of(direct.stroke, SPACE) : List.of(direct.stroke);
        }
        String parts = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
        Key base = parts.length() == 2 ? key(parts.charAt(0), layout) : null;
        if (base == null) {
            return List.of();
        }
        for (char accent : ACCENTS.getOrDefault(parts.charAt(1), "").toCharArray()) {
            Key k = key(accent, layout);
            if (k != null && k.dead) {
                return List.of(k.stroke, base.stroke);
            }
        }
        return List.of();
    }

    private static Key key(char c, Pointer layout) {
        short result = Win32.VkKeyScanExW(c, layout);
        int shift = result >> 8 & 0xFF;
        if (result == -1 || shift > 7) {
            return null;
        }
        int vk = result & 0xFF;
        int scan = scanOf(vk, layout);
        KeyMap.Target target = KeyMap.lookup(vk, scan, (scan & 0x100) != 0);
        if (target == null || target.kind() != KeyMap.Kind.KEY) {
            return null;
        }
        int modifiers = (shift & 1) != 0 ? 0x02 : 0;
        if ((shift & 6) == 6) {
            modifiers |= 0x40; // AltGr
        } else {
            modifiers |= ((shift & 2) != 0 ? 0x01 : 0) | ((shift & 4) != 0 ? 0x04 : 0);
        }
        byte[] state = new byte[256];
        state[0x10] = (byte) ((shift & 1) != 0 ? 0x80 : 0);
        state[0x11] = (byte) ((shift & 2) != 0 ? 0x80 : 0);
        state[0x12] = (byte) ((shift & 4) != 0 ? 0x80 : 0);
        // 4: não altera o estado do teclado.
        boolean dead = Win32.ToUnicodeEx(vk, scan & 0xFF, state, new char[8], 8, 4, layout) < 0;
        return new Key(new Stroke(modifiers, target.code()), dead);
    }
}
