package br.com.rafaelbiasi.kvm.windows;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.channel.Message;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Só leitura: nada aqui move o ponteiro deste computador. */
class WindowsRemoteDesktopTest {
    private final WindowsRemoteDesktop desktop = new WindowsRemoteDesktop();

    @Test
    void screensOfThisComputer() { // RF-123
        List<Message.ScreenInfo> screens = desktop.screens();
        assertFalse(screens.isEmpty());
        assertEquals(1, screens.stream().filter(Message.ScreenInfo::primary).count());
        for (Message.ScreenInfo s : screens) {
            assertTrue(s.w() > 0 && s.h() > 0, s.toString());
            assertTrue(s.scale() >= 25 && s.scale() <= 1000, s.toString());
            assertFalse(s.name().startsWith("\\\\.\\"), s.name());
        }
        Message.ScreenInfo primary =
                screens.stream().filter(Message.ScreenInfo::primary).findFirst().orElseThrow();
        assertEquals(0, primary.x(), "a principal começa na origem");
        assertEquals(0, primary.y());
    }

    @Test
    void pointerSettingsAreWithinTheWindowsRange() { // RF-123
        Message.Status status = desktop.status();
        assertNotNull(status.system());
        assertTrue(status.speed() >= 1 && status.speed() <= 20, String.valueOf(status.speed()));
    }
}
