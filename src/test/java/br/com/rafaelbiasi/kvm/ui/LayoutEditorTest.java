package br.com.rafaelbiasi.kvm.ui;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.Monitor;
import br.com.rafaelbiasi.kvm.core.PortalEdges;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import br.com.rafaelbiasi.kvm.core.Side;
import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.JComponent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Quadro da posição: o que ele mostra das escolhas e o que o clique faz (RF-156). */
class LayoutEditorTest {
    /** Três monitores remotos: 1, o principal; 2, à esquerda dele; 3, abaixo dele. */
    private static final ScreenLayout THREE =
            ScreenLayout.parse("0,0,1920,1080,1,principal;-1920,0,1920,1080,1;0,1080,1920,1080,1");

    private final List<Monitor> monitors =
            List.of(
                    new Monitor("A", new Box(0, 0, 2560, 1440)),
                    new Monitor("B", new Box(2560, 200, 1920, 1080)));
    private final Set<String> exit = new HashSet<>(Set.of("A", "B"));
    private final Set<Integer> entry = new HashSet<>(Set.of(1, 2, 3));
    private final List<String> toggled = new ArrayList<>();
    private int sideChanges;
    private LayoutEditor editor;

    @BeforeEach
    void open() {
        LayoutEditor.Choices choices =
                new LayoutEditor.Choices() {
                    @Override
                    public boolean exit(String id) {
                        return exit.contains(id);
                    }

                    @Override
                    public boolean entry(int number) {
                        return entry.contains(number);
                    }

                    @Override
                    public void toggleExit(String id) {
                        toggled.add(id);
                    }

                    @Override
                    public void toggleEntry(int number) {
                        toggled.add("Remoto " + number);
                    }
                };
        editor =
                new LayoutEditor(
                        () -> monitors,
                        () ->
                                PortalEdges.of(
                                        monitors,
                                        editor.side(),
                                        PortalEdges.Scope.ALL,
                                        List.copyOf(exit),
                                        0),
                        choices,
                        () -> sideChanges++);
        editor.side(Side.LEFT);
        editor.layoutValue(THREE);
        editor.setSize(700, 320);
        layOut(editor);
        paint();
    }

    @Test
    void clickOnARemoteMonitorTogglesItsArrival() {
        click(editor.remoteCenter(3));
        assertEquals(List.of("Remoto 3"), toggled);
    }

    @Test
    void clickOnALocalMonitorTogglesItsExit() {
        click(editor.localCenter("B"));
        assertEquals(List.of("B"), toggled);
    }

    @Test
    void clickOnTheEmptyAreaTogglesNothing() {
        click(new Point(2, 2));
        assertEquals(List.of(), toggled);
    }

    @Test
    void draggingTheRemoteComputerChangesTheSideWithoutToggling() {
        Point from = editor.remoteCenter(1);
        Point to = editor.localCenter("B");
        to.translate(0, -editor.localCenter("B").y + 4); // acima dos monitores locais
        mouse(MouseEvent.MOUSE_PRESSED, from);
        mouse(MouseEvent.MOUSE_DRAGGED, new Point(from.x + 20, from.y));
        mouse(MouseEvent.MOUSE_DRAGGED, to);
        mouse(MouseEvent.MOUSE_RELEASED, to);
        assertEquals(List.of(), toggled);
        assertEquals(Side.UP, editor.side());
        assertTrue(sideChanges > 0);
    }

    @Test
    void theArrivalFacesTheExit() {
        // Saída só pelo monitor A, chegada só pelo remoto 3: os centros dos dois ficam alinhados.
        exit.retainAll(Set.of("A"));
        entry.retainAll(Set.of(3));
        paint();
        assertEquals(editor.localCenter("A").y, editor.remoteCenter(3).y, 1);

        editor.side(Side.UP);
        entry.addAll(Set.of(1, 2));
        exit.addAll(Set.of("B"));
        paint();
        // Acima, a chegada é a borda de baixo dos remotos 2 e 3, centrada na saída de A e B.
        int exitMiddle = (editor.localCenter("A").x + editor.localCenter("B").x) / 2;
        int arrivalMiddle = (editor.remoteCenter(2).x + editor.remoteCenter(3).x) / 2;
        int width = editor.localCenter("B").x - editor.localCenter("A").x;
        assertTrue(
                Math.abs(exitMiddle - arrivalMiddle) < width / 4, exitMiddle + " " + arrivalMiddle);
    }

    @Test
    void withoutArrivalTheRemoteComputerIsCentered() {
        entry.clear();
        paint();
        // Os remotos 2 (em cima) e 3 (embaixo) ficam no meio da altura dos locais, a de A.
        int remoteMiddle = (editor.remoteCenter(2).y + editor.remoteCenter(3).y) / 2;
        assertEquals(editor.localCenter("A").y, remoteMiddle, 1);
    }

    private void paint() {
        JComponent canvas = editor.positionCanvas();
        BufferedImage image =
                new BufferedImage(
                        canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_RGB);
        canvas.paint(image.getGraphics());
    }

    private void click(Point p) {
        mouse(MouseEvent.MOUSE_PRESSED, p);
        mouse(MouseEvent.MOUSE_RELEASED, p);
    }

    private void mouse(int id, Point p) {
        JComponent canvas = editor.positionCanvas();
        canvas.dispatchEvent(
                new MouseEvent(
                        canvas,
                        id,
                        System.currentTimeMillis(),
                        id == MouseEvent.MOUSE_RELEASED ? 0 : MouseEvent.BUTTON1_DOWN_MASK,
                        p.x,
                        p.y,
                        1,
                        false,
                        MouseEvent.BUTTON1));
    }

    private static void layOut(Component c) {
        if (c instanceof Container container) {
            container.doLayout();
            for (Component child : container.getComponents()) {
                layOut(child);
            }
        }
    }
}
