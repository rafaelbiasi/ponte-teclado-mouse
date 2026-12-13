package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.Settings;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Computador local e adaptador simulados. */
final class Bench implements LocalDesktop, RemoteSink {
    final Settings settings = new Settings(null);
    final EventLog log = new EventLog();
    final List<Report> sent = new ArrayList<>();

    /** Brilhos pedidos ao computador local, em ordem; nulo apaga (RF-150). */
    final List<Glow> glows = new ArrayList<>();

    /** Aparência de cada brilho de {@link #glows}; nula ao apagar. */
    final List<Glow.Look> looks = new ArrayList<>();

    /** Chegadas destacadas no computador local, cada uma pelo ponto. */
    final List<Point> arrivals = new ArrayList<>();

    final Controller controller;
    Point cursor = new Point(1000, 500);
    boolean hidden;
    boolean pressed;
    int localModifiers;
    int locks = 1;
    int leds = 1;
    boolean session = true;
    boolean healthy = true;
    long now = 1_000_000_000_000L;

    Bench(List<Monitor> monitors, Object... changes) {
        for (int i = 0; i < changes.length; i += 2) {
            set(changes[i], changes[i + 1]);
        }
        controller = new Controller(this, settings, log);
        controller.onGlow(
                new Controller.GlowDisplay() {
                    @Override
                    public void glow(Glow glow, Glow.Look look) {
                        glows.add(glow);
                        looks.add(look);
                    }

                    @Override
                    public void arrived(Side side, Box screen, Point at, int rgb) {
                        arrivals.add(at);
                    }
                });
        controller.monitorsChanged(monitors);
        controller.attach(this);
    }

    Bench(Object... changes) {
        this(List.of(monitor("A", 0, 0, 1920, 1080)), changes);
    }

    static Monitor monitor(String id, int x, int y, int w, int h) {
        return new Monitor(id, new Box(x, y, w, h));
    }

    @SuppressWarnings("unchecked")
    void set(Object setting, Object value) {
        try {
            settings.set((Setting<Object>) setting, value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Mouse comum: o sistema move o ponteiro, limitado às telas, se o evento não for retido. */
    boolean move(int dx, int dy) {
        int x = cursor.x() + dx;
        int y = cursor.y() + dy;
        boolean captured = controller.capturing();
        boolean swallowed = controller.onMouseMove(x, y);
        if (captured) {
            controller.onMotion(dx, dy);
        }
        if (swallowed) {
            return true;
        }
        Monitor current =
                controller.monitors().stream()
                        .filter(m -> m.box().contains(cursor.x(), cursor.y()))
                        .findFirst()
                        .orElseThrow();
        cursor =
                controller.monitors().stream().anyMatch(m -> m.box().contains(x, y))
                        ? new Point(x, y)
                        : current.box().clamp(x, y);
        return false;
    }

    boolean key(int vk, int scan, boolean down) {
        return controller.onKey(new KeyInput(vk, scan, false, down));
    }

    void hotkeyDown(int vk, int scan) {
        key(0xA2, 0x1D, true);
        key(0xA4, 0x38, true);
        key(0xA0, 0x2A, true);
        localModifiers = Hotkey.CTRL | Hotkey.ALT | Hotkey.SHIFT;
        pressed = !controller.capturing();
        key(vk, scan, true);
    }

    void hotkeyUp(int vk, int scan) {
        key(vk, scan, false);
        key(0xA2, 0x1D, false);
        key(0xA4, 0x38, false);
        key(0xA0, 0x2A, false);
        localModifiers = 0;
        pressed = false;
        controller.settle();
    }

    /** Brilho mostrado agora no computador local; nulo se apagado. */
    Glow glow() {
        return glows.isEmpty() ? null : glows.getLast();
    }

    Report last() {
        return sent.getLast();
    }

    /** Nenhum botão pressionado em nenhum dos tipos de mensagem. */
    boolean buttonsReleased() {
        int absolute = 0;
        int relative = 0;
        for (Report r : sent) {
            if (r instanceof Report.Absolute a) {
                absolute = a.buttons();
            } else if (r instanceof Report.Relative d) {
                relative = d.buttons();
            }
        }
        return absolute == 0 && relative == 0;
    }

    Report.Keyboard lastKeyboard() {
        return (Report.Keyboard)
                sent.stream()
                        .filter(Report.Keyboard.class::isInstance)
                        .reduce((a, b) -> b)
                        .orElseThrow();
    }

    void advance(long millis) {
        now += millis * 1_000_000;
        controller.tick();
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
        return pressed;
    }

    @Override
    public int modifiersDown() {
        return localModifiers;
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
    public int leds() {
        return leds;
    }

    @Override
    public void captureMotion(boolean on) {}

    @Override
    public void maskModifiers() {}

    @Override
    public List<Stroke> strokesFor(char c) {
        return c == '?' ? List.of(new Stroke(0x02, 0x87)) : List.of();
    }

    @Override
    public boolean sessionAvailable() {
        return session;
    }

    @Override
    public String captureProblem() {
        return null;
    }

    @Override
    public long nanoTime() {
        return now;
    }

    @Override
    public boolean healthy() {
        return healthy;
    }

    @Override
    public boolean send(List<? extends Report> reports) {
        if (healthy) {
            sent.addAll(reports);
        }
        return healthy;
    }

    /** Resumo que o adaptador simulado informa na próxima consulta (RF-133). */
    MotionTimes.Summary motionTimes;

    @Override
    public MotionTimes.Summary takeMotionTimes() {
        MotionTimes.Summary m = motionTimes;
        motionTimes = null;
        return m;
    }

    @Override
    public int relativeBacklog() {
        return 0;
    }
}
