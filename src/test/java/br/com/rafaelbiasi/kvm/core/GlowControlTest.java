package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.config.Settings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * O brilho na borda sem o {@link Controller}: o que é redesenhado e o que é pedido ao computador
 * remoto (RF-150 a RF-152). As regras de onde o brilho fica estão em {@link ControllerGlowTest}.
 */
class GlowControlTest {
    private static final ScreenLayout SINGLE = ScreenLayout.parse("0,0,1920,1080,1,principal");

    private final Settings settings = new Settings(null);
    private final RemoteProgram program = new RemoteProgram(settings, new EventLog());
    private final ControllerChannelTest.FakeChannel ch = new ControllerChannelTest.FakeChannel();
    private final List<Glow> drawn = new ArrayList<>();
    private Side side = Side.RIGHT;
    private int entry = 1;
    private final GlowControl glow =
            new GlowControl(settings, program, new PortalStreak(), () -> side, () -> entry);

    private static final Glow PORTAL =
            new Glow(Side.RIGHT, List.of(new Glow.Strip(1919, 0, 1080)), 500, 1);

    GlowControlTest() {
        glow.display((g, look) -> drawn.add(g));
        program.changed(
                ch,
                new RemoteInfo(
                        SINGLE, List.of(), "Windows 11", 10, false, false, false, true, true),
                1_000_000_000_000L,
                false);
    }

    @Test
    void theSameGlowIsDrawnOnlyOnce() { // RF-150
        glow.show(PORTAL, new Point(0, 500), 1);
        glow.show(PORTAL, new Point(0, 500), 1);
        assertEquals(List.of(PORTAL), drawn);
        assertEquals(List.of(255), ch.glowLevels);
    }

    @Test
    void theRemoteGlowGoesToTheOppositeSideWithTheCurrentEntry() { // RF-150, RF-155
        side = Side.LEFT;
        entry = 2;
        glow.show(PORTAL, new Point(1919, 500), 0.5);
        assertEquals(Side.RIGHT, ch.glowFacing);
        assertEquals(2, ch.glowEntry);
        assertEquals(List.of(128), ch.glowLevels);
    }

    @Test
    void turningOffIsRepeatedAFewTimesAndThenStops() { // RF-150
        glow.show(PORTAL, new Point(0, 500), 1);
        glow.off();
        for (int i = 0; i < 10; i++) {
            glow.keep(true);
        }
        assertEquals(Arrays.asList(PORTAL, null), drawn);
        List<Integer> offs = ch.glowLevels.subList(1, ch.glowLevels.size());
        assertEquals(GlowControl.OFF_RESENDS + 1, offs.size());
        assertTrue(offs.stream().allMatch(level -> level == 0));
    }

    @Test
    void keepingWhereTheGlowIsNotPossibleTurnsItOff() { // RF-150
        glow.show(PORTAL, new Point(0, 500), 1);
        glow.keep(false);
        assertNull(drawn.getLast());
        assertEquals(0, ch.glowLevels.getLast());
    }
}
