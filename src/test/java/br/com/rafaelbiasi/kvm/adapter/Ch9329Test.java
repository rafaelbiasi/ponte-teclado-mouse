package br.com.rafaelbiasi.kvm.adapter;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.Report;
import java.util.List;
import org.junit.jupiter.api.Test;

class Ch9329Test {
    @Test
    void frameHasHeaderAddressLengthAndSum() { // Anexo A.1
        assertArrayEquals(
                new byte[] {0x57, (byte) 0xAB, 0x00, 0x01, 0x00, 0x03},
                Ch9329.frame(0, Ch9329.GET_INFO));
        byte[] f = Ch9329.frame(1, Ch9329.KEYBOARD, (byte) 0xFF, (byte) 0x10);
        assertEquals(8, f.length);
        assertEquals(1, f[2]);
        assertEquals(2, f[4]);
        assertEquals(Ch9329.checksum(f), f[f.length - 1]);
    }

    @Test
    void reportsBecomeCommandData() { // Anexos A.3 a A.8
        assertArrayEquals(
                new byte[] {2, 0, 4, 5, 0, 0, 0, 0},
                Ch9329.data(new Report.Keyboard(2, List.of(4, 5))));
        assertArrayEquals(new byte[] {2, 3, 2, 1}, Ch9329.data(new Report.Media(0x010203)));
        assertArrayEquals(
                new byte[] {2, 1, (byte) 0xFF, 0x0F, 0x00, 0x08, (byte) 0xFF},
                Ch9329.data(new Report.Absolute(4095, 2048, 1, -1, false)));
        assertArrayEquals(
                new byte[] {1, 2, (byte) 0xFB, 3, 1},
                Ch9329.data(new Report.Relative(-5, 3, 2, 1, true)));
    }

    @Test
    void eachReportHasItsCommand() {
        assertEquals(Ch9329.KEYBOARD, Ch9329.command(Report.Keyboard.NEUTRAL));
        assertEquals(Ch9329.MEDIA, Ch9329.command(Report.Media.NEUTRAL));
        assertEquals(Ch9329.MOUSE_ABSOLUTE, Ch9329.command(new Report.Absolute(0, 0, 0, 0, false)));
        assertEquals(Ch9329.MOUSE_RELATIVE, Ch9329.command(new Report.Relative(0, 0, 0, 0, false)));
    }

    @Test
    void onlyTheSpeedChangesInTheConfiguration() { // RF-19
        byte[] config = new byte[Ch9329.CONFIG_SIZE];
        for (int i = 0; i < config.length; i++) {
            config[i] = (byte) i;
        }
        byte[] changed = Ch9329.withBaud(config, 115200);
        assertEquals(115200, Ch9329.baudOf(changed));
        assertEquals(3, config[3], "o original não muda");
        for (int i = 0; i < config.length; i++) {
            if (i < 3 || i > 6) {
                assertEquals(config[i], changed[i], "byte " + i);
            }
        }
        assertEquals(9600, Ch9329.baudOf(Ch9329.withBaud(changed, 9600)));
    }

    @Test
    void refusalReasons() { // Anexo A.4
        assertEquals("verificação incorreta", Ch9329.reason(0xE4));
        assertEquals("parâmetro incorreto", Ch9329.reason(0xE5));
        assertEquals("código 7F", Ch9329.reason(0x7F));
    }

    @Test
    void spontaneousMessagesAreNotReplies() {
        assertTrue(Ch9329.unsolicited(Ch9329.KEYBOARD, 0x81), "situação sem pedido");
        assertFalse(Ch9329.unsolicited(Ch9329.GET_INFO, 0x81), "resposta da consulta");
        assertTrue(Ch9329.unsolicited(Ch9329.GET_INFO, 0x87), "dados do canal");
        assertFalse(Ch9329.unsolicited(Ch9329.KEYBOARD, 0x82));
    }
}
