package br.com.rafaelbiasi.kvm.adapter;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.Report;
import java.util.List;
import org.junit.jupiter.api.Test;

/** O filtro dos testes em laço: o que nunca pode chegar ao adaptador com o cabo em laço. */
class FrameGuardTest {
    private static byte[] frame(Report r) {
        return Ch9329.frame(0, Ch9329.command(r), Ch9329.data(r));
    }

    private static byte[] keys(int modifiers, Integer... usages) {
        return frame(new Report.Keyboard(modifiers, List.of(usages)));
    }

    private static boolean allowed(byte[] f) {
        return FrameGuard.check(f, false) == null;
    }

    @Test
    void allowsWhatTheTestsSend() {
        assertTrue(allowed(Ch9329.frame(0, Ch9329.GET_INFO)));
        assertTrue(allowed(Ch9329.frame(0, Ch9329.GET_CONFIG)));
        assertTrue(allowed(Ch9329.frame(0, Ch9329.CHANNEL_SEND, new byte[63])));
        assertTrue(allowed(frame(Report.Keyboard.NEUTRAL)));
        assertTrue(allowed(frame(Report.Media.NEUTRAL)));
        assertTrue(allowed(keys(0x02, 0x04))); // Shift+A
        assertTrue(allowed(keys(0x40, 0x14))); // AltGr+Q
        assertTrue(allowed(keys(0x11, 0x4D))); // Ctrl e End
        assertTrue(allowed(keys(0, 0x85, 0x87, 0x64, 0x65)));
        assertTrue(allowed(frame(new Report.Relative(-127, 127, 7, -1, false))));
        assertTrue(allowed(frame(new Report.Absolute(4095, 0, 1, 1, false))));
    }

    @Test
    void refusesWritingOrRestartingTheAdapter() {
        assertNotNull(FrameGuard.check(Ch9329.frame(0, Ch9329.SET_CONFIG, new byte[50]), false));
        assertNotNull(FrameGuard.check(Ch9329.frame(0, Ch9329.RESET), false));
        for (int command : new int[] {0x0A, 0x0B, 0x0C, 0x0D, 0x0E}) {
            assertNotNull(FrameGuard.check(Ch9329.frame(0, command), false), "" + command);
        }
    }

    @Test
    void refusesKeysTheShieldCannotContain() {
        assertFalse(allowed(keys(0x01 | 0x04, 0x4C)), "Ctrl+Alt+Del");
        assertFalse(allowed(keys(0x10 | 0x40, 0x63)), "Ctrl+Alt+Del do teclado numérico");
        assertFalse(allowed(keys(0x08)), "Windows esquerdo");
        assertFalse(allowed(keys(0x80, 0x0F)), "Windows+L");
        assertFalse(allowed(keys(0, 0x29)), "Esc, reservada ao cancelamento");
        assertFalse(allowed(keys(0, 0x46)), "Print Screen");
        assertFalse(allowed(keys(0x04, 0x2B)), "Alt+Tab");
        assertFalse(allowed(keys(0x04, 0x3D)), "Alt+F4");
        assertFalse(allowed(keys(0x04, 0x2C)), "Alt+espaço");
        assertFalse(allowed(keys(0, 0x66)), "Power, fora da tabela");
        assertFalse(allowed(frame(new Report.Media(1))), "tecla multimídia");
    }

    @Test
    void refusesTheApplicationsOwnCtrlAltDel() {
        // O que o atalho de Ctrl+Alt+Del da aplicação envia (RF-63).
        assertFalse(allowed(keys(0x01 | 0x04, 0x4C)));
    }

    @Test
    void afterCancellationOnlyQueriesTheChannelAndTheNeutralStatePass() {
        assertNull(FrameGuard.check(Ch9329.frame(0, Ch9329.GET_INFO), true));
        assertNull(
                FrameGuard.check(Ch9329.frame(0, Ch9329.CHANNEL_SEND, new byte[] {1, 2, 3}), true));
        assertNull(FrameGuard.check(frame(Report.Keyboard.NEUTRAL), true));
        assertNull(FrameGuard.check(frame(new Report.Relative(0, 0, 0, 0, false)), true));
        assertNull(FrameGuard.check(frame(new Report.Absolute(2048, 2048, 0, 0, false)), true));
        assertNotNull(FrameGuard.check(keys(0, 0x04), true));
        assertNotNull(FrameGuard.check(frame(new Report.Relative(1, 0, 0, 0, false)), true));
        assertNotNull(FrameGuard.check(frame(new Report.Absolute(0, 0, 1, 0, false)), true));
    }

    @Test
    void refusesMalformedFrames() {
        byte[] f = Ch9329.frame(0, Ch9329.GET_INFO);
        f[f.length - 1]++;
        assertNotNull(FrameGuard.check(f, false));
        assertNotNull(FrameGuard.check(new byte[] {0x57, (byte) 0xAB}, false));
    }
}
