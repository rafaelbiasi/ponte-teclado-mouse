package br.com.rafaelbiasi.kvm.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/** Calibração de uma tela: de qual ponto partir, em que direção e por quantos pixels (RF-102). */
public record Calibration(ScreenLayout layout, int index, Point start, Side direction, int pixels) {

    /**
     * Em telas secundárias, a partida é a borda comum com a tela anterior no caminho desde a
     * principal, onde a posição é mais confiável.
     */
    public static Calibration of(ScreenLayout layout, int index) {
        Screen screen = layout.screens().get(index);
        Box b = screen.box();
        if (screen == layout.primary()) {
            return new Calibration(
                    layout, index, new Point(b.x(), b.center().y()), Side.RIGHT, b.w() - 1);
        }
        ScreenLayout.Hop hop = layout.path(layout.primary(), screen).getLast();
        return new Calibration(
                layout,
                index,
                hop.entry(hop.exit(b.center())),
                hop.direction(),
                (hop.direction().horizontal() ? b.w() : b.h()) - 1);
    }

    /** Ordem de calibração: a principal e, depois, as mais próximas dela. */
    public static List<Integer> order(ScreenLayout layout) {
        return IntStream.range(0, layout.screens().size())
                .boxed()
                .sorted(
                        Comparator.comparingInt(
                                i -> layout.path(layout.primary(), layout.screens().get(i)).size()))
                .toList();
    }

    public int initialUnits() {
        return (int) Math.round(pixels / layout.screens().get(index).pixelsPerUnit());
    }

    public ScreenLayout apply(int units) {
        List<Screen> screens = new ArrayList<>(layout.screens());
        double ratio = Math.clamp(pixels / (double) units, 0.1, 10);
        screens.set(index, screens.get(index).withPixelsPerUnit(ratio));
        return new ScreenLayout(screens);
    }
}
