package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.Monitor;
import br.com.rafaelbiasi.kvm.core.PortalEdges;
import br.com.rafaelbiasi.kvm.core.Screen;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import br.com.rafaelbiasi.kvm.core.Side;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import com.formdev.flatlaf.FlatClientProperties;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.border.TitledBorder;

/**
 * Editor visual da posição do computador remoto (RF-22 a RF-25) e da disposição de suas telas
 * (RF-96). À esquerda, o computador remoto é arrastado em volta dos monitores; à direita, suas
 * telas são organizadas.
 */
final class LayoutEditor extends JPanel {
    private final Supplier<List<Monitor>> monitors;
    private final Supplier<PortalEdges> portals;
    private final Runnable changed;
    private final PositionCanvas positionCanvas = new PositionCanvas();
    private final ScreensCanvas screensCanvas = new ScreensCanvas();
    private final JSpinner width = new JSpinner(new SpinnerNumberModel(1920, 320, 15360, 10));
    private final JSpinner height = new JSpinner(new SpinnerNumberModel(1080, 200, 8640, 10));
    private final JButton add = new JButton(Texts.get("layoutEditor.add"));
    private final JButton remove = new JButton(Texts.get("layoutEditor.remove"));
    private final JButton primary = new JButton(Texts.get("layoutEditor.primary"));
    private final JLabel error = new JLabel(" ");
    private final JPanel screensPanel;
    private final JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));

    /**
     * Telas informadas pelo computador remoto; nulo enquanto as configuradas estiverem em uso
     * (RF-124).
     */
    private List<Screen> automatic;

    private Side side = Side.LEFT;
    private List<Screen> screens = new ArrayList<>(ScreenLayout.DEFAULT.screens());
    private int selected;
    private boolean loading;

    /** {@code portals} calcula os trechos de borda conforme os valores em edição. */
    LayoutEditor(
            Supplier<List<Monitor>> monitors, Supplier<PortalEdges> portals, Runnable changed) {
        super(new BorderLayout(0, 4));
        this.monitors = monitors;
        this.portals = portals;
        this.changed = changed;

        JPanel canvases = new JPanel(new GridLayout(1, 2, 8, 0));
        canvases.add(titled(Texts.get("layoutEditor.position"), positionCanvas));
        screensPanel = titled(Texts.get("layoutEditor.screens"), screensCanvas);
        canvases.add(screensPanel);
        controls.add(new JLabel(Texts.get("layoutEditor.selected")));
        controls.add(width);
        controls.add(new JLabel("×"));
        controls.add(height);
        for (JButton b : List.of(primary, remove, add)) {
            compact(b);
            controls.add(b);
        }
        JPanel bottom = new JPanel(new BorderLayout());
        error.putClientProperty(FlatClientProperties.STYLE, "foreground: $" + Appearance.DANGER);
        bottom.add(error, BorderLayout.CENTER);
        bottom.add(controls, BorderLayout.EAST);
        add(canvases, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);

        width.addChangeListener(e -> resizeSelected());
        height.addChangeListener(e -> resizeSelected());
        add.addActionListener(e -> addScreen());
        remove.addActionListener(e -> removeScreen());
        primary.addActionListener(e -> {
            for (int i = 0; i < screens.size(); i++) {
                screens.set(i, screens.get(i).withPrimary(i == selected));
            }
            screensChanged();
        });
        screensChanged();
    }

    /** Margem interna menor que a do Windows, para a linha de controles caber na janela. */
    static void compact(JButton b) {
        b.setMargin(new Insets(2, 6, 2, 6));
    }

    /**
     * Acrescenta itens ao fim da linha de controles das telas, que some com as telas informadas.
     */
    void controls(Component... items) {
        controls.add(javax.swing.Box.createHorizontalStrut(12));
        for (Component c : items) {
            controls.add(c);
        }
    }

    private static JPanel titled(String title, JPanel content) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder(title));
        p.add(content);
        return p;
    }

    Side side() {
        return side;
    }

    void side(Side s) {
        side = s;
        repaint();
    }

    /**
     * Mostra, somente para leitura, as telas informadas pelo programa do computador remoto, sem
     * apagar as configuradas, que voltam a valer sem ele (RF-124 e RF-125). Nulo volta à edição.
     */
    void automatic(ScreenLayout layout) {
        automatic = layout == null ? null : layout.screens();
        controls.setVisible(layout == null);
        ((TitledBorder) screensPanel.getBorder())
                .setTitle(
                        layout == null
                                ? Texts.get("layoutEditor.screens")
                                : Texts.get("layoutEditor.screensAutomatic"));
        screensPanel.repaint();
        error.setText(layout == null ? error.getText() : " ");
        repaint();
    }

    /**
     * Valor configurado, mesmo enquanto as telas informadas estiverem em uso. Lança {@link
     * IllegalArgumentException} se inválido.
     */
    ScreenLayout layoutValue() {
        return new ScreenLayout(screens);
    }

    void layoutValue(ScreenLayout layout) {
        screens = new ArrayList<>(layout.screens());
        selected = 0;
        screensChanged();
    }

    private void screensChanged() {
        loading = true;
        Screen s = screens.get(selected);
        width.setValue(s.box().w());
        height.setValue(s.box().h());
        loading = false;
        primary.setEnabled(!s.primary());
        remove.setEnabled(screens.size() > 1);
        add.setEnabled(screens.size() < ScreenLayout.MAX_SCREENS);
        String problem = ScreenLayout.problem(screens);
        error.setText(problem == null ? " " : problem);
        repaint();
    }

    private void resizeSelected() {
        if (loading) {
            return;
        }
        Screen s = screens.get(selected);
        Box old = s.box();
        Box now =
                new Box(old.x(), old.y(), (Integer) width.getValue(), (Integer) height.getValue());
        // As telas à direita e abaixo acompanham a nova borda.
        for (int i = 0; i < screens.size(); i++) {
            Box b = screens.get(i).box();
            int dx = b.x() >= old.right() ? now.w() - old.w() : 0;
            int dy = b.y() >= old.bottom() ? now.h() - old.h() : 0;
            screens.set(i, screens.get(i).withBox(new Box(b.x() + dx, b.y() + dy, b.w(), b.h())));
        }
        screens.set(selected, s.withBox(now));
        screensChanged();
    }

    private void addScreen() {
        Box all = Box.union(screens.stream().map(Screen::box).toList());
        Screen rightmost =
                screens.stream()
                        .filter(s -> s.box().right() == all.right())
                        .findFirst()
                        .orElseThrow();
        screens.add(new Screen(new Box(all.right(), rightmost.box().y(), 1920, 1080), false, 1));
        selected = screens.size() - 1;
        screensChanged();
    }

    private void removeScreen() {
        boolean wasPrimary = screens.remove(selected).primary();
        if (wasPrimary) {
            screens.set(0, screens.getFirst().withPrimary(true));
        }
        selected = 0;
        screensChanged();
    }

    /** Posição válida mais próxima da desejada, encostada em outra tela; nula se não houver. */
    static Box snap(Box wanted, List<Box> others) {
        Box best = null;
        double distance = Double.MAX_VALUE;
        for (Box o : others) {
            int[][] candidates = {
                {o.x() - wanted.w(), along(wanted.y(), wanted.h(), o.y(), o.h())},
                {o.right(), along(wanted.y(), wanted.h(), o.y(), o.h())},
                {along(wanted.x(), wanted.w(), o.x(), o.w()), o.y() - wanted.h()},
                {along(wanted.x(), wanted.w(), o.x(), o.w()), o.bottom()}
            };
            for (int[] c : candidates) {
                Box b = new Box(c[0], c[1], wanted.w(), wanted.h());
                double d = Math.hypot(b.x() - wanted.x(), b.y() - wanted.y());
                if (d < distance && others.stream().noneMatch(b::overlaps)) {
                    best = b;
                    distance = d;
                }
            }
        }
        return best;
    }

    /** Mantém um trecho em comum e alinha os cantos quando estão próximos. */
    private static int along(int wanted, int size, int otherStart, int otherSize) {
        for (int aligned :
                new int[] {
                    otherStart, otherStart + otherSize - size, otherStart + (otherSize - size) / 2
                }) {
            if (Math.abs(wanted - aligned) < 60) {
                return aligned;
            }
        }
        return Math.clamp(wanted, otherStart - size + 50, otherStart + otherSize - 50);
    }

    /** Desenho em escala de um conjunto de retângulos, centralizado. */
    private abstract static class Canvas extends JPanel {
        double scale = 1;
        double offsetX;
        double offsetY;

        Canvas() {
            setPreferredSize(new Dimension(300, 220));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        void fit(Box area) {
            scale = Math.min((getWidth() - 24.0) / area.w(), (getHeight() - 24.0) / area.h());
            offsetX = getWidth() / 2.0 - (area.x() + area.w() / 2.0) * scale;
            offsetY = getHeight() / 2.0 - (area.y() + area.h() / 2.0) * scale;
        }

        int px(double x) {
            return (int) Math.round(x * scale + offsetX);
        }

        int py(double y) {
            return (int) Math.round(y * scale + offsetY);
        }

        void box(Graphics2D g, Box b, Color fill, String... lines) {
            int x = px(b.x());
            int y = py(b.y());
            int w = px(b.right()) - x;
            int h = py(b.bottom()) - y;
            Theme.Palette p = Appearance.palette();
            g.setColor(fill);
            g.fillRoundRect(x, y, w, h, 6, 6);
            g.setColor(p.border());
            g.setStroke(new BasicStroke(1));
            g.drawRoundRect(x, y, w, h, 6, 6);
            g.setColor(p.foreground());
            int line = g.getFontMetrics().getHeight();
            int top = y + (h - line * lines.length) / 2 + g.getFontMetrics().getAscent();
            for (String s : lines) {
                int width = g.getFontMetrics().stringWidth(s);
                if (width < w - 4) {
                    g.drawString(s, x + (w - width) / 2, top);
                }
                top += line;
            }
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            // O fundo vem do tema em uso, para acompanhar a troca de tema (RF-155).
            graphics.setColor(Appearance.palette().surface());
            graphics.fillRect(0, 0, getWidth(), getHeight());
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(
                    RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            draw(g);
            g.dispose();
        }

        abstract void draw(Graphics2D g);
    }

    private final class PositionCanvas extends Canvas {
        private java.awt.Point drag;

        PositionCanvas() {
            MouseAdapter mouse =
                    new MouseAdapter() {
                        @Override
                        public void mousePressed(MouseEvent e) {
                            mouseDragged(e);
                        }

                        @Override
                        public void mouseDragged(MouseEvent e) {
                            drag = e.getPoint();
                            Side now = sideAt(e.getX(), e.getY());
                            if (now != side) {
                                side = now;
                                changed.run();
                            }
                            repaint();
                        }

                        @Override
                        public void mouseReleased(MouseEvent e) {
                            drag = null;
                            repaint();
                        }
                    };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private Box local() {
            return Box.union(monitors.get().stream().map(Monitor::box).toList());
        }

        private Side sideAt(int x, int y) {
            Box b = local();
            double dx = ((x - offsetX) / scale - b.x()) / b.w() - 0.5;
            double dy = ((y - offsetY) / scale - b.y()) / b.h() - 0.5;
            return Math.abs(dx) > Math.abs(dy)
                    ? dx < 0 ? Side.LEFT : Side.RIGHT
                    : dy < 0 ? Side.UP : Side.DOWN;
        }

        @Override
        void draw(Graphics2D g) {
            if (monitors.get().isEmpty()) {
                return;
            }
            Box b = local();
            Box set =
                    Box.union(
                            (automatic != null ? automatic : screens)
                                    .stream().map(Screen::box).toList());
            int marginX = set.w() + 150;
            int marginY = set.h() + 150;
            fit(
                    new Box(
                            b.x() - marginX,
                            b.y() - marginY,
                            b.w() + 2 * marginX,
                            b.h() + 2 * marginY));
            for (Monitor m : monitors.get()) {
                box(g, m.box(), Appearance.palette().canvasLocal(), m.shortName());
            }
            g.setColor(Appearance.palette().warning());
            g.setStroke(new BasicStroke(4, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            for (PortalEdges.Edge e : portals.get().edges()) {
                Box m = e.monitor().box();
                int x = px(side == Side.RIGHT ? m.right() : m.x());
                int y = py(side == Side.DOWN ? m.bottom() : m.y());
                if (side.horizontal()) {
                    g.drawLine(x, py(e.from()), x, py(e.to()));
                } else {
                    g.drawLine(px(e.from()), y, px(e.to()), y);
                }
            }
            int x =
                    switch (side) {
                        case LEFT -> b.x() - set.w() - 100;
                        case RIGHT -> b.right() + 100;
                        default -> b.x() + (b.w() - set.w()) / 2;
                    };
            int y =
                    switch (side) {
                        case UP -> b.y() - set.h() - 100;
                        case DOWN -> b.bottom() + 100;
                        default -> b.y() + (b.h() - set.h()) / 2;
                    };
            if (drag != null) {
                x = (int) ((drag.x - offsetX) / scale) - set.w() / 2;
                y = (int) ((drag.y - offsetY) / scale) - set.h() / 2;
            }
            for (Screen s : screens) {
                Box o = s.box();
                box(
                        g,
                        new Box(x + o.x() - set.x(), y + o.y() - set.y(), o.w(), o.h()),
                        Appearance.palette().canvasRemote(),
                        s.primary() ? Texts.get("layoutEditor.remote") : "");
            }
        }
    }

    private final class ScreensCanvas extends Canvas {
        private Box dragged;
        private int grabX;
        private int grabY;

        ScreensCanvas() {
            MouseAdapter mouse =
                    new MouseAdapter() {
                        @Override
                        public void mousePressed(MouseEvent e) {
                            if (automatic != null) {
                                return;
                            }
                            int x = (int) ((e.getX() - offsetX) / scale);
                            int y = (int) ((e.getY() - offsetY) / scale);
                            for (int i = 0; i < screens.size(); i++) {
                                Box b = screens.get(i).box();
                                if (b.contains(x, y)) {
                                    selected = i;
                                    dragged = screens.size() > 1 ? b : null;
                                    grabX = x - b.x();
                                    grabY = y - b.y();
                                    screensChanged();
                                    return;
                                }
                            }
                        }

                        @Override
                        public void mouseDragged(MouseEvent e) {
                            if (dragged != null) {
                                dragged =
                                        new Box(
                                                (int) ((e.getX() - offsetX) / scale) - grabX,
                                                (int) ((e.getY() - offsetY) / scale) - grabY,
                                                dragged.w(),
                                                dragged.h());
                                repaint();
                            }
                        }

                        @Override
                        public void mouseReleased(MouseEvent e) {
                            if (dragged != null) {
                                drop(dragged);
                                dragged = null;
                                screensChanged();
                            }
                        }
                    };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        /** Se as demais ficariam separadas, a tela volta para onde estava. */
        private void drop(Box where) {
            if (where.equals(screens.get(selected).box())) {
                return;
            }
            List<Box> others = new ArrayList<>(screens.stream().map(Screen::box).toList());
            others.remove(selected);
            Box snapped = snap(where, others);
            if (snapped != null) {
                List<Screen> candidate = new ArrayList<>(screens);
                candidate.set(selected, screens.get(selected).withBox(snapped));
                if (ScreenLayout.problem(candidate) == null
                        || ScreenLayout.problem(screens) != null) {
                    screens = candidate;
                }
            }
        }

        @Override
        void draw(Graphics2D g) {
            if (automatic != null) {
                Box all = Box.union(automatic.stream().map(Screen::box).toList());
                int margin = automatic.size() == 1 ? 400 : Math.max(all.w(), all.h()) / 4;
                fit(
                        new Box(
                                all.x() - margin,
                                all.y() - margin,
                                all.w() + 2 * margin,
                                all.h() + 2 * margin));
                for (int i = 0; i < automatic.size(); i++) {
                    Screen s = automatic.get(i);
                    box(
                            g,
                            s.box(),
                            Appearance.palette().canvasRemote(),
                            screenName(i, s.primary()),
                            s.box().w() + " × " + s.box().h());
                }
                return;
            }
            if (dragged == null) {
                Box all = Box.union(screens.stream().map(Screen::box).toList());
                int margin = screens.size() == 1 ? 400 : Math.max(all.w(), all.h()) / 4;
                fit(
                        new Box(
                                all.x() - margin,
                                all.y() - margin,
                                all.w() + 2 * margin,
                                all.h() + 2 * margin));
            }
            for (int i = 0; i < screens.size(); i++) {
                if (i != selected || dragged == null) {
                    paintScreen(g, i, screens.get(i).box());
                }
            }
            if (dragged != null) {
                paintScreen(g, selected, dragged);
            }
        }

        private void paintScreen(Graphics2D g, int i, Box b) {
            box(
                    g,
                    b,
                    i == selected
                            ? Appearance.palette().canvasSelected()
                            : Appearance.palette().canvasRemote(),
                    screenName(i, screens.get(i).primary()),
                    b.w() + " × " + b.h());
        }

        private static String screenName(int i, boolean primary) {
            return Texts.get(primary ? "layoutEditor.screenPrimary" : "layoutEditor.screen", i + 1);
        }
    }
}
