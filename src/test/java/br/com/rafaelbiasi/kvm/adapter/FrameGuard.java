package br.com.rafaelbiasi.kvm.adapter;

/**
 * Filtro dos testes em laço: com as duas pontas do cabo no mesmo computador, o que o adaptador
 * digita e clica chega a este computador. Confere cada quadro antes de ele ir à porta e recusa o
 * que não poderia ser contido pela blindagem dos testes ou mudaria o adaptador:
 *
 * <ul>
 *   <li>gravação de configuração, reinício e qualquer comando fora dos usados pela aplicação;
 *   <li>teclas multimídia, que o Windows pode tratar antes dos ganchos;
 *   <li>a tecla Windows, Ctrl+Alt+Del (que nenhum gancho retém), Esc (reservada ao cancelamento),
 *       Print Screen e Alt com Tab, F4 ou espaço;
 *   <li>teclas fora da tabela da aplicação (Anexo A.5).
 * </ul>
 *
 * <p>Depois do cancelamento, só passam consultas, o canal e o estado neutro.
 */
public final class FrameGuard {
    private static final int GUI = 0x08 | 0x80;
    private static final int CTRL = 0x01 | 0x10;
    private static final int ALT = 0x04 | 0x40;
    private static final int ESC = 0x29;
    private static final int PRINT_SCREEN = 0x46;

    private FrameGuard() {}

    /** Motivo da recusa, ou {@code null} se o quadro pode ir ao adaptador. */
    public static String check(byte[] f, boolean cancelled) {
        if (f.length < 6
                || (f[0] & 0xFF) != 0x57
                || (f[1] & 0xFF) != 0xAB
                || (f[4] & 0xFF) != f.length - 6
                || f[f.length - 1] != Ch9329.checksum(f)) {
            return "quadro malformado";
        }
        int command = f[3] & 0xFF;
        byte[] d = new byte[f.length - 6];
        System.arraycopy(f, 5, d, 0, d.length);
        return switch (command) {
            case Ch9329.GET_INFO, Ch9329.GET_CONFIG, Ch9329.CHANNEL_SEND -> null;
            case Ch9329.KEYBOARD -> keyboard(d, cancelled);
            case Ch9329.MEDIA -> zero(d, 1) ? null : "tecla multimídia";
            case Ch9329.MOUSE_ABSOLUTE ->
                    d.length != 7
                            ? "mouse absoluto malformado"
                            : cancelled && (d[1] != 0 || d[6] != 0)
                                    ? "mouse depois do cancelamento"
                                    : null;
            case Ch9329.MOUSE_RELATIVE ->
                    d.length != 5
                            ? "mouse relativo malformado"
                            : cancelled && !zero(d, 1) ? "mouse depois do cancelamento" : null;
            default -> String.format("comando %02X", command);
        };
    }

    private static String keyboard(byte[] d, boolean cancelled) {
        if (d.length != 8) {
            return "teclado malformado";
        }
        if (cancelled && !zero(d, 0)) {
            return "teclado depois do cancelamento";
        }
        int modifiers = d[0] & 0xFF;
        if ((modifiers & GUI) != 0) {
            return "tecla Windows";
        }
        for (int i = 2; i < 8; i++) {
            int k = d[i] & 0xFF;
            if (k == 0) {
                continue;
            }
            if (k == ESC) {
                return "Esc";
            }
            if (k == PRINT_SCREEN) {
                return "Print Screen";
            }
            if ((k < 0x04 || k > 0x65) && k != 0x85 && k != 0x87) {
                return String.format("tecla %02X fora da tabela", k);
            }
            if ((modifiers & CTRL) != 0 && (modifiers & ALT) != 0 && (k == 0x4C || k == 0x63)) {
                return "Ctrl+Alt+Del";
            }
            if ((modifiers & ALT) != 0 && (k == 0x2B || k == 0x3D || k == 0x2C)) {
                return "Alt com Tab, F4 ou espaço";
            }
        }
        return null;
    }

    private static boolean zero(byte[] d, int from) {
        for (int i = from; i < d.length; i++) {
            if (d[i] != 0) {
                return false;
            }
        }
        return true;
    }
}
