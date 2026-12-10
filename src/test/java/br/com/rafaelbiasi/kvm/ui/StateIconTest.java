package br.com.rafaelbiasi.kvm.ui;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.ControlState;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class StateIconTest {
    @Test
    void eachStateHasItsOwnColor() { // RF-88
        assertEquals(
                ControlState.values().length,
                Arrays.stream(ControlState.values()).map(StateIcon::color).distinct().count());
    }

    @Test
    void shapesDifferBeyondTheColor() { // RF-88
        assertEquals(StateIcon.BLUE.getRGB(), center(ControlState.REMOTE, false), "seta cheia");
        assertEquals(0, center(ControlState.DISCONNECTED, false) >>> 24, "círculo vazado");
        assertEquals(0, center(ControlState.LOCAL, false) >>> 24, "monitor vazio");
        assertEquals(StateIcon.GREEN.getRGB(), center(ControlState.LOCAL, true), "monitor cheio");
        BufferedImage failed = StateIcon.draw(ControlState.FAILED, false, 32);
        assertEquals(StateIcon.RED.getRGB(), failed.getRGB(16, 16), "X");
        assertEquals(0, failed.getRGB(16, 4) >>> 24);
    }

    @Test
    void iconHasTheRequestedSize() {
        BufferedImage image = StateIcon.draw(ControlState.LOCAL, false, 16);
        assertEquals(16, image.getWidth());
        assertEquals(16, image.getHeight());
    }

    private static int center(ControlState state, boolean armed) {
        return StateIcon.draw(state, armed, 32).getRGB(16, 14);
    }
}
