package br.com.rafaelbiasi.kvm.loopback;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HMODULE;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser;
import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import org.opentest4j.TestAbortedException;

/**
 * Blindagem dos testes em laço. Com as duas pontas do cabo neste computador, o que o adaptador
 * digita e clica chega a ele como entrada física. Enquanto a blindagem está ativa:
 *
 * <ul>
 *   <li>ganchos de teclado e de mouse retêm toda entrada, do adaptador, do usuário ou de outros
 *       programas, e registram as teclas para conferência;
 *   <li>o Raw Input, que o Windows entrega mesmo com os ganchos retendo o mouse, informa os
 *       movimentos, botões e rodas do adaptador, reconhecido pelo fabricante (VID 1A86);
 *   <li>uma janela escura cobre todas as telas e fica em primeiro plano: o que escapasse dos
 *       ganchos chegaria a ela, não aos programas abertos;
 *   <li>Esc, pressionado pelo usuário, cancela. O adaptador nunca envia Esc ({@code FrameGuard});
 *   <li>uma vigia cancela se os ganchos deixarem de responder, se a janela perder o primeiro plano
 *       ou se o tempo máximo passar.
 * </ul>
 *
 * <p>Ctrl+Alt+Del continua funcionando, como em qualquer programa: com o Gerenciador de Tarefas, o
 * processo pode ser finalizado, e os ganchos acabam com ele.
 */
final class Shield implements AutoCloseable {
    /** Tecla vista pelo gancho. */
    record Key(int vk, int scan, boolean extended, boolean down, long nanos) {
        /** Criada pelo próprio Windows, como o Ctrl do AltGr. */
        boolean synthetic() {
            return (scan & 0x200) != 0;
        }

        /** Tecla física: scan code e 0x100 se estendida. */
        int id() {
            return scan & 0xFF | (extended ? 0x100 : 0);
        }

        @Override
        public String toString() {
            return String.format("%s%03X%s", down ? "+" : "-", id(), vk == 0x13 ? "(Pause)" : "");
        }
    }

    /** Evento do mouse do adaptador, pelo Raw Input. */
    record Mouse(int flags, int buttons, int wheel, int x, int y, long nanos) {
        boolean absolute() {
            return (flags & 1) != 0;
        }

        boolean wholeDesktop() {
            return (flags & 2) != 0;
        }
    }

    static final int LEFT_DOWN = 0x1;
    static final int LEFT_UP = 0x2;
    static final int RIGHT_DOWN = 0x4;
    static final int RIGHT_UP = 0x8;
    static final int MIDDLE_DOWN = 0x10;
    static final int MIDDLE_UP = 0x20;
    static final int WHEEL = 0x400;

    private static final long MILLI = 1_000_000L;
    private static final int WM_INPUT = 0x00FF;
    private static final int WM_STOP = 0x8001;
    private static final int HEADER = 24;
    private static final String TITLE = "Ponte de Teclado e Mouse: testes em laço";

    /** Entradas da própria bancada que passam: as travas e a tomada do primeiro plano. */
    private static final long OWN = new SecureRandom().nextLong();

    /** Sondas da vigia: conferem que os ganchos respondem e são retidas. */
    private static final long PROBE = OWN ^ 0x5DEECE66DL;

    private final long limitNanos;
    private final long startNanos = System.nanoTime();
    private final List<Key> keyLog = new ArrayList<>();
    private final List<Mouse> mouseLog = new ArrayList<>();
    private final LinkedBlockingQueue<Mouse> mice = new LinkedBlockingQueue<>();
    private final List<Consumer<Mouse>> mouseListeners = new CopyOnWriteArrayList<>();
    private final List<Runnable> onCancel = new CopyOnWriteArrayList<>();
    private final List<JFrame> frames = new ArrayList<>();
    private final List<JLabel> labels = new ArrayList<>();
    private final List<Pointer> windows = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService vigia =
            Executors.newSingleThreadScheduledExecutor(
                    r -> Thread.ofPlatform().daemon().name("blindagem-vigia").unstarted(r));
    private final Thread dispatcher;
    private final Host host = new Host();

    private volatile String reason;
    private volatile String status = "";
    private volatile boolean passLocks;
    private volatile boolean closed;

    // Vigia: sondas e primeiro plano.
    private volatile long probeSent;
    private volatile long keyProbeSeen;
    private volatile long mouseProbeSeen;
    private int probeDirection = 1;
    private long foregroundLost;

    private Shield(long limitNanos) {
        this.limitNanos = limitNanos;
        dispatcher =
                Thread.ofPlatform()
                        .daemon()
                        .name("blindagem-mouse")
                        .unstarted(() -> {
                            try {
                                while (!closed) {
                                    Mouse m = mice.poll(100, TimeUnit.MILLISECONDS);
                                    if (m == null) {
                                        continue;
                                    }
                                    mouseListeners.forEach(l -> l.accept(m));
                                    synchronized (mouseLog) {
                                        mouseLog.add(m);
                                        mouseLog.notifyAll();
                                    }
                                }
                            } catch (InterruptedException e) {
                                // Encerrando.
                            }
                        });
    }

    /**
     * Cobre as telas, toma o primeiro plano e só então instala os ganchos. Se o Windows não der o
     * primeiro plano, pede um clique na janela, antes dos ganchos.
     */
    static Shield start(long limitSeconds) throws Exception {
        Shield s = new Shield(limitSeconds * 1_000 * MILLI);
        try {
            s.begin();
            return s;
        } catch (Exception | Error e) {
            s.close();
            throw e;
        }
    }

    private void begin() throws Exception {
        SwingUtilities.invokeAndWait(this::showOverlay);
        if (!awaitForeground(2_000)) {
            status("Clique nesta janela para começar.");
            if (!awaitForeground(60_000)) {
                throw new TestAbortedException(
                        "A janela da bancada não ficou em primeiro plano; nada foi enviado.");
            }
        }
        if (reason != null) {
            throw new TestAbortedException("Cancelado antes do início: " + reason);
        }
        host.thread.start();
        host.started.get(5, TimeUnit.SECONDS);
        dispatcher.start();
        vigia.scheduleAtFixedRate(this::watch, 100, 100, TimeUnit.MILLISECONDS);
        status("Preparando.");
    }

    // ---------------------------------------------------------------- consultas e controle

    /** Motivo do cancelamento, ou {@code null}. */
    String cancelled() {
        return reason;
    }

    /** Interrompe o teste em andamento e os seguintes, se houve cancelamento. */
    void check() {
        String r = reason;
        if (r != null) {
            throw new TestAbortedException("Cancelado: " + r);
        }
    }

    /** Executado uma vez, em outra thread, no cancelamento. */
    void onCancel(Runnable r) {
        onCancel.add(r);
    }

    void cancel(String why) {
        synchronized (this) {
            if (reason != null) {
                return;
            }
            reason = why;
        }
        Thread.ofPlatform()
                .name("cancelamento")
                .start(() -> {
                    for (Runnable r : onCancel) {
                        try {
                            r.run();
                        } catch (RuntimeException e) {
                            e.printStackTrace();
                        }
                    }
                });
        status("Cancelado: " + why + ". Soltando o adaptador.");
        synchronized (keyLog) {
            keyLog.notifyAll();
        }
        synchronized (mouseLog) {
            mouseLog.notifyAll();
        }
    }

    /** Texto mostrado na janela da bancada. */
    void status(String text) {
        status = text;
        SwingUtilities.invokeLater(() -> labels.forEach(l -> l.setText(html())));
    }

    /** Deixa passar Num, Caps e Scroll Lock, para que as travas mudem de fato (CA-39). */
    void passLocks(boolean on) {
        passLocks = on;
    }

    /** Travas ligadas neste computador. Bits 0 a 2: Num, Caps e Scroll Lock. */
    static int locks() {
        return Native32.GetKeyState(0x90) & 1
                | (Native32.GetKeyState(0x14) & 1) << 1
                | (Native32.GetKeyState(0x91) & 1) << 2;
    }

    /** Inverte as travas indicadas neste computador, por entradas que a blindagem deixa passar. */
    static void toggleLocks(int bits) {
        Pointer own = Pointer.createConstant(OWN);
        int[][] keys = {{0x90, 0x45, 1}, {0x14, 0x3A, 0}, {0x91, 0x46, 0}};
        for (int i = 0; i < 3; i++) {
            if ((bits & 1 << i) != 0) {
                int[] k = keys[i];
                Native32.keybd_event((byte) k[0], (byte) k[1], k[2], own);
                Native32.keybd_event((byte) k[0], (byte) k[1], k[2] | 2, own);
            }
        }
    }

    // ---------------------------------------------------------------- teclas e mouse vistos

    void clearKeys() {
        synchronized (keyLog) {
            keyLog.clear();
        }
    }

    /** Espera até {@code done} aceitar as teclas vistas, sem as repetições e as sintéticas. */
    List<Key> awaitKeys(Predicate<List<Key>> done, long millis) throws InterruptedException {
        long end = System.nanoTime() + millis * MILLI;
        synchronized (keyLog) {
            while (true) {
                check();
                List<Key> seen = withoutRepeats(keyLog);
                long left = (end - System.nanoTime()) / MILLI;
                if (done.test(seen) || left <= 0) {
                    return seen;
                }
                keyLog.wait(left);
            }
        }
    }

    /** O Windows repete a tecla mantida pressionada; só a primeira descida interessa. */
    static List<Key> withoutRepeats(List<Key> keys) {
        List<Key> out = new ArrayList<>();
        Set<Integer> down = new HashSet<>();
        for (Key k : keys) {
            if (k.synthetic()) {
                continue;
            }
            if (k.down() && !down.add(k.id())) {
                continue;
            }
            if (!k.down()) {
                down.remove(k.id());
            }
            out.add(k);
        }
        return out;
    }

    void onMouse(Consumer<Mouse> listener) {
        mouseListeners.add(listener);
    }

    void clearMouse() {
        synchronized (mouseLog) {
            mouseLog.clear();
        }
    }

    List<Mouse> awaitMouse(Predicate<List<Mouse>> done, long millis) throws InterruptedException {
        long end = System.nanoTime() + millis * MILLI;
        synchronized (mouseLog) {
            while (true) {
                check();
                List<Mouse> seen = List.copyOf(mouseLog);
                long left = (end - System.nanoTime()) / MILLI;
                if (done.test(seen) || left <= 0) {
                    return seen;
                }
                mouseLog.wait(left);
            }
        }
    }

    // ---------------------------------------------------------------- janela

    private String html() {
        String s = status.replace("&", "&amp;").replace("<", "&lt;");
        return "<html><div style='text-align:center'><b>"
                + TITLE
                + "</b><br><br>O teclado e o mouse deste computador estão bloqueados durante os"
                + " testes.<br>Pressione <b>Esc</b> para cancelar.<br><br>"
                + s
                + "</div></html>";
    }

    private void showOverlay() {
        GraphicsDevice main =
                GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
        List<GraphicsDevice> devices =
                new ArrayList<>(
                        List.of(
                                GraphicsEnvironment.getLocalGraphicsEnvironment()
                                        .getScreenDevices()));
        devices.remove(main);
        devices.addFirst(main);
        for (GraphicsDevice d : devices) {
            JFrame f = new JFrame(TITLE, d.getDefaultConfiguration());
            f.setUndecorated(true);
            f.setAlwaysOnTop(true);
            f.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
            f.setBounds(d.getDefaultConfiguration().getBounds());
            f.getContentPane().setBackground(new Color(16, 20, 28));
            JLabel l = new JLabel(html(), SwingConstants.CENTER);
            l.setForeground(new Color(235, 238, 245));
            l.setFont(new Font(Font.DIALOG, Font.PLAIN, 22));
            f.add(l);
            f.setOpacity(0.9f);
            // Antes dos ganchos, Esc chega à janela.
            f.addKeyListener(
                    new KeyAdapter() {
                        @Override
                        public void keyPressed(KeyEvent e) {
                            if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                                cancel("Esc pressionado");
                            }
                        }
                    });
            f.setVisible(true);
            frames.add(f);
            labels.add(l);
            windows.add(Native.getWindowPointer(f));
        }
    }

    private boolean ours(Pointer window) {
        return window != null && windows.contains(window);
    }

    private boolean awaitForeground(long millis) throws InterruptedException {
        long end = System.nanoTime() + millis * MILLI;
        long nextTry = 0;
        while (System.nanoTime() < end) {
            if (reason != null) {
                return false;
            }
            if (ours(Native32.GetForegroundWindow())) {
                return true;
            }
            if (System.nanoTime() >= nextTry && millis <= 2_000) {
                nextTry = System.nanoTime() + 300 * MILLI;
                takeForeground();
            }
            Thread.sleep(50);
        }
        return false;
    }

    /**
     * O Windows só dá o primeiro plano a quem recebeu a última entrada: uma tecla sem função, da
     * própria bancada, basta.
     */
    private void takeForeground() {
        Pointer own = Pointer.createConstant(OWN);
        Native32.keybd_event((byte) 0xE8, (byte) 0, 0, own);
        Native32.keybd_event((byte) 0xE8, (byte) 0, 2, own);
        if (!windows.isEmpty()) {
            Native32.SetForegroundWindow(windows.getFirst());
        }
        SwingUtilities.invokeLater(() -> {
            if (!frames.isEmpty()) {
                frames.getFirst().toFront();
                frames.getFirst().requestFocus();
            }
        });
    }

    // ---------------------------------------------------------------- vigia

    private void watch() {
        try {
            if (reason != null || closed) {
                return;
            }
            long now = System.nanoTime();
            if (now - startNanos > limitNanos) {
                cancel("tempo máximo dos testes");
                return;
            }
            boolean seen = keyProbeSeen >= probeSent && mouseProbeSeen >= probeSent;
            if (seen && now - probeSent >= 250 * MILLI) {
                probeSent = now;
                Pointer probe = Pointer.createConstant(PROBE);
                Native32.keybd_event((byte) 0xE8, (byte) 0, 0, probe);
                Native32.keybd_event((byte) 0xE8, (byte) 0, 2, probe);
                // Retido pelo gancho; se ele tiver parado, o ponteiro anda e volta na sonda
                // seguinte. Com 1 unidade, a aceleração do ponteiro pode não gerar evento.
                Native32.mouse_event(1, 10 * probeDirection, 0, 0, probe);
                probeDirection = -probeDirection;
            } else if (!seen && now - probeSent > 1_000 * MILLI) {
                cancel("os ganchos deixaram de responder");
                return;
            }
            if (ours(Native32.GetForegroundWindow())) {
                foregroundLost = 0;
            } else if (foregroundLost == 0) {
                foregroundLost = now;
                takeForeground();
            } else if (now - foregroundLost > 1_500 * MILLI) {
                cancel("a janela da bancada saiu do primeiro plano");
            } else {
                takeForeground();
            }
        } catch (RuntimeException e) {
            cancel("erro na vigia: " + e);
        }
    }

    // ---------------------------------------------------------------- encerramento

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        vigia.shutdownNow();
        HWND w = host.window;
        if (w != null) {
            User32.INSTANCE.PostMessage(w, WM_STOP, new WPARAM(0), new LPARAM(0));
            try {
                host.thread.join(2_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        dispatcher.interrupt();
        try {
            SwingUtilities.invokeAndWait(() -> frames.forEach(JFrame::dispose));
        } catch (Exception e) {
            // Encerrando.
        }
    }

    // ---------------------------------------------------------------- thread dos ganchos

    /** Só registra e retém: o Windows desfaz ganchos que demoram a responder. */
    private final class Host {
        final CompletableFuture<Void> started = new CompletableFuture<>();
        final Thread thread = new Thread(this::run, "blindagem");
        final Native32.HookProc keyboardProc = this::keyboard;
        final Native32.HookProc mouseProc = this::mouse;
        final WinUser.WindowProc windowProc = this::message;
        final Memory raw = new Memory(1024);
        final Memory rawSize = new Memory(4);
        final Map<Long, Boolean> adapterDevices = new HashMap<>();
        volatile HWND window;
        Pointer keyboardHook;
        Pointer mouseHook;

        // Detecção do gancho do mouse desfeito: movimentos do adaptador sem passar por ele.
        long lastHookMouse = System.nanoTime();
        int rawSinceHook;

        Host() {
            thread.setDaemon(true);
            thread.setPriority(Thread.MAX_PRIORITY);
        }

        void run() {
            HWND created = null;
            try {
                Native32.SetThreadDpiAwarenessContext(Pointer.createConstant(-4L));
                HMODULE instance = Kernel32.INSTANCE.GetModuleHandle(null);
                WinUser.WNDCLASSEX type = new WinUser.WNDCLASSEX();
                type.hInstance = instance;
                type.lpszClassName = "PonteTecladoMouse.Laco";
                type.lpfnWndProc = windowProc;
                User32.INSTANCE.RegisterClassEx(type);
                created =
                        User32.INSTANCE.CreateWindowEx(
                                0,
                                type.lpszClassName,
                                type.lpszClassName,
                                0,
                                0,
                                0,
                                0,
                                0,
                                null,
                                null,
                                instance,
                                null);
                if (created == null) {
                    throw new IOException("sem janela de mensagens: " + Native.getLastError());
                }
                window = created;
                Memory device = new Memory(16);
                device.setShort(0, (short) 1);
                device.setShort(2, (short) 2);
                device.setInt(4, 0x100); // RIDEV_INPUTSINK
                device.setPointer(8, created.getPointer());
                if (!Native32.RegisterRawInputDevices(device, 1, 16)) {
                    throw new IOException("Raw Input recusado: " + Native.getLastError());
                }
                keyboardHook =
                        Native32.SetWindowsHookExW(
                                Native32.WH_KEYBOARD_LL, keyboardProc, instance.getPointer(), 0);
                mouseHook =
                        Native32.SetWindowsHookExW(
                                Native32.WH_MOUSE_LL, mouseProc, instance.getPointer(), 0);
                if (keyboardHook == null || mouseHook == null) {
                    throw new IOException("ganchos recusados: " + Native.getLastError());
                }
                started.complete(null);
                WinUser.MSG msg = new WinUser.MSG();
                while (User32.INSTANCE.GetMessage(msg, null, 0, 0) > 0) {
                    User32.INSTANCE.DispatchMessage(msg);
                }
            } catch (Throwable e) {
                if (!started.completeExceptionally(e)) {
                    cancel("erro na blindagem: " + e);
                }
            } finally {
                if (keyboardHook != null) {
                    Native32.UnhookWindowsHookEx(keyboardHook);
                }
                if (mouseHook != null) {
                    Native32.UnhookWindowsHookEx(mouseHook);
                }
                Memory device = new Memory(16);
                device.setShort(0, (short) 1);
                device.setShort(2, (short) 2);
                device.setInt(4, 0x1); // RIDEV_REMOVE
                device.setPointer(8, null);
                Native32.RegisterRawInputDevices(device, 1, 16);
                if (created != null) {
                    User32.INSTANCE.DestroyWindow(created);
                }
                window = null;
            }
        }

        long keyboard(int code, long wParam, Pointer p) {
            if (code != 0) {
                return Native32.CallNextHookEx(null, code, wParam, p);
            }
            long extra = p.getLong(16);
            if (extra == PROBE) {
                keyProbeSeen = System.nanoTime();
                return 1;
            }
            if (extra == OWN) {
                return Native32.CallNextHookEx(null, code, wParam, p);
            }
            int vk = p.getInt(0);
            int scan = p.getInt(4);
            int flags = p.getInt(8);
            boolean down = (flags & 0x80) == 0;
            boolean injected = (flags & 0x10) != 0;
            if (!injected) {
                if (down && (vk == 0x1B || scan == 0x01)) {
                    cancel("Esc pressionado");
                    return 1;
                }
                synchronized (keyLog) {
                    keyLog.add(new Key(vk, scan, (flags & 1) != 0, down, System.nanoTime()));
                    keyLog.notifyAll();
                }
                if (passLocks && (vk == 0x90 || vk == 0x14 || vk == 0x91)) {
                    return Native32.CallNextHookEx(null, code, wParam, p);
                }
            }
            return 1;
        }

        long mouse(int code, long wParam, Pointer p) {
            if (code != 0) {
                return Native32.CallNextHookEx(null, code, wParam, p);
            }
            // Nos eventos do mouse, o Windows guarda só os 32 bits baixos da marca.
            if (p.getInt(24) == (int) PROBE) {
                mouseProbeSeen = System.nanoTime();
                return 1;
            }
            lastHookMouse = System.nanoTime();
            rawSinceHook = 0;
            return 1;
        }

        LRESULT message(HWND w, int message, WPARAM wParam, LPARAM lParam) {
            try {
                if (message == WM_INPUT) {
                    readRaw(lParam);
                } else if (message == WM_STOP) {
                    User32.INSTANCE.PostQuitMessage(0);
                }
            } catch (Throwable e) {
                cancel("erro no Raw Input: " + e);
            }
            return User32.INSTANCE.DefWindowProc(w, message, wParam, lParam);
        }

        void readRaw(LPARAM input) {
            rawSize.setInt(0, (int) raw.size());
            int size =
                    Native32.GetRawInputData(
                            new Pointer(input.longValue()), 0x10000003, raw, rawSize, HEADER);
            if (size < HEADER + 24 || raw.getInt(0) != 0 || !adapter(raw.getLong(8))) {
                return;
            }
            int flags = raw.getShort(HEADER) & 0xFFFF;
            int buttons = raw.getShort(HEADER + 4) & 0xFFFF;
            int data = raw.getShort(HEADER + 6);
            long now = System.nanoTime();
            mice.add(
                    new Mouse(
                            flags,
                            buttons,
                            (buttons & WHEEL) != 0 ? data : 0,
                            raw.getInt(HEADER + 12),
                            raw.getInt(HEADER + 16),
                            now));
            // O Windows desfaz, sem avisar, ganchos que demoram: o mouse do adaptador passaria.
            if (++rawSinceHook > 30 && now - lastHookMouse > 1_500 * MILLI) {
                cancel("o gancho do mouse deixou de responder");
            }
        }

        /** Dispositivo do fabricante do CH9329; o Windows não informa a origem das simuladas. */
        boolean adapter(long device) {
            if (device == 0) {
                return false;
            }
            return adapterDevices.computeIfAbsent(
                    device,
                    d -> {
                        Memory size = new Memory(4);
                        size.setInt(0, 0);
                        Pointer h = new Pointer(d);
                        Native32.GetRawInputDeviceInfoW(h, 0x20000007, null, size);
                        int chars = size.getInt(0);
                        if (chars <= 0 || chars > 4096) {
                            return false;
                        }
                        Memory name = new Memory(chars * 2L + 2);
                        name.clear();
                        if (Native32.GetRawInputDeviceInfoW(h, 0x20000007, name, size) <= 0) {
                            return false;
                        }
                        return name.getWideString(0).toUpperCase(Locale.ROOT).contains("VID_1A86");
                    });
        }
    }
}
