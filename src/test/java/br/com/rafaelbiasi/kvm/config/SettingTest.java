package br.com.rafaelbiasi.kvm.config;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.Side;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class SettingTest {
    @Test
    void toggleAcceptsOnlyTrueOrFalse() { // RF-85
        Setting<Boolean> s = Setting.toggle("k", "g", "Iniciar", true);
        assertTrue(s.parse(" true "));
        assertFalse(s.parse("false"));
        assertEquals("false", s.format(false));
        assertEquals("Ligado", s.display(true));
        assertEquals("Desligado", s.display(false));
        assertMessage("Iniciar: use ligado ou desligado.", () -> s.parse("sim"));
    }

    @Test
    void integerWithinTheLimits() { // RF-85
        Setting<Integer> s = Setting.integer("k", "g", "Tempo", "ms", 5, 1, 10);
        assertEquals("1 a 10 ms", s.limits);
        assertEquals(7, s.parse(" 7 "));
        assertEquals(1, s.parse("1"));
        assertEquals(10, s.parse("10"));
        assertMessage("Tempo: informe um número inteiro de 1 a 10 ms.", () -> s.parse("11"));
        assertMessage("Tempo: informe um número inteiro de 1 a 10 ms.", () -> s.parse("abc"));
        assertEquals("1 a 3", Setting.integer("k", "g", "N", "", 1, 1, 3).limits);
    }

    @Test
    void decimalUsesTheBrazilianComma() { // RF-85
        Setting<Double> s = Setting.decimal("k", "g", "Escala", "x", 1.0, 0.5, 2.0);
        assertEquals("0,5 a 2,0 x", s.limits);
        assertEquals(1.25, s.parse("1,25"));
        assertEquals(1.25, s.parse("1.25"));
        assertEquals("2,0", s.format(2.0));
        assertEquals("0,125", s.format(0.125));
        assertEquals("1,5", s.display(1.5));
        assertMessage("Escala: informe um número de 0,5 a 2,0 x.", () -> s.parse("3"));
        assertMessage("Escala: informe um número de 0,5 a 2,0 x.", () -> s.parse("x"));
    }

    @Test
    void choiceListsTheOptions() { // RF-85
        Setting<Side> s = Setting.choice("k", "g", "Lado", Side.RIGHT);
        assertEquals(List.of(Side.values()), s.choices);
        assertEquals(Setting.Kind.CHOICE, s.kind);
        assertEquals("esquerda, direita, acima, abaixo", s.limits);
        assertEquals(Side.UP, s.parse("UP"));
        assertEquals("UP", s.format(Side.UP));
        assertEquals("Acima", s.display(Side.UP));
        assertMessage(
                "Lado: escolha entre esquerda, direita, acima, abaixo.", () -> s.parse("Acima"));
    }

    @Test
    void textIsShownWithoutSeparators() {
        Setting<String> s =
                new Setting<>(
                        "k", "g", "Telas", "", "", Setting.Kind.TEXT, List.of(), t -> t, t -> t);
        assertEquals("a b", s.display("a;b"));
        assertEquals("a;b", s.formatObject("a;b"));
    }

    private static void assertMessage(String message, Executable action) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, action);
        assertEquals(message, e.getMessage());
    }
}
