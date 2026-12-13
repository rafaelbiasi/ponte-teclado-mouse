package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Movimento personalizado do movimento automático (RF-167). */
class JigglePathTest {
    @Test
    void readsPairsSeparatedBySemicolonsOrLines() {
        JigglePath p = JigglePath.parse(" 10 , 0;0,10\n-5,-5 ;");
        assertEquals(List.of(new Point(10, 0), new Point(0, 10), new Point(-5, -5)), p.steps());
        assertEquals("10,0; 0,10; -5,-5", p.format());
        assertEquals(p, JigglePath.parse(p.format()));
    }

    @Test
    void theApplicationClosesThePath() {
        assertEquals(
                List.of(new Point(10, 0), new Point(0, 10), new Point(-10, -10)),
                JigglePath.parse("10,0; 0,10").closed());
        assertEquals(
                List.of(new Point(10, 0), new Point(-10, 0)),
                JigglePath.parse("10,0; -10,0").closed(),
                "já fechado, nada é acrescentado");
    }

    @Test
    void zeroStepsAreIgnored() {
        assertEquals(List.of(new Point(3, 0)), JigglePath.parse("0,0; 3,0").steps());
    }

    @Test
    void refusesWhatIsNotAMovement() {
        for (String text :
                List.of(
                        "",
                        "0,0",
                        "10",
                        "10,0,0",
                        "a,b",
                        "10001,0",
                        "0,-10001",
                        "1,1;".repeat(JigglePath.MAX_STEPS + 1))) {
            assertThrows(IllegalArgumentException.class, () -> JigglePath.parse(text), text);
        }
        assertEquals(
                JigglePath.MAX_STEPS,
                JigglePath.parse("1,1;".repeat(JigglePath.MAX_STEPS)).steps().size());
    }
}
