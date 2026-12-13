package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.JigglePath;
import br.com.rafaelbiasi.kvm.core.Point;
import br.com.rafaelbiasi.kvm.core.Screen;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Folha em que o usuário desenha o movimento automático personalizado (RF-167). A folha tem o
 * tamanho do conjunto dos monitores do computador remoto, que aparecem nela, e um pixel dela é um
 * pixel do computador remoto, em qualquer zoom. Cada desenho é uma forma só, livre ou uma das
 * primitivas, e substitui o anterior; a linha tracejada mostra o que fecha o caminho. As cores vêm
 * do tema em uso (RF-157).
 */
final class JigglePad extends JComponent {
    /** Formas que podem ser desenhadas; uma de cada vez. */
    enum Tool {
        FREEHAND,
        LINE,
        RECTANGLE,
        SQUARE,
        CIRCLE,
        ELLIPSE,
        TRIANGLE,
        DIAMOND,
        STAR;

        String label() {
            return Texts.get("jigglePad.tool." + name().toLowerCase(Locale.ROOT));
        }
    }

    /** Espaço em volta da folha, em pixels da tela. */
    private static final int MARGIN = 32;

    /** Menor distância entre dois pontos do traço livre, em pixels da tela. */
    private static final int MIN_SPACING = 3;

    /** Pontos de um círculo ou de uma elipse. */
    private static final int ROUND_POINTS = 48;

    private static final double MIN_ZOOM = 0.02;
    private static final double MAX_ZOOM = 8;
    private static final double ZOOM_STEP = 1.25;

    /** Espaçamentos da grade, em pixels do computador remoto: o menor que fique visível. */
    private static final int[] GRIDS = {10, 20, 50, 100, 200, 500, 1000, 2000, 5000};

    /** Menor espaço da grade na tela, em pixels. */
    private static final int MIN_GRID = 12;

    private final ScreenLayout layout;
    private final Box sheet;

    /** Pixels da tela por pixel do computador remoto. */
    private double zoom;

    private Tool tool = Tool.FREEHAND;

    /** Pontos da forma, em pixels do computador remoto; o primeiro é o de partida. */
    private List<Point> points = new ArrayList<>();

    private Point anchor = new Point(0, 0);

    /** A forma é fechada, como o quadrado: o lado que volta ao início faz parte dela. */
    private boolean closedShape;

    private Runnable changed = () -> {};
    private Runnable zoomed = () -> {};

    /** {@code current} nulo deixa a folha vazia. */
    JigglePad(ScreenLayout layout, JigglePath current) {
        this.layout = layout;
        this.sheet = layout.bounds();
        this.zoom = fitting(new Dimension(720, 400));
        if (current != null) {
            Box primary = layout.primary().box();
            display(
                    current,
                    new Point(primary.x() + primary.w() / 2, primary.y() + primary.h() / 2));
        }
        MouseAdapter drawing =
                new MouseAdapter() {
                    @Override
                    public void mousePressed(MouseEvent e) {
                        if (!SwingUtilities.isLeftMouseButton(e)) {
                            return;
                        }
                        anchor = model(e);
                        points = new ArrayList<>(List.of(anchor));
                        closedShape = false;
                        repaint();
                        changed.run();
                    }

                    @Override
                    public void mouseDragged(MouseEvent e) {
                        if (!SwingUtilities.isLeftMouseButton(e)) {
                            return;
                        }
                        Point p = model(e);
                        if (tool == Tool.FREEHAND) {
                            if (!points.isEmpty()
                                    && points.getLast().distance(p) * zoom < MIN_SPACING) {
                                return;
                            }
                            points.add(p);
                        } else {
                            points = shape(tool, anchor, p);
                            closedShape = tool != Tool.LINE;
                        }
                        repaint();
                        changed.run();
                    }

                    @Override
                    public void mouseWheelMoved(MouseWheelEvent e) {
                        if ((e.getModifiersEx() & InputEvent.CTRL_DOWN_MASK) != 0) {
                            zoomAt(
                                    e.getPreciseWheelRotation() < 0 ? ZOOM_STEP : 1 / ZOOM_STEP,
                                    e.getPoint());
                            return;
                        }
                        // Sem Ctrl, a roda rola a folha, como em qualquer área com rolagem.
                        JScrollPane scroll =
                                (JScrollPane)
                                        SwingUtilities.getAncestorOfClass(
                                                JScrollPane.class, JigglePad.this);
                        if (scroll != null) {
                            scroll.dispatchEvent(
                                    SwingUtilities.convertMouseEvent(JigglePad.this, e, scroll));
                        }
                    }
                };
        addMouseListener(drawing);
        addMouseMotionListener(drawing);
        addMouseWheelListener(drawing);
    }

    void onChange(Runnable listener) {
        changed = listener;
    }

    void onZoom(Runnable listener) {
        zoomed = listener;
    }

    void tool(Tool t) {
        tool = t;
    }

    void clear() {
        points = new ArrayList<>();
        repaint();
        changed.run();
    }

    /**
     * Mostra {@code path}, escrito pelo usuário, a partir do ponto de partida do desenho atual, ou
     * do centro do monitor principal. Não avisa {@link #onChange}: o texto já é este.
     */
    void display(JigglePath path) {
        Box primary = layout.primary().box();
        display(
                path,
                points.isEmpty()
                        ? new Point(primary.x() + primary.w() / 2, primary.y() + primary.h() / 2)
                        : points.getFirst());
    }

    private void display(JigglePath path, Point start) {
        List<Point> out = new ArrayList<>(List.of(start));
        Point p = start;
        for (Point step : path.steps()) {
            p = new Point(p.x() + step.x(), p.y() + step.y());
            out.add(p);
        }
        points = out;
        closedShape = false;
        repaint();
    }

    /** O desenho como movimento; nulo se ainda não houver um. */
    JigglePath path() {
        return toPath(points);
    }

    double zoom() {
        return zoom;
    }

    /** Espaçamento da grade em uso, em pixels do computador remoto. */
    int grid() {
        for (int g : GRIDS) {
            if (g * zoom >= MIN_GRID) {
                return g;
            }
        }
        return GRIDS[GRIDS.length - 1];
    }

    // ---------------------------------------------------------------- formas

    /**
     * Vértices da forma {@code tool} entre o ponto em que o arraste começou e o atual. Quadrado e
     * círculo usam o maior dos dois lados. As formas fechadas começam no vértice mais próximo do
     * início do arraste.
     */
    static List<Point> shape(Tool tool, Point a, Point b) {
        int dx = b.x() - a.x();
        int dy = b.y() - a.y();
        if (tool == Tool.SQUARE || tool == Tool.CIRCLE) {
            int side = Math.max(Math.abs(dx), Math.abs(dy));
            dx = dx < 0 ? -side : side;
            dy = dy < 0 ? -side : side;
            b = new Point(a.x() + dx, a.y() + dy);
        }
        int left = Math.min(a.x(), b.x());
        int right = Math.max(a.x(), b.x());
        int top = Math.min(a.y(), b.y());
        int bottom = Math.max(a.y(), b.y());
        int midX = (left + right) / 2;
        int midY = (top + bottom) / 2;
        List<Point> out =
                switch (tool) {
                    case FREEHAND -> List.of(a);
                    case LINE -> List.of(a, b);
                    case RECTANGLE, SQUARE ->
                            List.of(a, new Point(b.x(), a.y()), b, new Point(a.x(), b.y()));
                    case CIRCLE, ELLIPSE -> ellipse(a, b);
                    case TRIANGLE ->
                            nearestFirst(
                                    a,
                                    List.of(
                                            new Point(midX, top),
                                            new Point(right, bottom),
                                            new Point(left, bottom)));
                    case DIAMOND ->
                            nearestFirst(
                                    a,
                                    List.of(
                                            new Point(midX, top),
                                            new Point(right, midY),
                                            new Point(midX, bottom),
                                            new Point(left, midY)));
                    case STAR -> nearestFirst(a, star(left, top, right, bottom));
                };
        return distinct(out);
    }

    /**
     * Elipse no retângulo de {@code a} a {@code b}, a partir do ponto dela voltado para {@code a}.
     */
    private static List<Point> ellipse(Point a, Point b) {
        double cx = (a.x() + b.x()) / 2.0;
        double cy = (a.y() + b.y()) / 2.0;
        double rx = Math.abs(b.x() - a.x()) / 2.0;
        double ry = Math.abs(b.y() - a.y()) / 2.0;
        if (rx == 0 || ry == 0) {
            return List.of(a, b);
        }
        double start = Math.atan2((a.y() - cy) / ry, (a.x() - cx) / rx);
        List<Point> out = new ArrayList<>();
        for (int k = 0; k < ROUND_POINTS; k++) {
            double angle = start + 2 * Math.PI * k / ROUND_POINTS;
            out.add(
                    new Point(
                            (int) Math.round(cx + rx * Math.cos(angle)),
                            (int) Math.round(cy + ry * Math.sin(angle))));
        }
        return out;
    }

    /** Estrela de cinco pontas no retângulo, a partir da ponta de cima. */
    private static List<Point> star(int left, int top, int right, int bottom) {
        double cx = (left + right) / 2.0;
        double cy = (top + bottom) / 2.0;
        double rx = (right - left) / 2.0;
        double ry = (bottom - top) / 2.0;
        List<Point> out = new ArrayList<>();
        for (int k = 0; k < 10; k++) {
            double angle = -Math.PI / 2 + Math.PI * k / 5;
            double r = k % 2 == 0 ? 1 : 0.4;
            out.add(
                    new Point(
                            (int) Math.round(cx + r * rx * Math.cos(angle)),
                            (int) Math.round(cy + r * ry * Math.sin(angle))));
        }
        return out;
    }

    /** Os mesmos vértices, na mesma ordem, a partir do mais próximo de {@code a}. */
    private static List<Point> nearestFirst(Point a, List<Point> vertices) {
        int best = 0;
        for (int i = 1; i < vertices.size(); i++) {
            if (vertices.get(i).distance(a) < vertices.get(best).distance(a)) {
                best = i;
            }
        }
        List<Point> out = new ArrayList<>(vertices.subList(best, vertices.size()));
        out.addAll(vertices.subList(0, best));
        return out;
    }

    /** Sem pontos repetidos em seguida, que dariam passos nulos. */
    private static List<Point> distinct(List<Point> in) {
        List<Point> out = new ArrayList<>();
        for (Point p : in) {
            if (out.isEmpty() || !out.getLast().equals(p)) {
                out.add(p);
            }
        }
        if (out.size() > 1 && out.getLast().equals(out.getFirst())) {
            out.removeLast();
        }
        return out;
    }

    /**
     * Passos entre os pontos do desenho (RF-167). Com mais pontos que o limite de passos, como num
     * traço livre longo, eles são espaçados para caber nele. Nulo sem ao menos dois pontos
     * distintos.
     */
    static JigglePath toPath(List<Point> points) {
        if (points.size() < 2) {
            return null;
        }
        double spacing = 0;
        if (points.size() - 1 > JigglePath.MAX_STEPS) {
            double length = 0;
            for (int i = 1; i < points.size(); i++) {
                length += points.get(i).distance(points.get(i - 1));
            }
            spacing = length / (JigglePath.MAX_STEPS - 1);
        }
        List<Point> steps = new ArrayList<>();
        Point last = points.getFirst();
        for (int i = 1; i < points.size() && steps.size() < JigglePath.MAX_STEPS; i++) {
            Point p = points.get(i);
            boolean end = i == points.size() - 1;
            if (p.distance(last) >= spacing || end) {
                int dx = Math.clamp(p.x() - last.x(), -JigglePath.MAX_STEP, JigglePath.MAX_STEP);
                int dy = Math.clamp(p.y() - last.y(), -JigglePath.MAX_STEP, JigglePath.MAX_STEP);
                if (dx != 0 || dy != 0) {
                    steps.add(new Point(dx, dy));
                    last = new Point(last.x() + dx, last.y() + dy);
                }
            }
        }
        return steps.isEmpty() ? null : new JigglePath(steps);
    }

    // ---------------------------------------------------------------- zoom e coordenadas

    private double fitting(Dimension area) {
        double z =
                Math.min(
                        (area.width - 2.0 * MARGIN) / sheet.w(),
                        (area.height - 2.0 * MARGIN) / sheet.h());
        return Math.clamp(z, MIN_ZOOM, MAX_ZOOM);
    }

    /** Toda a folha à vista. */
    void fit() {
        JViewport viewport = viewport();
        if (viewport != null) {
            setZoom(fitting(viewport.getExtentSize()));
            viewport.setViewPosition(new java.awt.Point(0, 0));
        }
    }

    /** Aproxima ou afasta mantendo no lugar o ponto da folha sob {@code at}, na tela. */
    void zoomAt(double factor, java.awt.Point at) {
        JViewport viewport = viewport();
        double mx = (at.x - MARGIN) / zoom;
        double my = (at.y - MARGIN) / zoom;
        java.awt.Point inView =
                viewport == null ? at : SwingUtilities.convertPoint(this, at, viewport);
        setZoom(Math.clamp(zoom * factor, MIN_ZOOM, MAX_ZOOM));
        if (viewport != null) {
            Dimension extent = viewport.getExtentSize();
            Dimension size = getPreferredSize();
            int x = (int) Math.round(MARGIN + mx * zoom) - inView.x;
            int y = (int) Math.round(MARGIN + my * zoom) - inView.y;
            viewport.setViewPosition(
                    new java.awt.Point(
                            Math.clamp(x, 0, Math.max(0, size.width - extent.width)),
                            Math.clamp(y, 0, Math.max(0, size.height - extent.height))));
        }
    }

    /** Aproxima ou afasta em torno do centro da área à vista. */
    void zoomCenter(double factor) {
        JViewport viewport = viewport();
        java.awt.Point center =
                viewport == null
                        ? new java.awt.Point(getWidth() / 2, getHeight() / 2)
                        : SwingUtilities.convertPoint(
                                viewport,
                                new java.awt.Point(
                                        viewport.getWidth() / 2, viewport.getHeight() / 2),
                                this);
        zoomAt(factor, center);
    }

    private void setZoom(double z) {
        zoom = z;
        setSize(getPreferredSize());
        revalidate();
        repaint();
        zoomed.run();
    }

    private JViewport viewport() {
        return getParent() instanceof JViewport v ? v : null;
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(
                (int) Math.ceil(sheet.w() * zoom) + 2 * MARGIN,
                (int) Math.ceil(sheet.h() * zoom) + 2 * MARGIN);
    }

    /** Ponto da folha sob o mouse, sem sair dela. */
    private Point model(MouseEvent e) {
        int x = sheet.x() + (int) Math.round((e.getX() - MARGIN) / zoom);
        int y = sheet.y() + (int) Math.round((e.getY() - MARGIN) / zoom);
        return new Point(
                Math.clamp(x, sheet.x(), sheet.right() - 1),
                Math.clamp(y, sheet.y(), sheet.bottom() - 1));
    }

    private int viewX(double x) {
        return (int) Math.round(MARGIN + (x - sheet.x()) * zoom);
    }

    private int viewY(double y) {
        return (int) Math.round(MARGIN + (y - sheet.y()) * zoom);
    }

    // ---------------------------------------------------------------- desenho

    @Override
    protected void paintComponent(Graphics g) {
        Palette colors = Appearance.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(colors.background());
        g2.fillRect(0, 0, getWidth(), getHeight());

        int x0 = viewX(sheet.x());
        int y0 = viewY(sheet.y());
        int w = viewX(sheet.right()) - x0;
        int h = viewY(sheet.bottom()) - y0;
        // A folha, com uma sombra leve.
        g2.setColor(colors.foreground());
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.12f));
        g2.fillRect(x0 + 4, y0 + 4, w, h);
        g2.setComposite(AlphaComposite.SrcOver);
        g2.setColor(colors.surface());
        g2.fillRect(x0, y0, w, h);

        Graphics2D inside = (Graphics2D) g2.create(x0, y0, w, h);
        inside.translate(-x0, -y0);
        grid(inside, colors);
        screens(inside, colors);
        inside.dispose();

        g2.setColor(colors.muted());
        g2.drawRect(x0, y0, w - 1, h - 1);
        drawing(g2, colors);
        g2.dispose();
    }

    private void grid(Graphics2D g2, Palette colors) {
        int step = grid();
        g2.setColor(colors.muted());
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.15f));
        for (int x = Math.floorDiv(sheet.x(), step) * step; x <= sheet.right(); x += step) {
            g2.drawLine(viewX(x), viewY(sheet.y()), viewX(x), viewY(sheet.bottom()));
        }
        for (int y = Math.floorDiv(sheet.y(), step) * step; y <= sheet.bottom(); y += step) {
            g2.drawLine(viewX(sheet.x()), viewY(y), viewX(sheet.right()), viewY(y));
        }
        g2.setComposite(AlphaComposite.SrcOver);
    }

    /** Os monitores do computador remoto, para dar a escala do desenho. */
    private void screens(Graphics2D g2, Palette colors) {
        List<Screen> screens = layout.screens();
        g2.setFont(getFont() == null ? g2.getFont() : getFont());
        for (int i = 0; i < screens.size(); i++) {
            Box b = screens.get(i).box();
            int x = viewX(b.x());
            int y = viewY(b.y());
            int w = viewX(b.right()) - x;
            int h = viewY(b.bottom()) - y;
            g2.setColor(colors.muted());
            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.55f));
            g2.setStroke(
                    new BasicStroke(
                            1f,
                            BasicStroke.CAP_BUTT,
                            BasicStroke.JOIN_MITER,
                            1f,
                            new float[] {6f, 4f},
                            0f));
            g2.drawRect(x + 2, y + 2, w - 5, h - 5);
            g2.setStroke(new BasicStroke());
            String name =
                    screens.get(i).primary()
                            ? Texts.get("jigglePad.screenPrimary", i + 1)
                            : Texts.get("jigglePad.screen", i + 1);
            g2.drawString(name, x + 8, y + 8 + g2.getFontMetrics().getAscent());
            g2.setComposite(AlphaComposite.SrcOver);
        }
    }

    private void drawing(Graphics2D g2, Palette colors) {
        if (points.isEmpty()) {
            return;
        }
        g2.setColor(colors.accent());
        g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int i = 1; i < points.size(); i++) {
            Point a = points.get(i - 1);
            Point b = points.get(i);
            g2.drawLine(viewX(a.x()), viewY(a.y()), viewX(b.x()), viewY(b.y()));
        }
        Point start = points.getFirst();
        Point end = points.getLast();
        if (!closedShape) {
            // Tracejado: o passo que a aplicação acrescenta para voltar ao início.
            g2.setStroke(
                    new BasicStroke(
                            1.5f,
                            BasicStroke.CAP_ROUND,
                            BasicStroke.JOIN_ROUND,
                            1f,
                            new float[] {4f, 4f},
                            0f));
        }
        g2.drawLine(viewX(end.x()), viewY(end.y()), viewX(start.x()), viewY(start.y()));
        g2.fillOval(viewX(start.x()) - 4, viewY(start.y()) - 4, 8, 8);
    }

    // ---------------------------------------------------------------- janela

    /**
     * Abre a folha com o movimento atual, ou vazia com {@code current} nulo, sobre os monitores
     * {@code layout} do computador remoto; devolve o movimento escolhido, ou nulo se o usuário
     * cancelar.
     */
    static JigglePath ask(Window owner, JigglePath current, ScreenLayout layout) {
        JDialog dialog =
                new JDialog(
                        owner, Texts.get("jigglePad.title"), Dialog.ModalityType.APPLICATION_MODAL);
        JigglePad pad = new JigglePad(layout, current);

        // Formas: uma de cada vez.
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        ButtonGroup group = new ButtonGroup();
        for (Tool t : Tool.values()) {
            JToggleButton b = new JToggleButton(t.label(), t == Tool.FREEHAND);
            b.addActionListener(e -> pad.tool(t));
            group.add(b);
            tools.add(b);
        }

        JScrollPane scroll = new JScrollPane(pad);
        scroll.setPreferredSize(new Dimension(760, 420));
        scroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);

        // Zoom e grade.
        JLabel scale = Appearance.muted(" ");
        Runnable showScale =
                () ->
                        scale.setText(
                                Texts.get(
                                        "jigglePad.scale",
                                        Math.round(pad.zoom() * 100),
                                        pad.grid()));
        pad.onZoom(showScale);
        showScale.run();
        JButton out = new JButton("−");
        out.setToolTipText(Texts.get("jigglePad.zoomOut"));
        out.addActionListener(e -> pad.zoomCenter(1 / ZOOM_STEP));
        JButton in = new JButton("+");
        in.setToolTipText(Texts.get("jigglePad.zoomIn"));
        in.addActionListener(e -> pad.zoomCenter(ZOOM_STEP));
        JButton fit = new JButton(Texts.get("jigglePad.fit"));
        fit.addActionListener(e -> pad.fit());
        JPanel zoomBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        zoomBar.add(out);
        zoomBar.add(in);
        zoomBar.add(fit);
        zoomBar.add(scale);

        // O mesmo movimento em texto, editável: o desenho e o texto acompanham um ao outro.
        JTextArea text = new JTextArea(3, 60);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        JLabel error = new JLabel(" ");
        error.setForeground(Appearance.palette().error());
        JigglePath[] chosen = {null};
        JButton use = Appearance.primary(new JButton(Texts.get("jigglePad.use")));
        boolean[] syncing = {false};
        Consumer<JigglePath> showText =
                p -> {
                    syncing[0] = true;
                    text.setText(p == null ? "" : p.format());
                    syncing[0] = false;
                    error.setText(" ");
                    use.setEnabled(p != null);
                };
        showText.accept(pad.path());
        pad.onChange(() -> showText.accept(pad.path()));
        text.getDocument()
                .addDocumentListener(
                        new DocumentListener() {
                            private void edited() {
                                if (syncing[0]) {
                                    return;
                                }
                                if (text.getText().isBlank()) {
                                    error.setText(" ");
                                    use.setEnabled(false);
                                    return;
                                }
                                try {
                                    pad.display(JigglePath.parse(text.getText()));
                                    error.setText(" ");
                                    use.setEnabled(true);
                                } catch (IllegalArgumentException ex) {
                                    error.setText(ex.getMessage());
                                    use.setEnabled(false);
                                }
                            }

                            @Override
                            public void insertUpdate(DocumentEvent e) {
                                edited();
                            }

                            @Override
                            public void removeUpdate(DocumentEvent e) {
                                edited();
                            }

                            @Override
                            public void changedUpdate(DocumentEvent e) {
                                edited();
                            }
                        });

        use.addActionListener(e -> {
            try {
                chosen[0] = JigglePath.parse(text.getText());
                dialog.dispose();
            } catch (IllegalArgumentException ex) {
                error.setText(ex.getMessage());
            }
        });
        JButton clear = new JButton(Texts.get("jigglePad.clear"));
        clear.addActionListener(e -> pad.clear());
        JButton cancel = new JButton(Texts.get("jigglePad.cancel"));
        cancel.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(clear);
        buttons.add(use);
        buttons.add(cancel);

        JPanel top = new JPanel(new BorderLayout(0, 8));
        JLabel hint = new JLabel(Texts.get("jigglePad.hint"));
        top.add(hint, BorderLayout.NORTH);
        top.add(tools, BorderLayout.CENTER);
        top.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));

        JPanel textPanel = new JPanel(new BorderLayout(0, 4));
        textPanel.add(Appearance.muted(Texts.get("jigglePad.textHelp")), BorderLayout.NORTH);
        textPanel.add(new JScrollPane(text), BorderLayout.CENTER);
        textPanel.add(error, BorderLayout.SOUTH);

        JPanel bottom = new JPanel(new BorderLayout(0, 8));
        bottom.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        bottom.add(zoomBar, BorderLayout.NORTH);
        bottom.add(textPanel, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.SOUTH);

        JPanel content = new JPanel(new BorderLayout());
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 4, 12));
        content.add(top, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.pack();
        pad.fit();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        return chosen[0];
    }
}
