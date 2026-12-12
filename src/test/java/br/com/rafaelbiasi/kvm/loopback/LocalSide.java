package br.com.rafaelbiasi.kvm.loopback;

import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.Controller;
import br.com.rafaelbiasi.kvm.core.KeyInput;
import br.com.rafaelbiasi.kvm.core.LocalDesktop;
import br.com.rafaelbiasi.kvm.core.Monitor;
import br.com.rafaelbiasi.kvm.core.Point;
import java.util.List;

/**
 * Computador local dos testes em laço: monitor e ponteiro simulados, como no {@code Bench}, mas no
 * tempo real. O teclado e o mouse deste computador ficam retidos pela blindagem, e o que o usuário
 * faria chega às regras por {@link #move} e {@link #key}. Usado só pela thread de captura, exceto
 * as consultas.
 */
final class LocalSide implements LocalDesktop {
    static final Box MONITOR = new Box(0, 0, 1920, 1080);

    private Controller controller;
    private volatile Point cursor = new Point(960, 540);
    private volatile boolean hidden;
    private volatile int locks;
    private volatile int modifiers;

    void bind(Controller c) {
        controller = c;
        c.monitorsChanged(List.of(new Monitor("\\\\.\\DISPLAY1", MONITOR)));
    }

    /** Mouse comum: o sistema move o ponteiro, limitado ao monitor, se o evento não for retido. */
    boolean move(int dx, int dy) {
        int x = cursor.x() + dx;
        int y = cursor.y() + dy;
        boolean captured = controller.capturing();
        boolean swallowed = controller.onMouseMove(x, y);
        if (captured) {
            // Durante o controle, os deslocamentos vêm do Raw Input.
            controller.onMotion(dx, dy);
        }
        if (!swallowed) {
            cursor = MONITOR.clamp(x, y);
        }
        return swallowed;
    }

    boolean key(int vk, int scan, boolean extended, boolean down) {
        return controller.onKey(new KeyInput(vk, scan, extended, down));
    }

    Point cursorNow() {
        return cursor;
    }

    void place(Point p) {
        cursor = p;
    }

    boolean hidden() {
        return hidden;
    }

    void setLocks(int bits) {
        locks = bits;
    }

    /** Modificadoras pressionadas no computador local, para os atalhos fora do controle. */
    void setModifiers(int bits) {
        modifiers = bits;
    }

    @Override
    public Point cursor() {
        return cursor;
    }

    @Override
    public void moveCursor(Point p) {
        cursor = p;
    }

    @Override
    public void hideCursor() {
        hidden = true;
    }

    @Override
    public void showCursor() {
        hidden = false;
    }

    @Override
    public boolean anythingPressed() {
        return false;
    }

    @Override
    public int modifiersDown() {
        return modifiers;
    }

    @Override
    public int locks() {
        return locks;
    }

    @Override
    public void toggleLocks(int bits) {
        locks ^= bits;
    }

    @Override
    public void captureMotion(boolean on) {}

    @Override
    public void maskModifiers() {}

    @Override
    public List<Stroke> strokesFor(char c) {
        return List.of();
    }

    @Override
    public boolean sessionAvailable() {
        return true;
    }

    @Override
    public String captureProblem() {
        return null;
    }

    @Override
    public long nanoTime() {
        return System.nanoTime();
    }
}
