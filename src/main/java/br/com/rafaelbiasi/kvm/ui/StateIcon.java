package br.com.rafaelbiasi.kvm.ui;

import br.com.rafaelbiasi.kvm.core.ControlState;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/** Ícone que distingue, por cor e forma, os estados e a situação dos portais (RF-88). */
final class StateIcon {
    static final Color GRAY = new Color(0x6B7280);
    static final Color GREEN = new Color(0x15803D);
    static final Color BLUE = new Color(0x1D4ED8);
    static final Color RED = new Color(0xB91C1C);

    private StateIcon() {}

    static Color color(ControlState state) {
        return switch (state) {
            case DISCONNECTED -> GRAY;
            case LOCAL -> GREEN;
            case REMOTE -> BLUE;
            case FAILED -> RED;
        };
    }

    /**
     * Círculo vazado, monitor (cheio se armado), seta e X, respectivamente, nas cores da bandeja,
     * que não mudam com o tema.
     */
    static BufferedImage draw(ControlState state, boolean armed, int size) {
        return draw(state, armed, size, color(state));
    }

    /** O mesmo desenho, em outra cor, como a do estado no tema em uso (RF-157). */
    static BufferedImage draw(ControlState state, boolean armed, int size, Color color) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(size / 32.0, size / 32.0);
        g.setColor(color);
        g.setStroke(new BasicStroke(5, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (state) {
            case DISCONNECTED -> g.draw(new Ellipse2D.Double(5, 5, 22, 22));
            case LOCAL -> {
                RoundRectangle2D screen = new RoundRectangle2D.Double(4, 5, 24, 18, 5, 5);
                g.draw(screen);
                if (armed) {
                    g.fill(screen);
                }
                g.drawLine(11, 29, 21, 29);
            }
            case REMOTE -> {
                Path2D arrow = new Path2D.Double();
                arrow.moveTo(7, 4);
                arrow.lineTo(27, 16);
                arrow.lineTo(7, 28);
                arrow.closePath();
                g.fill(arrow);
                g.draw(arrow);
            }
            case FAILED -> {
                g.drawLine(6, 6, 26, 26);
                g.drawLine(26, 6, 6, 26);
            }
        }
        g.dispose();
        return image;
    }
}
