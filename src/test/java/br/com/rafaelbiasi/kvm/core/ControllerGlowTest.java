package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Brilho na borda dos dois computadores (RF-150 a RF-152). Computador remoto à esquerda. */
class ControllerGlowTest {
    private static final ScreenLayout SINGLE = ScreenLayout.parse("0,0,1920,1080,1,principal");

    private final Bench b = new Bench();
    private final ControllerChannelTest.FakeChannel ch = new ControllerChannelTest.FakeChannel();

    private void connectProgram() {
        connectProgram(false);
    }

    /** {@code positions}: a posição real pode ser usada (RF-127). */
    private void connectProgram(boolean positions) {
        b.controller.channelChanged(
                ch,
                new RemoteInfo(
                        SINGLE,
                        List.of(),
                        "Windows 11",
                        10,
                        false,
                        false,
                        false,
                        false,
                        positions));
    }

    /** Controle no computador remoto, já afastado da borda de retorno (RF-31). */
    private void controlRemoteAwayFromTheReturnEdge() {
        b.cursor = new Point(960, 540);
        b.move(-961, 0);
        assertEquals(ControlState.REMOTE, b.controller.state());
        b.move(-100, 0);
    }

    /** Portal do monitor: a borda esquerda, sem as extremidades (RF-30). */
    private static final List<Glow.Strip> PORTAL = List.of(new Glow.Strip(0, 8, 1072));

    @Test
    void portalGlowsWhenThePointerApproachesStrongerCloserToTheEdge() { // RF-150
        b.move(-960, 0); // a 40 px da borda
        assertEquals(new Glow(Side.LEFT, PORTAL, 500, 0.375), b.glow());
        b.move(-30, 0); // a 10 px
        assertEquals(new Glow(Side.LEFT, PORTAL, 500, 0.84375), b.glow());
        b.move(0, 100);
        assertEquals(600, b.glow().spot(), "mais forte onde está o ponteiro");
    }

    @Test
    void glowGoesOutAwayFromTheEdgeAndOnCrossing() { // RF-150
        b.move(-960, 0);
        assertNotNull(b.glow());
        b.move(200, 0);
        assertNull(b.glow());
        b.move(-230, 0); // a 10 px
        assertNotNull(b.glow());
        b.move(-10, 0);
        assertEquals(ControlState.REMOTE, b.controller.state());
        assertNull(b.glow());
    }

    @Test
    void noGlowWhereTheCrossingWouldNotHappen() { // RF-150, RF-30, RF-31
        b.cursor = new Point(20, 500); // portal ainda não pronto
        b.move(-1, 0);
        b.cursor = new Point(300, 3);
        b.move(-260, 0); // pronto, mas na extremidade excluída
        assertTrue(b.glows.isEmpty());
        b.controller.arm(false);
        b.cursor = new Point(1000, 500);
        b.move(-960, 0);
        assertTrue(b.glows.isEmpty());
    }

    @Test
    void disarmingTurnsTheGlowOff() { // RF-150
        b.move(-960, 0);
        assertNotNull(b.glow());
        b.controller.arm(false);
        assertNull(b.glow());
    }

    @Test
    void glowCanBeTurnedOff() { // RF-152
        Bench off = new Bench(SettingDefs.GLOW, false);
        off.move(-960, 0);
        assertTrue(off.glows.isEmpty());
    }

    @Test
    void glowDistanceIsConfigurable() { // RF-152
        Bench near = new Bench(SettingDefs.GLOW_DISTANCE, 20);
        near.move(-960, 0); // a 40 px
        assertTrue(near.glows.isEmpty());
        near.move(-30, 0); // a 10 px
        assertEquals(0.5, near.glow().strength());
    }

    @Test
    void remoteComputerGlowsWhereThePointerWillArrive() { // RF-150, RF-34
        connectProgram();
        b.move(-960, 0);
        assertEquals(Side.RIGHT, ch.glowFacing);
        assertEquals(new Point(1919, 500), ch.glowSpots.getLast());
        assertEquals(96, ch.glowLevels.getLast());
        b.move(960, 0);
        assertEquals(0, ch.glowLevels.getLast());
    }

    @Test
    void remoteGlowIsRepeatedAndSoIsTurningItOff() { // RF-150
        connectProgram();
        b.move(-960, 0);
        int before = ch.glowLevels.size();
        b.advance(100);
        b.advance(100);
        assertEquals(before + 2, ch.glowLevels.size(), "repetido enquanto aceso");
        b.move(960, 0);
        for (int i = 0; i < 10; i++) {
            b.advance(100);
        }
        List<Integer> last = ch.glowLevels.subList(ch.glowLevels.size() - 4, ch.glowLevels.size());
        assertEquals(List.of(0, 0, 0, 0), last);
        assertNotEquals(0, ch.glowLevels.get(ch.glowLevels.size() - 5), "apagar vai só 4 vezes");
    }

    @Test
    void duringRemoteControlBothComputersGlowAtTheReturnEdge() { // RF-150, RF-59
        connectProgram();
        b.cursor = new Point(960, 540);
        b.move(-961, 0); // até 1 pixel além da borda: chega colado à borda de retorno
        assertEquals(ControlState.REMOTE, b.controller.state());
        assertNull(b.glow());
        b.move(-20, 0); // ainda perto da borda de retorno desde a chegada: sem brilho
        assertNull(b.glow());
        b.move(-80, 0); // afastou-se (RF-31)
        assertNull(b.glow());
        b.move(70, 0); // a 30 px da borda de retorno
        assertEquals(
                new Glow(Side.LEFT, List.of(new Glow.Strip(0, 0, 1080)), 540, 0.53125), b.glow());
        assertEquals(new Point(1889, 540), ch.glowSpots.getLast());
        assertEquals(135, ch.glowLevels.getLast());
        b.move(40, 0);
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertNull(b.glow());
        assertEquals(0, ch.glowLevels.getLast());
    }

    @Test
    void remoteComputerThatGlowsItselfGetsOnlyTheReachDuringControl() { // RF-152, CA-46
        ch.glowsItself = true;
        connectProgram(true);
        controlRemoteAwayFromTheReturnEdge();
        int spots = ch.glowLevels.size();
        assertEquals(List.of(64), ch.returnReaches);
        assertEquals(Side.RIGHT, ch.glowFacing);
        b.move(70, 0); // a 30 px da borda de retorno
        b.move(5, 0);
        b.move(-5, 0);
        assertEquals(
                new Glow(Side.LEFT, List.of(new Glow.Strip(0, 0, 1080)), 540, 0.53125),
                b.glow(),
                "o computador local continua brilhando");
        assertTrue(
                ch.glowLevels.subList(spots, ch.glowLevels.size()).stream().allMatch(l -> l == 0),
                "nenhum ponto vai ao computador remoto");
        b.advance(100);
        assertTrue(
                ch.glowLevels.subList(spots, ch.glowLevels.size()).stream().allMatch(l -> l == 0));
        b.move(40, 0);
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertEquals(List.of(64, 0), ch.returnReaches);
    }

    @Test
    void newGlowDistanceReachesTheRemoteComputerThatGlowsItself() { // RF-152
        ch.glowsItself = true;
        connectProgram(true);
        controlRemoteAwayFromTheReturnEdge();
        b.set(SettingDefs.GLOW_DISTANCE, 100);
        b.advance(100);
        assertEquals(List.of(64, 100), ch.returnReaches);
    }

    @Test
    void withoutTheRealPositionTheRemoteGlowGoesByTheSpots() { // RF-152, RF-124
        ch.glowsItself = true;
        connectProgram(false);
        controlRemoteAwayFromTheReturnEdge();
        b.move(70, 0);
        assertTrue(ch.returnReaches.isEmpty());
        assertEquals(new Point(1889, 540), ch.glowSpots.getLast());
        assertEquals(135, ch.glowLevels.getLast());
    }

    @Test
    void colorConcentrationAndThicknessGoToTheRemoteComputer() { // RF-152
        b.set(SettingDefs.GLOW_COLOR, 0xFF0000);
        b.set(SettingDefs.GLOW_CONCENTRATION, 20);
        b.set(SettingDefs.GLOW_THICKNESS, 40);
        connectProgram();
        b.move(-960, 0);
        assertEquals(new Glow.Look(0xFF0000, 20, 40), ch.glowLook);
    }

    @Test
    void withTheSameColorTheRemoteComputerGlowsInTheLocalColor() { // RF-152
        b.set(SettingDefs.GLOW_COLOR, 0xFF0000);
        b.set(SettingDefs.GLOW_REMOTE_COLOR, 0x00FF00);
        connectProgram();
        b.move(-960, 0);
        assertEquals(0xFF0000, b.looks.getLast().rgb());
        assertEquals(0xFF0000, ch.glowLook.rgb(), "a cor do computador remoto fica sem efeito");
    }

    @Test
    void eachComputerGlowsInItsOwnColorWithoutTheSameColor() { // RF-152
        b.set(SettingDefs.GLOW_COLOR, 0xFF0000);
        b.set(SettingDefs.GLOW_SAME_COLOR, false);
        b.set(SettingDefs.GLOW_REMOTE_COLOR, 0x00FF00);
        b.set(SettingDefs.GLOW_CONCENTRATION, 20);
        b.set(SettingDefs.GLOW_THICKNESS, 40);
        connectProgram();
        b.move(-960, 0);
        assertEquals(new Glow.Look(0xFF0000, 20, 40), b.looks.getLast());
        assertEquals(new Glow.Look(0x00FF00, 20, 40), ch.glowLook);
    }

    @Test
    void theRemoteComputerThatGlowsItselfUsesItsOwnColor() { // RF-152
        ch.glowsItself = true;
        b.set(SettingDefs.GLOW_COLOR, 0xFF0000);
        b.set(SettingDefs.GLOW_SAME_COLOR, false);
        b.set(SettingDefs.GLOW_REMOTE_COLOR, 0x00FF00);
        connectProgram(true);
        controlRemoteAwayFromTheReturnEdge();
        assertEquals(List.of(64), ch.returnReaches);
        assertEquals(0x00FF00, ch.glowLook.rgb());
        b.move(70, 0);
        assertEquals(0xFF0000, b.looks.getLast().rgb(), "no computador local, a cor dele");
    }

    @Test
    void aNewRemoteColorReachesTheRemoteComputerThatGlowsItself() { // RF-152
        ch.glowsItself = true;
        b.set(SettingDefs.GLOW_SAME_COLOR, false);
        connectProgram(true);
        controlRemoteAwayFromTheReturnEdge();
        b.set(SettingDefs.GLOW_REMOTE_COLOR, 0x00FF00);
        b.advance(100);
        assertEquals(0x00FF00, ch.glowLook.rgb());
    }
}
