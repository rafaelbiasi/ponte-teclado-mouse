package br.com.rafaelbiasi.kvm.windows;

import java.util.Arrays;

/**
 * Oculta o ponteiro local durante o controle do computador remoto, trocando os cursores por
 * transparentes (RF-34).
 */
public final class SystemCursor {
    private static final int SPI_SETCURSORS = 0x57;
    private static final int[] IDS = {
        32512, 32513, 32514, 32515, 32516, 32642, 32643, 32644, 32645, 32646, 32648, 32649, 32650,
        32651
    };

    private static boolean hidden;

    private SystemCursor() {}

    static synchronized void hide() {
        if (hidden) {
            return;
        }
        hidden = true;
        byte[] and = new byte[128];
        Arrays.fill(and, (byte) 0xFF);
        for (int id : IDS) {
            // SetSystemCursor destrói o cursor recebido: é preciso um para cada.
            var cursor = Win32.CreateCursor(null, 0, 0, 32, 32, and, new byte[128]);
            if (cursor != null) {
                Win32.SetSystemCursor(cursor, id);
            }
        }
    }

    static synchronized void show() {
        if (hidden) {
            restore();
            hidden = false;
        }
    }

    /** Recarrega os cursores do usuário, mesmo que outra execução os tenha trocado. */
    public static void restore() {
        Win32.SystemParametersInfoW(SPI_SETCURSORS, 0, null, 0);
    }
}
