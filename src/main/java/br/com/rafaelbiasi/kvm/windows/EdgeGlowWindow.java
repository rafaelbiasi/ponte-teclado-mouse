package br.com.rafaelbiasi.kvm.windows;

import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Side;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HBITMAP;
import com.sun.jna.platform.win32.WinDef.HDC;
import com.sun.jna.platform.win32.WinDef.HINSTANCE;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.POINT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.PointerByReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Brilho na borda da tela (RF-150 e RF-151), nos dois papéis. Cada trecho é uma janela em camadas
 * do Windows, acima das demais, que não recebe cliques, foco nem lugar na barra de tarefas: cliques
 * e movimentos passam direto para o que está embaixo. Coordenadas em pixels físicos.
 *
 * <p>A thread própria, {@code brilho}, desenha só o pedido mais recente. Quem pede nunca espera,
 * nem a thread de captura.
 */
public final class EdgeGlowWindow {
    /** Opacidade no ponto de passagem, com o ponteiro encostado na borda. */
    static final double PEAK = 0.85;

    private static final int WM_GLOW = WinUser.WM_USER + 1;
    private static final int WS_EX_TOPMOST = 0x0008;
    private static final int WS_EX_TOOLWINDOW = 0x0080;
    private static final int WS_EX_NOACTIVATE = 0x0800_0000;
    private static final HWND HWND_TOPMOST = new HWND(Pointer.createConstant(-1L));

    private record Request(Glow glow, Glow.Look look) {}

    private static final Request OFF = new Request(null, null);

    private final Consumer<String> problem;
    private final AtomicReference<Request> pending = new AtomicReference<>();
    private final List<Layer> layers = new ArrayList<>();
    private final WinUser.WindowProc proc = User32.INSTANCE::DefWindowProc;
    private final String className = "PonteTecladoMouse.Brilho";
    private volatile int threadId;
    private HINSTANCE instance;
    private boolean failed;

    /** {@code problem} recebe o motivo, uma vez, se o brilho não puder ser mostrado. */
    public EdgeGlowWindow(Consumer<String> problem) {
        this.problem = problem;
        Thread.ofPlatform().daemon().name("brilho").start(this::run);
    }

    /** Mostra o brilho, com a aparência indicada, ou o apaga com {@code null}. Não espera. */
    public void show(Glow glow, Glow.Look look) {
        if (pending.getAndSet(glow == null ? OFF : new Request(glow, look)) == null) {
            int id = threadId;
            if (id != 0) {
                User32.INSTANCE.PostThreadMessage(id, WM_GLOW, new WPARAM(0), new LPARAM(0));
            }
        }
    }

    private void run() {
        try {
            // Pixels físicos, qualquer que seja a escala de cada tela (RF-70).
            Win32.SetThreadDpiAwarenessContext(Pointer.createConstant(-4L));
            instance = Kernel32.INSTANCE.GetModuleHandle(null);
            WinUser.WNDCLASSEX type = new WinUser.WNDCLASSEX();
            type.hInstance = instance;
            type.lpszClassName = className;
            type.lpfnWndProc = proc;
            User32.INSTANCE.RegisterClassEx(type);
            WinUser.MSG msg = new WinUser.MSG();
            // Cria a fila de mensagens da thread antes de aceitar pedidos.
            User32.INSTANCE.PeekMessage(msg, null, 0, 0, 0);
            threadId = Kernel32.INSTANCE.GetCurrentThreadId();
            apply();
            while (User32.INSTANCE.GetMessage(msg, null, 0, 0) > 0) {
                if (msg.hWnd == null && msg.message == WM_GLOW) {
                    apply();
                } else {
                    User32.INSTANCE.TranslateMessage(msg);
                    User32.INSTANCE.DispatchMessage(msg);
                }
            }
        } catch (Throwable e) {
            fail(e.toString());
        }
    }

    private void apply() {
        Request r = pending.getAndSet(null);
        if (r == null || failed) {
            return;
        }
        List<Glow.Strip> strips = r.glow() == null ? List.of() : r.glow().strips();
        for (int i = 0; i < Math.max(layers.size(), strips.size()); i++) {
            if (i >= strips.size()) {
                layers.get(i).hide();
                continue;
            }
            if (i == layers.size()) {
                layers.add(new Layer());
            }
            if (!layers.get(i).draw(r.glow(), strips.get(i), r.look())) {
                fail(Texts.get("glow.windowError", Kernel32.INSTANCE.GetLastError()));
                return;
            }
        }
    }

    private void fail(String reason) {
        if (!failed) {
            failed = true;
            layers.forEach(Layer::hide);
            problem.accept(Texts.get("glow.failed", reason));
        }
    }

    /**
     * Espessura em pixels físicos numa tela com a escala {@code scale} (1 para 100%): a aparência é
     * medida a 100%, para ter o mesmo tamanho visível em todas as telas (RF-152).
     */
    static int thickness(Glow.Look look, double scale) {
        return Math.max(1, (int) Math.round(look.thickness() * scale));
    }

    /**
     * Pixels de um trecho, em ARGB pré-multiplicado, linha a linha: mais forte junto à borda e no
     * ponto de passagem, tanto mais concentrado nele quanto maior a concentração. Espessura e raio
     * seguem a escala da tela (RF-152).
     */
    static int[] pixels(
            Glow glow, Glow.Strip strip, Glow.Look look, double scale, int width, int height) {
        Side side = glow.side();
        int length = strip.to() - strip.from();
        double radius = look.radius() * scale;
        double base = look.base();
        double[] along = new double[length];
        for (int i = 0; i < length; i++) {
            double d = (strip.from() + i - glow.spot()) / radius;
            along[i] = glow.strength() * (base + (PEAK - base) * Math.exp(-d * d));
        }
        int thickness = thickness(look, scale);
        double[] depth = new double[thickness];
        for (int k = 0; k < thickness; k++) {
            double t = 1 - k / (double) thickness;
            depth[k] = t * t;
        }
        int red = look.rgb() >> 16 & 0xFF;
        int green = look.rgb() >> 8 & 0xFF;
        int blue = look.rgb() & 0xFF;
        int[] out = new int[width * height];
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                int a = side.horizontal() ? row : col;
                int k =
                        switch (side) {
                            case LEFT -> col;
                            case RIGHT -> width - 1 - col;
                            case UP -> row;
                            case DOWN -> height - 1 - row;
                        };
                int alpha = (int) Math.round(255 * along[a] * depth[k]);
                out[row * width + col] =
                        alpha << 24
                                | red * alpha / 255 << 16
                                | green * alpha / 255 << 8
                                | blue * alpha / 255;
            }
        }
        return out;
    }

    /** Janela de um trecho, reaproveitada entre os pedidos. */
    private final class Layer {
        private HWND window;
        private HDC dc;
        private HBITMAP bitmap;
        private Pointer bits;
        private int width;
        private int height;
        private boolean visible;

        boolean draw(Glow glow, Glow.Strip strip, Glow.Look look) {
            Side side = glow.side();
            int length = strip.to() - strip.from();
            int middle = (strip.from() + strip.to()) / 2;
            double scale =
                    (side.horizontal()
                                    ? MonitorScale.at(strip.line(), middle)
                                    : MonitorScale.at(middle, strip.line()))
                            / 100.0;
            int thickness = thickness(look, scale);
            int w = side.horizontal() ? thickness : length;
            int h = side.horizontal() ? length : thickness;
            int x =
                    switch (side) {
                        case LEFT -> strip.line();
                        case RIGHT -> strip.line() - thickness + 1;
                        default -> strip.from();
                    };
            int y =
                    switch (side) {
                        case UP -> strip.line();
                        case DOWN -> strip.line() - thickness + 1;
                        default -> strip.from();
                    };
            if (!prepare(w, h)) {
                return false;
            }
            int[] p = pixels(glow, strip, look, scale, w, h);
            bits.write(0, p, 0, p.length);
            WinUser.BLENDFUNCTION blend = new WinUser.BLENDFUNCTION();
            blend.BlendOp = WinUser.AC_SRC_OVER;
            blend.SourceConstantAlpha = (byte) 255;
            blend.AlphaFormat = WinUser.AC_SRC_ALPHA;
            if (!User32.INSTANCE.UpdateLayeredWindow(
                    window,
                    null,
                    new POINT(x, y),
                    new WinUser.SIZE(w, h),
                    dc,
                    new POINT(0, 0),
                    0,
                    blend,
                    WinUser.ULW_ALPHA)) {
                return false;
            }
            if (!visible) {
                // Volta ao topo a cada vez que aparece, acima de janelas que também ficam no topo.
                User32.INSTANCE.SetWindowPos(
                        window,
                        HWND_TOPMOST,
                        0,
                        0,
                        0,
                        0,
                        WinUser.SWP_NOMOVE
                                | WinUser.SWP_NOSIZE
                                | WinUser.SWP_NOACTIVATE
                                | WinUser.SWP_SHOWWINDOW);
                visible = true;
            }
            return true;
        }

        private boolean prepare(int w, int h) {
            if (window == null) {
                window =
                        User32.INSTANCE.CreateWindowEx(
                                WinUser.WS_EX_LAYERED
                                        | WinUser.WS_EX_TRANSPARENT
                                        | WS_EX_TOPMOST
                                        | WS_EX_TOOLWINDOW
                                        | WS_EX_NOACTIVATE,
                                className,
                                "",
                                WinUser.WS_POPUP,
                                0,
                                0,
                                1,
                                1,
                                null,
                                null,
                                instance,
                                null);
                dc = window == null ? null : GDI32.INSTANCE.CreateCompatibleDC(null);
                if (dc == null) {
                    return false;
                }
            }
            if (w == width && h == height) {
                return true;
            }
            WinGDI.BITMAPINFO info = new WinGDI.BITMAPINFO();
            info.bmiHeader.biWidth = w;
            info.bmiHeader.biHeight = -h; // de cima para baixo
            info.bmiHeader.biPlanes = 1;
            info.bmiHeader.biBitCount = 32;
            info.bmiHeader.biCompression = WinGDI.BI_RGB;
            PointerByReference data = new PointerByReference();
            HBITMAP created =
                    GDI32.INSTANCE.CreateDIBSection(dc, info, WinGDI.DIB_RGB_COLORS, data, null, 0);
            if (created == null) {
                return false;
            }
            GDI32.INSTANCE.SelectObject(dc, created);
            if (bitmap != null) {
                GDI32.INSTANCE.DeleteObject(bitmap);
            }
            bitmap = created;
            bits = data.getValue();
            width = w;
            height = h;
            return true;
        }

        void hide() {
            if (visible) {
                User32.INSTANCE.ShowWindow(window, WinUser.SW_HIDE);
                visible = false;
            }
        }
    }
}
