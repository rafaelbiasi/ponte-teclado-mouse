package br.com.rafaelbiasi.kvm.windows;

import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.Controller;
import br.com.rafaelbiasi.kvm.core.Hotkey;
import br.com.rafaelbiasi.kvm.core.KeyInput;
import br.com.rafaelbiasi.kvm.core.LocalDesktop;
import br.com.rafaelbiasi.kvm.core.Monitor;
import br.com.rafaelbiasi.kvm.core.Point;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Advapi32;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HMODULE;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.platform.win32.Wtsapi32;
import com.sun.jna.ptr.IntByReference;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Captura de teclado e mouse. Uma thread própria, com fila de mensagens do Windows, recebe os
 * eventos e executa as regras do {@link Controller}. Ela nunca espera pelo adaptador (RQ-02).
 */
public final class WindowsInput implements LocalDesktop {
    /** Título da janela de mensagens, usado para localizar a execução existente (RF-78). */
    static final String WINDOW_TITLE = "PonteTecladoMouse.Controle";

    static final int WM_SHOW_APPLICATION = 0x8002;

    private static final int WM_TASK = 0x8001;
    private static final int WM_INPUT = 0x00FF;
    private static final int WM_DISPLAYCHANGE = 0x007E;
    private static final int WM_QUERYENDSESSION = 0x0011;
    private static final int WM_ENDSESSION = 0x0016;
    private static final int WM_POWERBROADCAST = 0x0218;
    private static final int WM_WTSSESSION_CHANGE = 0x02B1;

    /** Tamanho de RAWINPUTHEADER em 64 bits; RAWMOUSE vem em seguida. */
    private static final int HEADER = 24;

    /**
     * Identifica as teclas criadas pela própria aplicação. Sorteada a cada execução, para que outro
     * programa não a imite.
     */
    private static final long OWN_INPUT = new SecureRandom().nextLong();

    /** Indicação de entrada gerada por um programa, em KBDLLHOOKSTRUCT e MSLLHOOKSTRUCT. */
    private static final int LLKHF_INJECTED = 0x10;

    private static final int LLMHF_INJECTED = 0x01;

    private static final AtomicInteger HOSTS = new AtomicInteger();
    private static final boolean SELF_ELEVATED = elevated(ProcessHandle.current().pid());

    /** Eventos do sistema que interessam à aplicação. Chamados pela thread de captura. */
    public interface Events {
        void captureFailed(String reason);

        void suspending();

        void resumed();

        void showRequested();

        /** O sistema está encerrando a sessão; pode bloquear até concluir a saída. */
        void sessionEnding();
    }

    private final Events events;
    private final Memory point = new Memory(8);
    private final Memory pid = new Memory(4);
    private volatile Controller controller;
    private volatile Host host;
    private Pointer checkedWindow;
    private boolean checkedElevated;

    public WindowsInput(Events events) {
        this.events = events;
    }

    public void bind(Controller c) {
        controller = c;
    }

    /** Inicia a captura ou a substitui, se ela tiver parado (RF-17). */
    public synchronized void ensureRunning(int seconds) throws IOException {
        Host current = host;
        if (current != null && current.alive()) {
            return;
        }
        if (current != null) {
            current.abandon();
        }
        Host next = new Host();
        host = next;
        next.thread.start();
        try {
            next.started.get(seconds, TimeUnit.SECONDS);
        } catch (Exception e) {
            next.abandon();
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            throw new IOException(
                    "A captura de teclado e mouse não pôde ser iniciada"
                            + (cause.getMessage() == null
                                    ? " a tempo."
                                    : ": " + cause.getMessage()));
        }
    }

    /** Executa na thread de captura. */
    public void post(Runnable task) {
        Host h = host;
        if (h != null) {
            h.tasks.add(task);
            h.wake();
        }
    }

    /** Pulso periódico; devolve há quantos nanossegundos a captura não reage. */
    public long pulse() {
        Host h = host;
        if (h == null) {
            return 0;
        }
        if (h.pulseQueued.compareAndSet(false, true)) {
            post(() -> {
                h.pulseQueued.set(false);
                h.lastPulse = System.nanoTime();
                h.checkHooks();
                controller.tick();
            });
        }
        return System.nanoTime() - h.lastPulse;
    }

    public void stop() {
        Host h = host;
        if (h != null) {
            h.abandon();
        }
    }

    // ---------------------------------------------------------------- LocalDesktop

    @Override
    public Point cursor() {
        Win32.GetCursorPos(point);
        return new Point(point.getInt(0), point.getInt(4));
    }

    @Override
    public void moveCursor(Point p) {
        Host h = host;
        h.ownMove = p;
        try {
            Win32.SetCursorPos(p.x(), p.y());
        } finally {
            h.ownMove = null;
        }
    }

    @Override
    public void hideCursor() {
        SystemCursor.hide();
    }

    @Override
    public void showCursor() {
        SystemCursor.show();
    }

    @Override
    public boolean anythingPressed() {
        for (int vk = 1; vk < 0xFF; vk++) {
            // 0x07, 0xE7 e 0xE8 não são teclas físicas.
            if (vk != 0x07 && vk != 0xE7 && vk != 0xE8 && pressed(vk)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public int modifiersDown() {
        return (pressed(0x11) ? Hotkey.CTRL : 0)
                | (pressed(0x10) ? Hotkey.SHIFT : 0)
                | (pressed(0x12) ? Hotkey.ALT : 0)
                | (pressed(0x5B) || pressed(0x5C) ? Hotkey.WIN : 0);
    }

    private static boolean pressed(int vk) {
        return Win32.GetAsyncKeyState(vk) < 0;
    }

    @Override
    public int locks() {
        return Win32.GetKeyState(0x90) & 1
                | (Win32.GetKeyState(0x14) & 1) << 1
                | (Win32.GetKeyState(0x91) & 1) << 2;
    }

    @Override
    public void toggleLocks(int bits) {
        if ((bits & 1) != 0) {
            tap(0x90, 0x45, 1);
        }
        if ((bits & 2) != 0) {
            tap(0x14, 0x3A, 0);
        }
        if ((bits & 4) != 0) {
            tap(0x91, 0x46, 0);
        }
    }

    /** Toque que age somente no computador local, mesmo durante o controle do computador remoto. */
    private void tap(int vk, int scan, int flags) {
        post(() -> {
            Pointer own = Pointer.createConstant(OWN_INPUT);
            Win32.keybd_event((byte) vk, (byte) scan, flags, own);
            Win32.keybd_event((byte) vk, (byte) scan, flags | 2, own);
        });
    }

    @Override
    public void captureMotion(boolean on) {
        host.registerMouse(on);
    }

    @Override
    public void maskModifiers() {
        // Uma tecla sem função impede o menu do Alt e a troca de idioma ao soltar as modificadoras.
        tap(0xE8, 0, 0);
    }

    @Override
    public List<Stroke> strokesFor(char c) {
        return KeyboardLayout.strokesFor(c);
    }

    @Override
    public boolean sessionAvailable() {
        // Falha enquanto a tela de bloqueio ou a área de trabalho segura está ativa.
        Pointer desktop = Win32.OpenInputDesktop(0, false, 0x0101);
        if (desktop == null) {
            return false;
        }
        Win32.CloseDesktop(desktop);
        return true;
    }

    @Override
    public String captureProblem() {
        Pointer window = Win32.GetForegroundWindow();
        if (SELF_ELEVATED || window == null) {
            return null;
        }
        if (!window.equals(checkedWindow)) {
            checkedWindow = window;
            pid.setInt(0, 0);
            Win32.GetWindowThreadProcessId(window, pid);
            checkedElevated = elevated(Integer.toUnsignedLong(pid.getInt(0)));
        }
        return checkedElevated
                ? "Uma janela de administrador está em primeiro plano, e o Windows não permite reter "
                        + "as entradas dela. Para usar o computador remoto assim, "
                        + "execute a aplicação como administrador."
                : null;
    }

    private static boolean elevated(long processId) {
        WinNT.HANDLE process = Kernel32.INSTANCE.OpenProcess(0x1000, false, (int) processId);
        if (process == null) {
            return false;
        }
        try {
            WinNT.HANDLEByReference token = new WinNT.HANDLEByReference();
            if (!Advapi32.INSTANCE.OpenProcessToken(process, WinNT.TOKEN_QUERY, token)) {
                // Sem permissão para consultar: tem nível superior ao desta aplicação.
                return Native.getLastError() == 5;
            }
            WinNT.TOKEN_ELEVATION elevation = new WinNT.TOKEN_ELEVATION();
            boolean ok =
                    Advapi32.INSTANCE.GetTokenInformation(
                            token.getValue(),
                            WinNT.TOKEN_INFORMATION_CLASS.TokenElevation,
                            elevation,
                            elevation.size(),
                            new IntByReference());
            Kernel32.INSTANCE.CloseHandle(token.getValue());
            return ok && elevation.TokenIsElevated != 0;
        } finally {
            Kernel32.INSTANCE.CloseHandle(process);
        }
    }

    @Override
    public long nanoTime() {
        return System.nanoTime();
    }

    // ---------------------------------------------------------------- entradas de programas

    /** Tecla gerada por um programa, em um KBDLLHOOKSTRUCT (RF-50). */
    static boolean injectedKey(Pointer p) {
        return (p.getInt(8) & LLKHF_INJECTED) != 0;
    }

    /** Evento do mouse gerado por um programa, em um MSLLHOOKSTRUCT (RF-50). */
    static boolean injectedMouse(Pointer p) {
        return (p.getInt(12) & LLMHF_INJECTED) != 0;
    }

    /** Soltura de um botão do mouse. */
    static boolean buttonUp(long message) {
        return message == 0x0202 || message == 0x0205 || message == 0x0208 || message == 0x020C;
    }

    /**
     * Movimento do Raw Input gerado por um programa: o Windows não informa o dispositivo de origem
     * (RF-50).
     */
    static boolean injectedMotion(Pointer raw, long at) {
        return raw.getLong(at + 8) == 0;
    }

    // ---------------------------------------------------------------- thread de captura

    private final class Host {
        final CompletableFuture<Void> started = new CompletableFuture<>();
        final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
        final AtomicBoolean pulseQueued = new AtomicBoolean();
        final Thread thread = new Thread(this::run, "captura");
        volatile long lastPulse = System.nanoTime();
        volatile boolean abandoned;

        /** Houve falha: a próxima conexão usa uma captura nova. */
        volatile boolean suspect;

        /** Destino do reposicionamento em andamento, feito pela própria aplicação (RF-51). */
        volatile Point ownMove;

        volatile HWND window;

        // Referências mantidas enquanto o Windows puder chamá-las.
        final Win32.HookProc keyboardProc = this::keyboard;
        final Win32.HookProc mouseProc = this::mouse;
        final WinUser.WindowProc windowProc = this::message;
        Pointer keyboardHook;
        Pointer mouseHook;
        Pointer module;

        final Memory raw = new Memory(16 * 1024);
        final Memory rawSize = new Memory(4);

        // Detecção de ganchos removidos pelo Windows por demora na resposta.
        int silentMotions;
        long lastHookMove;
        boolean moveSeen;
        int silentTicks;
        Point lastCursor = new Point(0, 0);
        long lastReinstall = System.nanoTime();

        Host() {
            thread.setDaemon(true);
            thread.setPriority(Thread.MAX_PRIORITY);
        }

        boolean alive() {
            return !abandoned
                    && !suspect
                    && thread.isAlive()
                    && started.isDone()
                    && !started.isCompletedExceptionally()
                    && System.nanoTime() - lastPulse < 1_500_000_000L;
        }

        void fail(String reason) {
            suspect = true;
            events.captureFailed(reason);
        }

        void wake() {
            HWND w = window;
            if (w != null) {
                User32.INSTANCE.PostMessage(w, WM_TASK, new WPARAM(0), new LPARAM(0));
            }
        }

        /** Encerra esta captura; se ela estiver travada, seus ganchos deixam de ter efeito. */
        void abandon() {
            abandoned = true;
            wake();
        }

        void run() {
            HWND created = null;
            Pointer power = null;
            try {
                // Coordenadas em pixels físicos, qualquer que seja a escala de cada monitor
                // (RF-70).
                Win32.SetThreadDpiAwarenessContext(Pointer.createConstant(-4L));
                HMODULE instance = Kernel32.INSTANCE.GetModuleHandle(null);
                module = instance.getPointer();
                WinUser.WNDCLASSEX type = new WinUser.WNDCLASSEX();
                type.hInstance = instance;
                type.lpszClassName = WINDOW_TITLE + "." + HOSTS.incrementAndGet();
                type.lpfnWndProc = windowProc;
                User32.INSTANCE.RegisterClassEx(type);
                created =
                        User32.INSTANCE.CreateWindowEx(
                                0,
                                type.lpszClassName,
                                WINDOW_TITLE,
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
                    throw new IOException(
                            "a janela de controle não foi criada, erro " + Native.getLastError());
                }
                Win32.ChangeWindowMessageFilterEx(
                        created.getPointer(), WM_SHOW_APPLICATION, 1, null);
                Wtsapi32.INSTANCE.WTSRegisterSessionNotification(created, 0);
                power = Win32.RegisterSuspendResumeNotification(created.getPointer(), 0);
                window = created;
                controller.monitorsChanged(monitors());
                installHooks();
                lastPulse = System.nanoTime();
                started.complete(null);

                runTasks();
                WinUser.MSG msg = new WinUser.MSG();
                while (!abandoned && User32.INSTANCE.GetMessage(msg, null, 0, 0) > 0) {
                    User32.INSTANCE.DispatchMessage(msg);
                }
                if (!abandoned) {
                    fail("A captura de teclado e mouse foi interrompida.");
                }
            } catch (Throwable e) {
                if (!started.completeExceptionally(e)) {
                    fail("Erro inesperado na captura: " + e);
                }
            } finally {
                abandoned = true;
                window = null;
                removeHooks();
                if (power != null) {
                    Win32.UnregisterSuspendResumeNotification(power);
                }
                if (created != null) {
                    Wtsapi32.INSTANCE.WTSUnRegisterSessionNotification(created);
                    User32.INSTANCE.DestroyWindow(created);
                }
            }
        }

        void installHooks() throws IOException {
            keyboardHook = Win32.SetWindowsHookExW(Win32.WH_KEYBOARD_LL, keyboardProc, module, 0);
            mouseHook = Win32.SetWindowsHookExW(Win32.WH_MOUSE_LL, mouseProc, module, 0);
            if (keyboardHook == null || mouseHook == null) {
                throw new IOException("o Windows recusou a captura, erro " + Native.getLastError());
            }
        }

        void removeHooks() {
            if (keyboardHook != null) {
                Win32.UnhookWindowsHookEx(keyboardHook);
                keyboardHook = null;
            }
            if (mouseHook != null) {
                Win32.UnhookWindowsHookEx(mouseHook);
                mouseHook = null;
            }
        }

        /**
         * O Windows remove, sem avisar, ganchos que demoram a responder. Com o controle local, isso
         * aparece como um ponteiro que se move sem nenhum evento; basta reinstalá-los.
         */
        void checkHooks() {
            if (controller.capturing()) {
                return;
            }
            Point now = cursor();
            if (moveSeen) {
                silentTicks = 0;
            } else if (!now.equals(lastCursor)) {
                silentTicks++;
            }
            lastCursor = now;
            moveSeen = false;
            if (silentTicks >= 5 && System.nanoTime() - lastReinstall > 10_000_000_000L) {
                silentTicks = 0;
                lastReinstall = System.nanoTime();
                removeHooks();
                try {
                    installHooks();
                } catch (IOException e) {
                    fail("A captura não pôde ser restabelecida: " + e.getMessage());
                }
            }
        }

        void runTasks() {
            Runnable task;
            while ((task = tasks.poll()) != null) {
                try {
                    task.run();
                } catch (Throwable e) {
                    fail("Erro inesperado no tratamento das entradas: " + e);
                }
            }
        }

        // ------------------------------------------------------------ ganchos

        long keyboard(int code, long wParam, Pointer p) {
            boolean swallow = false;
            if (code == 0 && !abandoned && p.getLong(16) != OWN_INPUT) {
                if (injectedKey(p)) {
                    // Gerada por outro programa: não vai ao computador remoto nem aciona atalhos,
                    // e não age no computador local sem o usuário ver. A soltura sempre passa,
                    // para não prender no computador local o que foi pressionado antes (RF-50).
                    swallow = controller.capturing() && (p.getInt(8) & 0x80) == 0;
                } else {
                    try {
                        drainMotion();
                        int vk = p.getInt(0);
                        int scan = p.getInt(4);
                        int flags = p.getInt(8);
                        boolean extended = (flags & 1) != 0;
                        boolean down = (flags & 0x80) == 0;
                        if (scan == 0 && vk != KeyInput.VK_PACKET) {
                            // Programas podem informar somente a tecla virtual.
                            scan = KeyboardLayout.scanOf(vk, KeyboardLayout.current());
                            extended |= (scan & 0x100) != 0;
                            scan &= 0xFF;
                        }
                        swallow = controller.onKey(new KeyInput(vk, scan, extended, down));
                        if (!swallow) {
                            settleLater();
                        }
                    } catch (Throwable e) {
                        fail("Erro inesperado no tratamento do teclado: " + e);
                    }
                }
            }
            return swallow ? 1 : Win32.CallNextHookEx(null, code, wParam, p);
        }

        long mouse(int code, long wParam, Pointer p) {
            boolean swallow = false;
            // Toque e caneta geram eventos de mouse com assinatura própria e agem só no local
            // (RF-56).
            if (code == 0 && !abandoned && !own(wParam, p) && !touch(p.getInt(24))) {
                if (wParam == 0x0200) {
                    // Os ganchos continuam ativos, qualquer que seja a origem do movimento.
                    moveSeen = true;
                    silentMotions = 0;
                    lastHookMove = System.nanoTime();
                }
                if (injectedMouse(p)) {
                    // Gerado por outro programa: o mesmo tratamento das teclas (RF-50).
                    swallow = controller.capturing() && !buttonUp(wParam);
                } else {
                    try {
                        if (wParam == 0x0200) {
                            swallow = controller.onMouseMove(p.getInt(0), p.getInt(4));
                        } else {
                            drainMotion();
                            swallow = buttonOrWheel((int) wParam, p.getInt(8) >> 16);
                            if (!swallow) {
                                settleLater();
                            }
                        }
                    } catch (Throwable e) {
                        fail("Erro inesperado no tratamento do mouse: " + e);
                    }
                }
            }
            return swallow ? 1 : Win32.CallNextHookEx(null, code, wParam, p);
        }

        boolean buttonOrWheel(int message, int data) {
            return switch (message) {
                case 0x0201 -> controller.onButton(1, true);
                case 0x0202 -> controller.onButton(1, false);
                case 0x0204 -> controller.onButton(2, true);
                case 0x0205 -> controller.onButton(2, false);
                case 0x0207 -> controller.onButton(4, true);
                case 0x0208 -> controller.onButton(4, false);
                case 0x020B -> controller.onButton(data == 1 ? 8 : 16, true);
                case 0x020C -> controller.onButton(data == 1 ? 8 : 16, false);
                case 0x020A -> controller.onWheel(data);
                case 0x020E -> controller.onHorizontalWheel(data);
                default -> controller.capturing();
            };
        }

        /** O sistema só atualiza o que está pressionado depois que o gancho retorna. */
        void settleLater() {
            if (controller.awaitingRelease()) {
                tasks.add(controller::settle);
                wake();
            }
        }

        /**
         * Durante o reposicionamento também pode chegar um movimento do usuário, que não deve
         * passar direto.
         */
        boolean own(long message, Pointer p) {
            Point target = ownMove;
            return target != null
                    && message == 0x0200
                    && target.x() == p.getInt(0)
                    && target.y() == p.getInt(4);
        }

        boolean touch(int extra) {
            return (extra & 0xFFFFFF00) == 0xFF515700;
        }

        // ---------------------------------------------------- movimento durante o controle do
        // computador remoto

        void registerMouse(boolean on) {
            silentMotions = 0;
            lastHookMove = System.nanoTime();
            HWND w = window;
            Memory device = new Memory(16);
            device.setShort(0, (short) 1);
            device.setShort(2, (short) 2);
            device.setInt(4, on ? 0x100 : 0x1); // RIDEV_INPUTSINK ou RIDEV_REMOVE
            device.setPointer(8, on && w != null ? w.getPointer() : null);
            if (!Win32.RegisterRawInputDevices(device, 1, 16) && on) {
                throw new IllegalStateException(
                        "movimento do mouse indisponível, erro " + Native.getLastError());
            }
        }

        /**
         * Trata os movimentos já na fila antes de um clique ou tecla, preservando a ordem (RF-41).
         */
        void drainMotion() {
            while (controller.capturing()) {
                rawSize.setInt(0, (int) raw.size());
                int count = Win32.GetRawInputBuffer(raw, rawSize, HEADER);
                if (count <= 0) {
                    return;
                }
                long offset = 0;
                for (int i = 0; i < count; i++) {
                    // O tamanho é lido antes: o tratamento pode encerrar a captura.
                    int size = raw.getInt(offset + 4);
                    motion(offset);
                    offset += size + 7 & ~7;
                }
            }
        }

        void readMotion(LPARAM input) {
            rawSize.setInt(0, (int) raw.size());
            int size =
                    Win32.GetRawInputData(
                            new Pointer(input.longValue()), 0x10000003, raw, rawSize, HEADER);
            if (size >= HEADER + 24) {
                motion(0);
            }
        }

        void motion(long at) {
            if (raw.getInt(at) != 0
                    || !controller.capturing()
                    || touch(raw.getInt(at + HEADER + 20))
                    || injectedMotion(raw, at)) {
                return;
            }
            int flags = raw.getShort(at + HEADER);
            int x = raw.getInt(at + HEADER + 12);
            int y = raw.getInt(at + HEADER + 16);
            if (x == 0 && y == 0 && ((flags & 1) == 0 || raw.getShort(at + HEADER + 4) != 0)) {
                return; // somente botão ou roda, tratados pelo gancho
            }
            if (++silentMotions > 50 && System.nanoTime() - lastHookMove > 500_000_000L) {
                fail("O Windows deixou de entregar as entradas à aplicação.");
            } else if ((flags & 1) == 0) {
                controller.onMotion(x, y);
            } else {
                // Posição de 0 a 65535 na tela principal ou no conjunto das telas.
                boolean all = (flags & 2) != 0;
                int left = all ? User32.INSTANCE.GetSystemMetrics(76) : 0;
                int top = all ? User32.INSTANCE.GetSystemMetrics(77) : 0;
                int width = User32.INSTANCE.GetSystemMetrics(all ? 78 : 0);
                int height = User32.INSTANCE.GetSystemMetrics(all ? 79 : 1);
                controller.onPosition(
                        raw.getLong(at + 8), left + scale(x, width), top + scale(y, height));
            }
        }

        int scale(int value, int size) {
            return (int) Math.min(size - 1, Math.round(value * (double) size / 65535));
        }

        // ------------------------------------------------------------ janela

        LRESULT message(HWND w, int message, WPARAM wParam, LPARAM lParam) {
            try {
                if (!abandoned) {
                    switch (message) {
                        case WM_TASK -> runTasks();
                        case WM_INPUT -> readMotion(lParam);
                        case WM_DISPLAYCHANGE -> controller.monitorsChanged(monitors());
                        case WM_SHOW_APPLICATION -> events.showRequested();
                        case WM_WTSSESSION_CHANGE -> sessionChange(wParam.intValue());
                        case WM_POWERBROADCAST -> powerChange(wParam.intValue());
                        case WM_QUERYENDSESSION -> {
                            return new LRESULT(1);
                        }
                        case WM_ENDSESSION -> {
                            if (wParam.intValue() != 0) {
                                events.sessionEnding();
                            }
                        }
                        default -> {}
                    }
                }
            } catch (Throwable e) {
                fail("Erro inesperado no tratamento das entradas: " + e);
            }
            return User32.INSTANCE.DefWindowProc(w, message, wParam, lParam);
        }

        void powerChange(int event) {
            // O tempo suspenso não conta como captura sem reação.
            lastPulse = System.nanoTime();
            if (event == 4) {
                events.suspending();
            } else if (event == 7 || event == 0x12) {
                events.resumed();
            }
        }

        void sessionChange(int event) {
            String description =
                    switch (event) {
                        case 1 -> "console conectado";
                        case 2 -> "console desconectado";
                        case 3 -> "acesso remoto iniciado";
                        case 4 -> "acesso remoto encerrado";
                        case 7 -> "bloqueada";
                        case 8 -> "desbloqueada";
                        default -> null;
                    };
            if (description != null) {
                controller.sessionEvent(description);
                controller.monitorsChanged(monitors());
            }
        }

        List<Monitor> monitors() {
            List<Monitor> found = new ArrayList<>();
            User32.INSTANCE.EnumDisplayMonitors(
                    null,
                    null,
                    (handle, dc, rect, data) -> {
                        WinUser.MONITORINFOEX info = new WinUser.MONITORINFOEX();
                        if (User32.INSTANCE.GetMonitorInfo(handle, info).booleanValue()) {
                            var r = info.rcMonitor;
                            found.add(
                                    new Monitor(
                                            Native.toString(info.szDevice),
                                            new Box(
                                                    r.left,
                                                    r.top,
                                                    r.right - r.left,
                                                    r.bottom - r.top)));
                        }
                        return 1;
                    },
                    new LPARAM(0));
            return found.isEmpty() ? controller.monitors() : found;
        }
    }
}
