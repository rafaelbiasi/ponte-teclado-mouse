package br.com.rafaelbiasi.kvm.loopback;

import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Point;
import br.com.rafaelbiasi.kvm.core.Screen;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import br.com.rafaelbiasi.kvm.remote.RemoteAgent;
import java.util.ArrayList;
import java.util.List;

/**
 * Computador remoto dos testes em laço. As telas são simuladas, mas o ponteiro só anda com o que o
 * adaptador de fato gerou, visto pelo Raw Input: posição absoluta na tela principal, como no
 * Windows (Anexo A.8), e deslocamentos de 1 pixel por unidade, como com a velocidade central e sem
 * aceleração. O programa do computador remoto ({@link RemoteAgent}) usa estas telas e este
 * ponteiro.
 */
final class VirtualRemote implements RemoteAgent.Desktop {
    /** Clique visto, com a posição do ponteiro naquele momento. */
    record Click(int buttons, Point at) {}

    /** Brilho pedido pelo programa do computador remoto; {@code glow} nulo apaga (RF-150). */
    record Shown(Glow glow, Glow.Look look) {}

    private final List<Message.ScreenInfo> screens;
    private final List<Box> boxes;
    private final Box primary;
    private final Box bounds;
    private final List<Click> clicks = new ArrayList<>();
    private final List<Shown> glows = new ArrayList<>();
    private Point cursor;
    private long events;

    VirtualRemote(ScreenLayout layout) {
        List<Message.ScreenInfo> s = new ArrayList<>();
        int i = 1;
        for (Screen screen : layout.screens()) {
            Box b = screen.box();
            s.add(
                    new Message.ScreenInfo(
                            b.x(),
                            b.y(),
                            b.w(),
                            b.h(),
                            100,
                            screen.primary(),
                            "DISPLAY" + i,
                            "Virtual " + i++));
        }
        screens = List.copyOf(s);
        boxes = layout.screens().stream().map(Screen::box).toList();
        primary = layout.primary().box();
        bounds = layout.bounds();
        cursor = new Point(primary.x() + primary.w() / 2, primary.y() + primary.h() / 2);
    }

    /** Evento do mouse do adaptador. */
    synchronized void mouse(Shield.Mouse m) {
        events++;
        if (m.absolute()) {
            Box area = m.wholeDesktop() ? bounds : primary;
            cursor =
                    new Point(area.x() + scale(m.x(), area.w()), area.y() + scale(m.y(), area.h()));
        } else if (m.x() != 0 || m.y() != 0) {
            cursor = clamp(cursor.x() + m.x(), cursor.y() + m.y());
        }
        int down =
                (m.buttons() & Shield.LEFT_DOWN) != 0
                        ? 1
                        : (m.buttons() & Shield.RIGHT_DOWN) != 0
                                ? 2
                                : (m.buttons() & Shield.MIDDLE_DOWN) != 0 ? 4 : 0;
        if (down != 0) {
            clicks.add(new Click(down, cursor));
        }
        notifyAll();
    }

    /** Como o Windows converte a escala de 0 a 65535 em pixels. */
    private static int scale(int value, int size) {
        return (int) Math.min(size - 1, Math.round(value * (double) size / 65535));
    }

    /** Fora das telas, o ponteiro fica na tela onde estava, como no Windows. */
    private Point clamp(int x, int y) {
        for (Box b : boxes) {
            if (b.contains(x, y)) {
                return new Point(x, y);
            }
        }
        Box current =
                boxes.stream()
                        .filter(b -> b.contains(cursor.x(), cursor.y()))
                        .findFirst()
                        .orElse(primary);
        return current.clamp(x, y);
    }

    /** O mouse ou touchpad do próprio computador remoto move o ponteiro (CA-50). */
    synchronized void nudge(int dx, int dy) {
        cursor = clamp(cursor.x() + dx, cursor.y() + dy);
    }

    synchronized Point position() {
        return cursor;
    }

    synchronized long events() {
        return events;
    }

    synchronized List<Click> clicks() {
        return List.copyOf(clicks);
    }

    synchronized void clearClicks() {
        clicks.clear();
    }

    /** Brilhos pedidos ao computador remoto, em ordem. */
    synchronized List<Shown> glows() {
        return List.copyOf(glows);
    }

    /** Espera o ponteiro parar de receber eventos por {@code quietMillis}. */
    Point settle(long quietMillis, long maxMillis) throws InterruptedException {
        long end = System.nanoTime() + maxMillis * 1_000_000L;
        while (true) {
            long before = events();
            Thread.sleep(quietMillis);
            if (events() == before || System.nanoTime() > end) {
                return position();
            }
        }
    }

    // ---------------------------------------------------------------- RemoteAgent.Desktop

    @Override
    public List<Message.ScreenInfo> screens() {
        return screens;
    }

    @Override
    public Message.Status status() {
        return new Message.Status("Windows (laço)", 10, false, false, false, false);
    }

    @Override
    public synchronized Point cursor() {
        return cursor;
    }

    @Override
    public synchronized void moveCursor(Point p) {
        cursor = p;
    }

    @Override
    public synchronized void glow(Glow glow, Glow.Look look) {
        glows.add(new Shown(glow, look));
    }
}
