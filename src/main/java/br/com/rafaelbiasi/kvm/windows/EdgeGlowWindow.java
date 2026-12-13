package br.com.rafaelbiasi.kvm.windows;

import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Point;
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
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.charset.StandardCharsets;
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
    private static final int WM_ARRIVAL = WinUser.WM_USER + 2;
    private static final int QS_ALLINPUT = 0x04FF;
    private static final int PM_REMOVE = 1;
    private static final int FRAME_MILLIS = 16;
    private static final int WS_EX_TOPMOST = 0x0008;
    private static final int WS_EX_TOOLWINDOW = 0x0080;
    private static final int WS_EX_NOACTIVATE = 0x0800_0000;
    private static final HWND HWND_TOPMOST = new HWND(Pointer.createConstant(-1L));

    private record Request(Glow glow, Glow.Look look) {}

    private static final Request OFF = new Request(null, null);

    /** Chegada destacada (ver PortalStreak); fora da especificação de propósito. */
    /** {@code requested}: quando foi pedida, em {@link System#nanoTime}. */
    private record Arrival(
            Side side, Box screen, Point at, int rgb, boolean leaving, long requested) {}

    /**
     * O texto fica um pouco no computador remoto antes de entrar na borda dele, e só então sai da
     * borda do local, como se atravessasse.
     */
    static final long LEAD_MILLIS = 700;

    static final long SLIDE_MILLIS = 450;
    static final long APPEAR_MILLIS = 150;
    static final long HOLD_MILLIS = LEAD_MILLIS + SLIDE_MILLIS + 1_900;
    static final long END_MILLIS = HOLD_MILLIS + 600;

    private static final byte[] ARRIVAL = {
        -23, -87, -110, 36, 90, 45, 20, -89, -19, -37, -3, -120, 115, 83, 55, 19, -2, -40, -78, -44,
        100, 91, 37, 24, -81, -34, -94, -98, 127, 75, 37, 27, -87
    };

    private final Consumer<String> problem;
    private final AtomicReference<Request> pending = new AtomicReference<>();
    private final AtomicReference<Arrival> pendingArrival = new AtomicReference<>();
    private final List<Layer> layers = new ArrayList<>();
    private final WinUser.WindowProc proc = User32.INSTANCE::DefWindowProc;
    private final String className = "PonteTecladoMouse.Brilho";
    private volatile int threadId;
    private HINSTANCE instance;
    private boolean failed;

    // Só na thread do brilho.
    private Layer arrivalLayer;
    private Arrival arrival;
    private long arrivalStart;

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

    /** Destaca a chegada em {@code at}, junto à borda {@code side} da tela. Não espera. */
    public void arrival(Side side, Box screen, Point at, int rgb) {
        start(new Arrival(side, screen, at, rgb, false, System.nanoTime()));
    }

    /** O texto entra na borda {@code side} da tela, a partir de {@code at}. Não espera. */
    public void departure(Side side, Box screen, Point at, int rgb) {
        start(new Arrival(side, screen, at, rgb, true, System.nanoTime()));
    }

    private void start(Arrival a) {
        pendingArrival.set(a);
        int id = threadId;
        if (id != 0) {
            User32.INSTANCE.PostThreadMessage(id, WM_ARRIVAL, new WPARAM(0), new LPARAM(0));
        }
    }

    /** Texto da chegada, guardado cifrado para não ser encontrado no jar. */
    static String arrivalText() {
        byte[] out = new byte[ARRIVAL.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) (ARRIVAL[i] ^ (0xA7 + 31 * i));
        }
        return new String(out, StandardCharsets.US_ASCII);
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
            startArrival();
            while (true) {
                if (arrival == null) {
                    if (User32.INSTANCE.GetMessage(msg, null, 0, 0) <= 0) {
                        return;
                    }
                    handle(msg);
                    continue;
                }
                // Durante a animação, os pedidos continuam sendo atendidos entre os quadros.
                Win32.MsgWaitForMultipleObjects(0, null, false, FRAME_MILLIS, QS_ALLINPUT);
                while (User32.INSTANCE.PeekMessage(msg, null, 0, 0, PM_REMOVE)) {
                    if (msg.message == WinUser.WM_QUIT) {
                        return;
                    }
                    handle(msg);
                }
                frame();
            }
        } catch (Throwable e) {
            fail(e.toString());
        }
    }

    private void handle(WinUser.MSG msg) {
        if (msg.hWnd == null && msg.message == WM_GLOW) {
            apply();
        } else if (msg.hWnd == null && msg.message == WM_ARRIVAL) {
            startArrival();
        } else {
            User32.INSTANCE.TranslateMessage(msg);
            User32.INSTANCE.DispatchMessage(msg);
        }
    }

    private void startArrival() {
        Arrival a = pendingArrival.getAndSet(null);
        if (a != null && !failed) {
            arrival = a;
            // Conta desde o pedido: a demora do primeiro desenho, ao carregar a fonte, cabe na
            // espera antes da travessia e não a atrasa em relação ao outro computador.
            arrivalStart = a.requested();
            frame();
        }
    }

    /** Um quadro da chegada; um erro aqui só a encerra, sem afetar o brilho. */
    private void frame() {
        Arrival a = arrival;
        long t = (System.nanoTime() - arrivalStart) / 1_000_000;
        try {
            if (a == null || failed || t >= end(a.leaving())) {
                stopArrival();
                return;
            }
            double scale = MonitorScale.at(a.at().x(), a.at().y()) / 100.0;
            Font font = arrivalFont(scale);
            int[] size = arrivalSize(font, scale);
            int w = Math.min(size[0], a.screen().w());
            int h = Math.min(size[1], a.screen().h());
            int gap = (int) Math.round(24 * scale);
            Box s = a.screen();
            int x =
                    switch (a.side()) {
                        case LEFT -> s.x();
                        case RIGHT -> s.right() - w;
                        default -> Math.clamp(a.at().x() + gap, s.x(), s.right() - w);
                    };
            int y =
                    switch (a.side()) {
                        case UP -> s.y();
                        case DOWN -> s.bottom() - h;
                        default -> Math.clamp(a.at().y() + gap, s.y(), s.bottom() - h);
                    };
            int[] p = arrivalPixels(font, scale, a.side(), shown(t, a.leaving()), a.rgb(), w, h);
            if (arrivalLayer == null) {
                arrivalLayer = new Layer();
            }
            int alpha = (int) Math.round(255 * opacity(t, a.leaving()));
            if (!arrivalLayer.put(x, y, w, h, p, alpha)) {
                stopArrival();
            }
        } catch (RuntimeException e) {
            stopArrival();
        }
    }

    private void stopArrival() {
        arrival = null;
        if (arrivalLayer != null) {
            arrivalLayer.hide();
        }
    }

    /** Fim da animação: a saída do computador remoto termina ao entrar na borda. */
    static long end(boolean leaving) {
        return leaving ? LEAD_MILLIS + SLIDE_MILLIS : END_MILLIS;
    }

    /**
     * Quanto do texto está deste lado da borda, de 0 a 1. O que entra na borda de um computador sai
     * ao mesmo tempo da do outro, como numa travessia, acelerando e depois desacelerando.
     */
    static double shown(long millis, boolean leaving) {
        double f = Math.clamp((millis - LEAD_MILLIS) / (double) SLIDE_MILLIS, 0, 1);
        double crossed = f * f * (3 - 2 * f);
        return leaving ? 1 - crossed : crossed;
    }

    /**
     * Opacidade do texto: na saída, aparece logo; na chegada, fica inteira até {@link #HOLD_MILLIS}
     * e depois some até o fim.
     */
    static double opacity(long millis, boolean leaving) {
        if (leaving) {
            return Math.min(1, millis / (double) APPEAR_MILLIS);
        }
        if (millis <= HOLD_MILLIS) {
            return 1;
        }
        return Math.max(0, 1 - (millis - HOLD_MILLIS) / (double) (END_MILLIS - HOLD_MILLIS));
    }

    static Font arrivalFont(double scale) {
        return new Font(Font.SANS_SERIF, Font.BOLD, (int) Math.round(22 * scale));
    }

    private static final FontRenderContext CONTEXT = new FontRenderContext(null, true, true);

    private static int padding(double scale) {
        return (int) Math.ceil(8 * scale);
    }

    /** Largura e altura do texto com a margem do halo, em pixels. */
    static int[] arrivalSize(Font font, double scale) {
        Rectangle2D r = new TextLayout(arrivalText(), font, CONTEXT).getBounds();
        int pad = padding(scale);
        return new int[] {
            (int) Math.ceil(r.getWidth()) + 2 * pad, (int) Math.ceil(r.getHeight()) + 2 * pad
        };
    }

    /**
     * Pixels do texto, em ARGB pré-multiplicado: claro, com um halo da cor, e deslocado para fora
     * da borda {@code side} na fração que ainda não saiu dela.
     */
    static int[] arrivalPixels(
            Font font, double scale, Side side, double shown, int rgb, int width, int height) {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            TextLayout text = new TextLayout(arrivalText(), font, g.getFontRenderContext());
            Rectangle2D r = text.getBounds();
            int pad = padding(scale);
            double hidden = 1 - shown;
            // O que ainda não saiu fica além da borda, fora da janela.
            double dx = side.dx * hidden * width;
            double dy = side.dy * hidden * height;
            Shape outline =
                    text.getOutline(
                            AffineTransform.getTranslateInstance(
                                    pad - r.getX() + dx, pad - r.getY() + dy));
            Color halo = new Color(rgb);
            for (int i = 3; i >= 1; i--) {
                g.setColor(
                        new Color(
                                halo.getRed(), halo.getGreen(), halo.getBlue(), 70 + 40 * (3 - i)));
                g.setStroke(
                        new BasicStroke(
                                (float) (2.4 * i * scale),
                                BasicStroke.CAP_ROUND,
                                BasicStroke.JOIN_ROUND));
                g.draw(outline);
            }
            g.setColor(Color.WHITE);
            g.fill(outline);
        } finally {
            g.dispose();
        }
        return ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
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
            return put(x, y, w, h, pixels(glow, strip, look, scale, w, h), 255);
        }

        /** Mostra os pixels em {@code (x, y)}, com a opacidade geral {@code alpha}, de 0 a 255. */
        boolean put(int x, int y, int w, int h, int[] p, int alpha) {
            if (!prepare(w, h)) {
                return false;
            }
            bits.write(0, p, 0, p.length);
            WinUser.BLENDFUNCTION blend = new WinUser.BLENDFUNCTION();
            blend.BlendOp = WinUser.AC_SRC_OVER;
            blend.SourceConstantAlpha = (byte) alpha;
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
