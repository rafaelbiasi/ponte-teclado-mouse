package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Movimento automático do ponteiro do computador remoto (RF-167 a RF-169): só quando ninguém o usa,
 * nunca levando nem devolvendo o controle.
 */
class ControllerJiggleTest {
    private final Bench b = new Bench(SettingDefs.JIGGLE_PATTERN, JigglePattern.SQUARE);

    /** Avança o tempo em passos de 100 ms, como a vigia, e devolve o que foi enviado. */
    private List<Report> run(long millis) {
        int before = b.sent.size();
        for (long t = 0; t < millis; t += 100) {
            b.advance(100);
        }
        return List.copyOf(b.sent.subList(before, b.sent.size()));
    }

    @Test
    void offByDefault() {
        assertFalse(b.controller.jiggling());
        assertEquals(List.of(), run(120_000));
    }

    @Test
    void withLocalControlTheRemotePointerMovesAndComesBack() { // RF-167, RF-168, CA-97
        Point start = b.controller.pointer().position();
        b.controller.jiggle(true);
        assertTrue(b.controller.jiggling());
        assertEquals(60, b.controller.secondsToJiggle());
        assertEquals(List.of(), run(59_900));
        List<Report> moved = run(500);
        assertEquals(4, moved.size(), "um passo por verificação");
        assertEquals(start, b.controller.pointer().position(), "volta ao ponto de partida");
        assertEquals(ControlState.LOCAL, b.controller.state());
        assertEquals(List.of(), run(59_000), "o próximo, um intervalo depois");
        assertEquals(4, run(1_000).size());
    }

    @Test
    void usingTheRemoteComputerPostponesTheMovement() { // RF-168, CA-98
        b.controller.jiggle(true);
        b.cursor = new Point(960, 540);
        assertTrue(b.move(-961, 0));
        b.move(-100, 0);
        for (int i = 0; i < 9; i++) {
            assertEquals(List.of(), run(10_000), "o usuário ainda usa o computador remoto");
            b.move(-5, 0);
        }
        Point p = b.controller.pointer().position();
        assertEquals(List.of(), run(59_900));
        assertEquals(4, run(500).size(), "parado um intervalo inteiro, ele acontece");
        assertEquals(p, b.controller.pointer().position());
        assertTrue(b.controller.capturing());
    }

    @Test
    void nothingMovesWhileAButtonIsPressedOnTheRemoteComputer() { // RF-168
        b.controller.jiggle(true);
        b.cursor = new Point(960, 540);
        assertTrue(b.move(-961, 0));
        b.controller.onButton(1, true);
        assertEquals(List.of(), run(70_000), "arrastaria o que está sob o ponteiro");
        b.controller.onButton(1, false);
        assertEquals(List.of(), run(59_000), "a soltura também é uso");
        assertFalse(run(2_000).isEmpty());
    }

    @Test
    void neverGivesControlBackAtTheReturnEdge() { // RF-168, CA-99
        b.controller.jiggle(true);
        b.cursor = new Point(960, 540);
        assertTrue(b.move(-961, 0));
        b.move(-100, 0);
        b.move(99, 0); // encostado na borda de retorno, sem passar dela
        assertTrue(b.controller.capturing());
        for (int i = 0; i < 4; i++) {
            run(61_000);
        }
        assertTrue(b.controller.capturing());
    }

    @Test
    void waitsForTheConnectionAndForgetsNothing() { // RF-169
        b.controller.jiggle(true);
        b.healthy = false;
        assertEquals(List.of(), run(90_000));
        assertTrue(b.controller.jiggling(), "continua ligado à espera da conexão");
        b.healthy = true;
        assertEquals(4, run(500).size(), "já passou da hora: acontece ao voltar");
    }

    @Test
    void neverDuringTheCalibration() { // RF-102, RF-168
        b.controller.jiggle(true);
        b.controller.startCalibration();
        assertEquals(List.of(), run(70_000));
        b.controller.endCalibration(false);
        assertFalse(run(500).isEmpty());
    }

    @Test
    void turningOffStopsTheMovementInProgress() { // RF-169
        b.controller.jiggle(true);
        run(60_100);
        b.controller.jiggle(false);
        assertFalse(b.controller.jiggling());
        assertEquals(List.of(), run(120_000));
    }

    @Test
    void theCustomMovementIsClosedBeforeBeingSent() { // RF-167
        Bench custom =
                new Bench(
                        SettingDefs.JIGGLE_PATTERN,
                        JigglePattern.CUSTOM,
                        SettingDefs.JIGGLE_CUSTOM,
                        JigglePath.parse("-30,0; 0,20"));
        Point start = custom.controller.pointer().position();
        custom.controller.jiggle(true);
        int before = custom.sent.size();
        for (int i = 0; i < 605; i++) {
            custom.advance(100);
        }
        assertEquals(3, custom.sent.size() - before);
        assertEquals(start, custom.controller.pointer().position());
    }

    @Test
    void turningOnAndOffIsLoggedOnce() { // RF-169
        long before = b.log.text().lines().count();
        b.controller.jiggle(true);
        b.controller.jiggle(true);
        assertTrue(b.log.text().contains("60"), "com o intervalo");
        b.controller.jiggle(false);
        b.controller.jiggle(false);
        assertEquals(before + 2, b.log.text().lines().count());
    }

    @Test
    void movingTheMouseStopsTheMovementAtOnce() { // RF-168, CA-100
        Bench wide =
                new Bench(
                        SettingDefs.JIGGLE_PATTERN,
                        JigglePattern.CUSTOM,
                        SettingDefs.JIGGLE_CUSTOM,
                        JigglePath.parse("-300,0"));
        wide.controller.jiggle(true);
        wide.cursor = new Point(960, 540);
        assertTrue(wide.move(-961, 0));
        wide.move(-100, 0);
        for (int i = 0; i < 600; i++) {
            wide.advance(100);
        }
        int before = wide.sent.size();
        wide.advance(100);
        wide.advance(100);
        assertEquals(2, wide.sent.size() - before, "o movimento começou");
        Point p = wide.controller.pointer().position();
        wide.move(-5, 0);
        int moved = wide.sent.size();
        for (int i = 0; i < 100; i++) {
            wide.advance(100);
        }
        assertEquals(moved, wide.sent.size(), "nada mais se move sozinho");
        assertNotEquals(p, wide.controller.pointer().position(), "o usuário assumiu o ponteiro");
    }

    @Test
    void aMovementCutByTheEdgeOfTheScreensStillEndsWhereItStarted() { // RF-167
        // Depois da volta, o ponteiro remoto fica junto à borda de retorno, à direita; o passo
        // para a direita esbarra nela.
        Bench edge =
                new Bench(
                        SettingDefs.JIGGLE_PATTERN,
                        JigglePattern.CUSTOM,
                        SettingDefs.JIGGLE_CUSTOM,
                        JigglePath.parse("80,0; 0,40"));
        Point start = edge.controller.pointer().position();
        edge.controller.jiggle(true);
        for (int i = 0; i < 620; i++) {
            edge.advance(100);
        }
        assertEquals(start, edge.controller.pointer().position());
        assertEquals(ControlState.LOCAL, edge.controller.state());
    }
}
