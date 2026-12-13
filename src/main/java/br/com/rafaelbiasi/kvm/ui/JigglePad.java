package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.core.JigglePath;
import br.com.rafaelbiasi.kvm.core.Point;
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
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Quadro em que o usuário desenha o movimento automático personalizado (RF-167). Um pixel do quadro
 * é um pixel do computador remoto; a linha tracejada mostra o que fecha o caminho. As cores vêm do
 * tema em uso (RF-157).
 */
final class JigglePad extends JComponent {
    private static final int WIDTH = 360;
    private static final int HEIGHT = 240;
    private static final int GRID = 10;

    /** Menor distância entre dois pontos guardados, em pixels. */
    private static final int MIN_SPACING = 3;

    /** Pontos do traço, em coordenadas do quadro; o primeiro é o de partida. */
    private final List<Point> points = new ArrayList<>();

    private Runnable changed = () -> {};

    /** {@code current} nulo deixa o quadro vazio. */
    JigglePad(JigglePath current) {
        Dimension size = new Dimension(WIDTH, HEIGHT);
        setPreferredSize(size);
        setMinimumSize(size);
        if (current != null) {
            // O movimento atual, a partir do centro, até o usuário desenhar outro.
            Point p = new Point(WIDTH / 2, HEIGHT / 2);
            points.add(p);
            for (Point step : current.steps()) {
                p = new Point(p.x() + step.x(), p.y() + step.y());
                points.add(p);
            }
        }
        MouseAdapter drawing =
                new MouseAdapter() {
                    @Override
                    public void mousePressed(MouseEvent e) {
                        points.clear();
                        points.add(inside(e));
                        repaint();
                        changed.run();
                    }

                    @Override
                    public void mouseDragged(MouseEvent e) {
                        Point p = inside(e);
                        if (points.isEmpty() || points.getLast().distance(p) >= MIN_SPACING) {
                            points.add(p);
                            repaint();
                            changed.run();
                        }
                    }
                };
        addMouseListener(drawing);
        addMouseMotionListener(drawing);
    }

    private static Point inside(MouseEvent e) {
        return new Point(Math.clamp(e.getX(), 0, WIDTH - 1), Math.clamp(e.getY(), 0, HEIGHT - 1));
    }

    void onChange(Runnable listener) {
        changed = listener;
    }

    void clear() {
        points.clear();
        repaint();
        changed.run();
    }

    /** O traço como movimento; nulo se ainda não houver um. */
    JigglePath path() {
        return toPath(points);
    }

    /**
     * Passos entre os pontos do traço, espaçados para caber no limite de passos (RF-167). Nulo sem
     * ao menos dois pontos distintos.
     */
    static JigglePath toPath(List<Point> points) {
        if (points.size() < 2) {
            return null;
        }
        double length = 0;
        for (int i = 1; i < points.size(); i++) {
            length += points.get(i).distance(points.get(i - 1));
        }
        double spacing = Math.max(MIN_SPACING, length / (JigglePath.MAX_STEPS - 1));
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

    @Override
    protected void paintComponent(Graphics g) {
        Palette colors = Appearance.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(colors.surface());
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.setColor(colors.muted());
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.25f));
        for (int x = GRID; x < getWidth(); x += GRID) {
            g2.drawLine(x, 0, x, getHeight());
        }
        for (int y = GRID; y < getHeight(); y += GRID) {
            g2.drawLine(0, y, getWidth(), y);
        }
        g2.setComposite(AlphaComposite.SrcOver);
        if (!points.isEmpty()) {
            g2.setColor(colors.accent());
            g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int i = 1; i < points.size(); i++) {
                Point a = points.get(i - 1);
                Point b = points.get(i);
                g2.drawLine(a.x(), a.y(), b.x(), b.y());
            }
            Point start = points.getFirst();
            Point end = points.getLast();
            g2.setStroke(
                    new BasicStroke(
                            1.5f,
                            BasicStroke.CAP_ROUND,
                            BasicStroke.JOIN_ROUND,
                            1f,
                            new float[] {4f, 4f},
                            0f));
            g2.drawLine(end.x(), end.y(), start.x(), start.y());
            g2.fillOval(start.x() - 4, start.y() - 4, 8, 8);
        }
        g2.dispose();
    }

    /**
     * Abre o quadro com o movimento atual, ou vazio com {@code current} nulo; devolve o desenhado,
     * ou nulo se o usuário cancelar.
     */
    static JigglePath ask(Window owner, JigglePath current) {
        JDialog dialog =
                new JDialog(
                        owner, Texts.get("jigglePad.title"), Dialog.ModalityType.APPLICATION_MODAL);
        JigglePad pad = new JigglePad(current);
        pad.setBorder(BorderFactory.createLineBorder(Appearance.palette().muted()));
        JLabel hint = new JLabel(Texts.get("jigglePad.hint", GRID));
        hint.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
        JigglePath[] chosen = {null};
        JButton use = Appearance.primary(new JButton(Texts.get("jigglePad.use")));
        JButton clear = new JButton(Texts.get("jigglePad.clear"));
        JButton cancel = new JButton(Texts.get("jigglePad.cancel"));
        use.setEnabled(pad.path() != null);
        pad.onChange(() -> use.setEnabled(pad.path() != null));
        use.addActionListener(e -> {
            chosen[0] = pad.path();
            dialog.dispose();
        });
        clear.addActionListener(e -> pad.clear());
        cancel.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(clear);
        buttons.add(use);
        buttons.add(cancel);
        JPanel content = new JPanel(new BorderLayout());
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 4, 12));
        content.add(hint, BorderLayout.NORTH);
        content.add(pad, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(use);
        dialog.pack();
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        return chosen[0];
    }
}
