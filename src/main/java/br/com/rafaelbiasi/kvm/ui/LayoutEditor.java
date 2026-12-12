package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.Glow;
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
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.border.TitledBorder;

/**
 * Editor visual da posição do computador remoto (RF-22 a RF-25) e da disposição de seus monitores
 * (RF-96). À esquerda, o computador remoto é arrastado em volta dos monitores locais, e um clique
 * em um monitor o inclui ou retira dos de saída ou de chegada (RF-24 e RF-155); à direita, os
 * monitores do computador remoto são organizados.
 */
final class LayoutEditor extends JPanel {
    /**
     * Monitores de saída e de chegada em edição, e a troca de um deles pelo clique no quadro da
     * posição.
     */
    interface Choices {
        /** O monitor local leva ao computador remoto (RF-24). */
        boolean exit(String monitorId);

        /** O monitor remoto, contado de 1, é de chegada (RF-155). */
        boolean entry(int number);

        void toggleExit(String monitorId);

        void toggleEntry(int number);
    }

    // As cores vêm do tema em uso, lidas a cada desenho, para acompanhar a troca de tema
    // (RF-157).

    /** Borda de saída: os portais. */
    private static Color exitColor() {
        return Appearance.palette().warning();
    }

    /** Borda por onde o ponteiro chega ao computador remoto (RF-155). */
    private static Color arrivalColor() {
        return Appearance.palette().ok();
    }

    /** Monitor fora da escolha de saída ou de chegada. */
    private static Color leftOutFill() {
        Theme.Palette p = Appearance.palette();
        return Theme.Palette.mix(p.surface(), p.foreground(), 0.04);
    }

    /** A cor, translúcida, para a faixa da saída até a chegada. */
    private static Color band(Color c) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), 0x30);
    }

    /** Margem em volta do desenho, em fração do maior lado do conteúdo. */
    private static final double MARGIN = 0.06;

    /** Movimento, em pixels do quadro, a partir do qual um clique passa a ser um arraste. */
    private static final int DRAG_THRESHOLD = 4;

    private final Supplier<List<Monitor>> monitors;
    private final Supplier<PortalEdges> portals;
    private final Choices choices;
    private final Runnable changed;

    /** Avisado quando os monitores remotos em uso mudam; nulo até ser definido. */
    private Runnable screensListener;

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
            Supplier<List<Monitor>> monitors,
            Supplier<PortalEdges> portals,
            Choices choices,
            Runnable changed) {
        super(new BorderLayout(0, 4));
        this.monitors = monitors;
        this.portals = portals;
        this.choices = choices;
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

    /** Quadro da posição, para os testes. */
    JComponent positionCanvas() {
        return positionCanvas;
    }

    /**
     * Centro, no quadro da posição, do monitor remoto de número {@code number}, contado de 1, como
     * desenhado por último; para os testes.
     */
    java.awt.Point remoteCenter(int number) {
        return positionCanvas.center(positionCanvas.drawnRemote.get(number - 1));
    }

    /** Centro, no quadro da posição, do monitor local; para os testes. */
    java.awt.Point localCenter(String id) {
        return positionCanvas.center(
                monitors.get().stream()
                        .filter(m -> m.id().equals(id))
                        .findFirst()
                        .orElseThrow()
                        .box());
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

    /**
     * Telas em uso: as informadas pelo computador remoto ou, sem elas, as configuradas, como estão
     * na edição.
     */
    List<Screen> current() {
        return automatic != null ? automatic : screens;
    }

    /** {@code listener} é avisado quando as telas em uso mudam, como ao adicionar uma. */
    void onScreens(Runnable listener) {
        screensListener = listener;
    }

    private void screensUpdated() {
        if (screensListener != null) {
            screensListener.run();
        }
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
        screensUpdated();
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
        if (automatic == null) {
            screensUpdated();
        }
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

    /** Retângulo com uma margem em volta, em fração do maior lado. */
    static Box grow(Box b, double fraction) {
        int m = (int) Math.round(Math.max(b.w(), b.h()) * fraction);
        return new Box(b.x() - m, b.y() - m, b.w() + 2 * m, b.h() + 2 * m);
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

        /** Ocupa o quadro com {@code area}, centralizada acima de {@code bottom} pixels livres. */
        void fit(Box area, int bottom) {
            double free = getHeight() - 16.0 - bottom;
            scale = Math.min((getWidth() - 16.0) / area.w(), free / area.h());
            offsetX = getWidth() / 2.0 - (area.x() + area.w() / 2.0) * scale;
            offsetY = 8 + free / 2.0 - (area.y() + area.h() / 2.0) * scale;
        }

        java.awt.Point center(Box b) {
            return new java.awt.Point(px(b.x() + b.w() / 2.0), py(b.y() + b.h() / 2.0));
        }

        int px(double x) {
            return (int) Math.round(x * scale + offsetX);
        }

        int py(double y) {
            return (int) Math.round(y * scale + offsetY);
        }

        /** Coordenada do desenho em um ponto do quadro. */
        int worldX(int x) {
            return (int) Math.floor((x - offsetX) / scale);
        }

        int worldY(int y) {
            return (int) Math.floor((y - offsetY) / scale);
        }

        void box(Graphics2D g, Box b, Color fill, String... lines) {
            box(g, b, fill, false, lines);
        }

        /** {@code leftOut}: fora da escolha, esmaecido e com a borda tracejada. */
        void box(Graphics2D g, Box b, Color fill, boolean leftOut, String... lines) {
            int x = px(b.x());
            int y = py(b.y());
            int w = px(b.right()) - x;
            int h = py(b.bottom()) - y;
            Theme.Palette p = Appearance.palette();
            g.setColor(leftOut ? leftOutFill() : fill);
            g.fillRoundRect(x, y, w, h, 6, 6);
            g.setColor(leftOut ? p.muted() : p.border());
            g.setStroke(
                    leftOut
                            ? new BasicStroke(
                                    1,
                                    BasicStroke.CAP_BUTT,
                                    BasicStroke.JOIN_MITER,
                                    10,
                                    new float[] {4, 3},
                                    0)
                            : new BasicStroke(1));
            g.drawRoundRect(x, y, w, h, 6, 6);
            g.setColor(leftOut ? p.muted() : p.foreground());
            int line = g.getFontMetrics().getHeight();
            int top = y + (h - line * lines.length) / 2 + g.getFontMetrics().getAscent();
            for (String s : lines) {
                int width = g.getFontMetrics().stringWidth(s);
                if (width < w - 4 && line * lines.length < h) {
                    g.drawString(s, x + (w - width) / 2, top);
                }
                top += line;
            }
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            // O fundo vem do tema em uso, para acompanhar a troca de tema (RF-157).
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
        /** Ponto do arraste do computador remoto; nulo sem arraste. */
        private java.awt.Point drag;

        /** Onde o botão foi pressionado e o monitor que estava ali, se houver. */
        private java.awt.Point press;

        private Object pressed;

        /** Monitores remotos como desenhados por último, nas coordenadas do desenho. */
        private final List<Box> drawnRemote = new ArrayList<>();

        PositionCanvas() {
            setToolTipText(Texts.get("layoutEditor.legendClick"));
            MouseAdapter mouse =
                    new MouseAdapter() {
                        @Override
                        public void mousePressed(MouseEvent e) {
                            press = e.getPoint();
                            pressed = at(e.getX(), e.getY());
                            if (pressed == null) {
                                dragTo(e); // fora dos monitores, o computador remoto vai até ali
                            }
                        }

                        @Override
                        public void mouseDragged(MouseEvent e) {
                            if (drag != null
                                    || press != null
                                            && press.distance(e.getPoint()) > DRAG_THRESHOLD) {
                                dragTo(e);
                            }
                        }

                        @Override
                        public void mouseReleased(MouseEvent e) {
                            // Um clique sem arraste inclui ou retira o monitor (RF-24 e RF-155).
                            if (drag == null) {
                                switch (pressed) {
                                    case String id -> choices.toggleExit(id);
                                    case Integer number -> choices.toggleEntry(number);
                                    case null, default -> {}
                                }
                            }
                            drag = null;
                            press = null;
                            pressed = null;
                            repaint();
                        }
                    };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private void dragTo(MouseEvent e) {
            drag = e.getPoint();
            Side now = sideAt(e.getX(), e.getY());
            if (now != side) {
                side = now;
                changed.run();
            }
            repaint();
        }

        /**
         * Monitor no ponto do quadro: o número de um remoto, contado de 1, o identificador de um
         * local ou nulo.
         */
        private Object at(int x, int y) {
            int wx = worldX(x);
            int wy = worldY(y);
            for (int i = 0; i < drawnRemote.size(); i++) {
                if (drawnRemote.get(i).contains(wx, wy)) {
                    return i + 1;
                }
            }
            for (Monitor m : monitors.get()) {
                if (m.box().contains(wx, wy)) {
                    return m.id();
                }
            }
            return null;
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
            List<Screen> remote = current();
            Box set = Box.union(remote.stream().map(Screen::box).toList());
            ScreenLayout layout =
                    ScreenLayout.problem(remote) == null ? new ScreenLayout(remote) : null;
            int chosen = 0;
            for (int i = 0; i < remote.size(); i++) {
                chosen |= choices.entry(i + 1) ? 1 << i : 0;
            }
            List<PortalEdges.Edge> exits = portals.get().edges();
            List<Glow.Strip> arrivals =
                    layout == null || chosen == 0 ? List.of() : layout.entryStrips(side, chosen);

            // Um espaço entre os dois computadores, proporcional ao tamanho deles, onde cabe a
            // faixa.
            int gap = Math.max(b.w(), b.h()) / 8;
            int x =
                    switch (side) {
                        case LEFT -> b.x() - set.w() - gap;
                        case RIGHT -> b.right() + gap;
                        default -> b.x() + (b.w() - set.w()) / 2;
                    };
            int y =
                    switch (side) {
                        case UP -> b.y() - set.h() - gap;
                        case DOWN -> b.bottom() + gap;
                        default -> b.y() + (b.h() - set.h()) / 2;
                    };
            // A chegada fica de frente para a saída: os centros dos dois trechos alinhados.
            if (!exits.isEmpty() && !arrivals.isEmpty()) {
                int shift = middle(exits) - middleOfStrips(arrivals);
                if (side.horizontal()) {
                    y = set.y() + shift;
                } else {
                    x = set.x() + shift;
                }
            }
            g.setFont(getFont().deriveFont(11f));
            int legend = 2 * g.getFontMetrics().getHeight() + 4;
            // Durante o arraste, a escala fica parada, para o desenho não fugir do ponteiro.
            if (drag == null) {
                fit(grow(Box.union(List.of(b, new Box(x, y, set.w(), set.h()))), MARGIN), legend);
            } else {
                x = worldX(drag.x) - set.w() / 2;
                y = worldY(drag.y) - set.h() / 2;
            }
            g.setFont(getFont());
            int dx = x - set.x();
            int dy = y - set.y();

            // Monitores locais: os de fora da saída ficam esmaecidos (RF-24). Monitores remotos em
            // uso, na disposição deles: os de fora da chegada ficam esmaecidos (RF-155). Os
            // esmaecidos vêm primeiro, para a faixa da saída até a chegada passar por cima deles.
            drawnRemote.clear();
            for (int i = 0; i < remote.size(); i++) {
                Box o = remote.get(i).box();
                drawnRemote.add(new Box(o.x() + dx, o.y() + dy, o.w(), o.h()));
            }
            for (boolean leftOut : new boolean[] {true, false}) {
                for (Monitor m : monitors.get()) {
                    if (choices.exit(m.id()) != leftOut) {
                        box(g, m.box(), Appearance.palette().canvasLocal(), leftOut, m.shortName());
                    }
                }
                for (int i = 0; i < remote.size(); i++) {
                    if (((chosen & 1 << i) == 0) == leftOut) {
                        remoteBox(g, remote, i, leftOut);
                    }
                }
                if (leftOut) {
                    bands(g, exits, arrivals, dx, dy);
                }
            }

            g.setStroke(new BasicStroke(4, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            g.setColor(exitColor());
            for (PortalEdges.Edge e : exits) {
                int ex = px(exitLine(e));
                int ey = py(exitLine(e));
                if (side.horizontal()) {
                    g.drawLine(ex, py(e.from()), ex, py(e.to()));
                } else {
                    g.drawLine(px(e.from()), ey, px(e.to()), ey);
                }
            }
            // Trechos por onde o ponteiro chega (RF-155).
            g.setColor(arrivalColor());
            for (Glow.Strip strip : arrivals) {
                int line = arrivalLine(strip, dx, dy);
                int shift = side.horizontal() ? dy : dx;
                if (side.horizontal()) {
                    g.drawLine(
                            px(line), py(strip.from() + shift), px(line), py(strip.to() + shift));
                } else {
                    g.drawLine(
                            px(strip.from() + shift), py(line), px(strip.to() + shift), py(line));
                }
            }
            legend(g);
        }

        private void remoteBox(Graphics2D g, List<Screen> remote, int i, boolean leftOut) {
            Screen s = remote.get(i);
            // Em escala pequena, cada linha curta tem mais chance de caber.
            String[] lines =
                    remote.size() == 1
                            ? new String[] {Texts.get("layoutEditor.remote")}
                            : s.primary()
                                    ? new String[] {
                                        Texts.get("layoutEditor.screen", i + 1),
                                        Texts.get("layoutEditor.primaryLine")
                                    }
                                    : new String[] {Texts.get("layoutEditor.screen", i + 1)};
            box(g, drawnRemote.get(i), Appearance.palette().canvasRemote(), leftOut, lines);
        }

        /** Coordenada da borda do monitor local voltada para o computador remoto. */
        private int exitLine(PortalEdges.Edge e) {
            Box m = e.monitor().box();
            return switch (side) {
                case LEFT -> m.x();
                case RIGHT -> m.right();
                case UP -> m.y();
                case DOWN -> m.bottom();
            };
        }

        /** Coordenada, no quadro, da borda de chegada de um monitor remoto. */
        private int arrivalLine(Glow.Strip strip, int dx, int dy) {
            Side back = side.opposite();
            return strip.line()
                    + (back == Side.RIGHT || back == Side.DOWN ? 1 : 0)
                    + (back.horizontal() ? dx : dy);
        }

        private static int middle(List<PortalEdges.Edge> edges) {
            int from = edges.stream().mapToInt(PortalEdges.Edge::from).min().orElse(0);
            int to = edges.stream().mapToInt(PortalEdges.Edge::to).max().orElse(0);
            return (from + to) / 2;
        }

        private static int middleOfStrips(List<Glow.Strip> strips) {
            int from = strips.stream().mapToInt(Glow.Strip::from).min().orElse(0);
            int to = strips.stream().mapToInt(Glow.Strip::to).max().orElse(0);
            return (from + to) / 2;
        }

        /**
         * Liga cada trecho de saída ao conjunto da chegada, na proporção em que o ponteiro chega: o
         * começo de cada trecho leva ao começo da chegada, e o fim, ao fim (RF-155).
         */
        private void bands(
                Graphics2D g,
                List<PortalEdges.Edge> exits,
                List<Glow.Strip> arrivals,
                int dx,
                int dy) {
            if (exits.isEmpty() || arrivals.isEmpty()) {
                return;
            }
            int shift = side.horizontal() ? dy : dx;
            double first = arrivals.stream().mapToInt(Glow.Strip::from).min().orElse(0);
            double extent =
                    Math.max(1, arrivals.stream().mapToInt(Glow.Strip::to).max().orElse(0) - first);
            for (PortalEdges.Edge e : exits) {
                int out = exitLine(e);
                double length = e.to() - e.from();
                for (Glow.Strip s : arrivals) {
                    int in = arrivalLine(s, dx, dy);
                    // Parte da saída que leva a este monitor de chegada.
                    double a = e.from() + (s.from() - first) / extent * length;
                    double z = e.from() + (s.to() - first) / extent * length;
                    double[][] corners = {
                        {out, a}, {out, z}, {in, s.to() + shift}, {in, s.from() + shift}
                    };
                    java.awt.Polygon p = new java.awt.Polygon();
                    for (double[] c : corners) {
                        if (side.horizontal()) {
                            p.addPoint(px(c[0]), py(c[1]));
                        } else {
                            p.addPoint(px(c[1]), py(c[0]));
                        }
                    }
                    java.awt.Point o =
                            side.horizontal()
                                    ? new java.awt.Point(px(out), 0)
                                    : new java.awt.Point(0, py(out));
                    java.awt.Point i =
                            side.horizontal()
                                    ? new java.awt.Point(px(in), 0)
                                    : new java.awt.Point(0, py(in));
                    g.setPaint(
                            new java.awt.GradientPaint(
                                    o, band(exitColor()), i, band(arrivalColor())));
                    g.fillPolygon(p);
                }
            }
        }

        /** Cores das bordas e o que o clique faz, no pé do quadro. */
        private void legend(Graphics2D g) {
            g.setFont(getFont().deriveFont(11f));
            var metrics = g.getFontMetrics();
            int line = metrics.getHeight();
            int top = getHeight() - 2 * line - 2;
            int x = 8;
            for (Object[] item :
                    new Object[][] {
                        {exitColor(), Texts.get("layoutEditor.legendExit")},
                        {arrivalColor(), Texts.get("layoutEditor.legendEntry")}
                    }) {
                int middle = top + line / 2;
                g.setColor((Color) item[0]);
                g.setStroke(new BasicStroke(4, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
                g.drawLine(x, middle, x + 14, middle);
                g.setColor(Appearance.palette().foreground());
                g.drawString((String) item[1], x + 20, top + metrics.getAscent());
                x += 20 + metrics.stringWidth((String) item[1]) + 16;
            }
            String hint = Texts.get("layoutEditor.legendClick");
            if (metrics.stringWidth(hint) < getWidth() - 16) {
                g.setColor(Appearance.palette().muted());
                g.drawString(hint, 8, top + line + metrics.getAscent());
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
                            int x = worldX(e.getX());
                            int y = worldY(e.getY());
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
                                                worldX(e.getX()) - grabX,
                                                worldY(e.getY()) - grabY,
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

        /** Se os demais ficariam separados, o monitor volta para onde estava. */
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
                fit(grow(Box.union(automatic.stream().map(Screen::box).toList()), MARGIN), 0);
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
            // Com vários monitores, sobra um pouco mais de espaço para arrastá-los em volta.
            if (dragged == null) {
                fit(
                        grow(
                                Box.union(screens.stream().map(Screen::box).toList()),
                                screens.size() == 1 ? MARGIN : 2 * MARGIN),
                        0);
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
