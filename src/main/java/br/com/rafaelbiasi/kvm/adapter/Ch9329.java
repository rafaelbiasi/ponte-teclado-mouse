package br.com.rafaelbiasi.kvm.adapter;

import br.com.rafaelbiasi.kvm.core.Report;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.Arrays;

/** Formato das mensagens do adaptador (Anexo A). */
public final class Ch9329 {
    public static final int GET_INFO = 0x01;
    public static final int KEYBOARD = 0x02;
    public static final int MEDIA = 0x03;
    public static final int MOUSE_ABSOLUTE = 0x04;
    public static final int MOUSE_RELATIVE = 0x05;

    /** Dados para o computador remoto, pelo HID personalizado (Anexo A.9). */
    public static final int CHANNEL_SEND = 0x06;

    public static final int GET_CONFIG = 0x08;
    public static final int SET_CONFIG = 0x09;
    public static final int RESET = 0x0F;

    /** Dados de HID personalizado, enviados pelo adaptador por conta própria. */
    static final int HID_DATA = 0x87;

    /**
     * Maior bloco do canal: o adaptador não confere o tamanho e, acima disso, envia restos da
     * memória.
     */
    public static final int MAX_CHANNEL_DATA = 63;

    static final int CONFIG_SIZE = 50;

    private static final int BAUD_OFFSET = 3;

    private Ch9329() {}

    public static byte[] frame(int address, int command, byte... data) {
        byte[] f = new byte[data.length + 6];
        f[0] = 0x57;
        f[1] = (byte) 0xAB;
        f[2] = (byte) address;
        f[3] = (byte) command;
        f[4] = (byte) data.length;
        System.arraycopy(data, 0, f, 5, data.length);
        f[f.length - 1] = checksum(f);
        return f;
    }

    static byte checksum(byte[] frame) {
        int sum = 0;
        for (int i = 0; i < frame.length - 1; i++) {
            sum += frame[i];
        }
        return (byte) sum;
    }

    static int command(Report r) {
        return switch (r) {
            case Report.Keyboard k -> KEYBOARD;
            case Report.Media m -> MEDIA;
            case Report.Absolute a -> MOUSE_ABSOLUTE;
            case Report.Relative d -> MOUSE_RELATIVE;
        };
    }

    static byte[] data(Report r) {
        return switch (r) {
            case Report.Keyboard k -> {
                byte[] d = new byte[8];
                d[0] = (byte) k.modifiers();
                for (int i = 0; i < k.keys().size(); i++) {
                    d[i + 2] = k.keys().get(i).byteValue();
                }
                yield d;
            }
            case Report.Media m ->
                    new byte[] {
                        2, (byte) m.bits(), (byte) (m.bits() >> 8), (byte) (m.bits() >> 16)
                    };
            case Report.Absolute a ->
                    new byte[] {
                        2,
                        (byte) a.buttons(),
                        (byte) a.x(),
                        (byte) (a.x() >> 8),
                        (byte) a.y(),
                        (byte) (a.y() >> 8),
                        (byte) a.wheel()
                    };
            case Report.Relative d ->
                    new byte[] {
                        1, (byte) d.buttons(), (byte) d.dx(), (byte) d.dy(), (byte) d.wheel()
                    };
        };
    }

    public static int baudOf(byte[] config) {
        int baud = 0;
        for (int i = 0; i < 4; i++) {
            baud = baud << 8 | config[BAUD_OFFSET + i] & 0xFF;
        }
        return baud;
    }

    /** Cópia da configuração em que somente a velocidade muda (RF-19). */
    public static byte[] withBaud(byte[] config, int baud) {
        byte[] c = Arrays.copyOf(config, config.length);
        for (int i = 0; i < 4; i++) {
            c[BAUD_OFFSET + i] = (byte) (baud >> 24 - 8 * i);
        }
        return c;
    }

    static String reason(int status) {
        return switch (status) {
            case 0xE1 -> Texts.get("ch9329.timeout");
            case 0xE2 -> Texts.get("ch9329.header");
            case 0xE3 -> Texts.get("ch9329.command");
            case 0xE4 -> Texts.get("ch9329.checksum");
            case 0xE5 -> Texts.get("ch9329.parameter");
            case 0xE6 -> Texts.get("ch9329.failed");
            default -> Texts.get("ch9329.code", status & 0xFF);
        };
    }

    /**
     * Mensagem sem relação com o comando enviado. Quando Num, Caps ou Scroll Lock muda no
     * computador remoto, o adaptador envia a situação ({@code 81}) sem que ela seja pedida.
     */
    static boolean unsolicited(int command, int reply) {
        return reply == HID_DATA || reply == (GET_INFO | 0x80) && command != GET_INFO;
    }
}
