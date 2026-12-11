package br.com.rafaelbiasi.kvm.windows;

import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Point;
import br.com.rafaelbiasi.kvm.remote.RemoteAgent;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinReg;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Telas, configurações e ponteiro do computador remoto com Windows (RF-123 e RF-130). Coordenadas
 * em pixels reais, independentemente da escala de cada tela, como no computador local (RF-70).
 */
public final class WindowsRemoteDesktop implements RemoteAgent.Desktop {
    private static final Pointer PER_MONITOR_AWARE_V2 = Pointer.createConstant(-4L);
    private static final int SPI_GETMOUSE = 0x0003;
    private static final int SPI_GETMOUSESPEED = 0x0070;
    private static final int DISPLAY_DEVICE_SIZE = 840;

    private volatile Consumer<String> warn = text -> {};

    /** Criada no primeiro uso, para não ter uma thread sem o brilho em uso (RF-150). */
    private EdgeGlowWindow glow;

    interface Shcore extends Library {
        Shcore INSTANCE = Native.load("shcore", Shcore.class);

        int GetDpiForMonitor(Pointer monitor, int type, IntByReference x, IntByReference y);
    }

    @Override
    public void warnings(Consumer<String> warn) {
        this.warn = warn;
    }

    @Override
    public void glow(Glow g, Glow.Look look) {
        EdgeGlowWindow w;
        synchronized (this) {
            if (glow == null) {
                if (g == null) {
                    return;
                }
                glow = new EdgeGlowWindow(text -> warn.accept(text));
            }
            w = glow;
        }
        w.show(g, look);
    }

    @Override
    public List<Message.ScreenInfo> screens() {
        return aware(() -> {
            List<Message.ScreenInfo> found = new ArrayList<>();
            User32.INSTANCE.EnumDisplayMonitors(
                    null,
                    null,
                    (handle, dc, rect, data) -> {
                        WinUser.MONITORINFOEX info = new WinUser.MONITORINFOEX();
                        if (User32.INSTANCE.GetMonitorInfo(handle, info).booleanValue()) {
                            var r = info.rcMonitor;
                            String device = Native.toString(info.szDevice);
                            found.add(
                                    new Message.ScreenInfo(
                                            r.left,
                                            r.top,
                                            r.right - r.left,
                                            r.bottom - r.top,
                                            scale(handle.getPointer()),
                                            (info.dwFlags & WinUser.MONITORINFOF_PRIMARY) != 0,
                                            device.replace("\\\\.\\", ""),
                                            monitorName(device)));
                        }
                        return 1;
                    },
                    new LPARAM(0));
            return found;
        });
    }

    private static int scale(Pointer monitor) {
        IntByReference x = new IntByReference();
        IntByReference y = new IntByReference();
        try {
            return Shcore.INSTANCE.GetDpiForMonitor(monitor, 0, x, y) == 0
                    ? Math.clamp(x.getValue() * 100 / 96, 25, 1000)
                    : 100;
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            return 100;
        }
    }

    /** Nome e modelo do monitor, que ajudam a reconhecer a tela ligada à placa de captura. */
    private static String monitorName(String device) {
        Memory info = new Memory(DISPLAY_DEVICE_SIZE);
        info.clear();
        info.setInt(0, DISPLAY_DEVICE_SIZE);
        if (!Win32.EnumDisplayDevicesW(new WString(device), 0, info, 0)) {
            return "";
        }
        String name = info.getWideString(68);
        String[] id = info.getWideString(328).split("\\\\");
        return id.length > 1 && !id[1].isBlank() ? name + " (" + id[1] + ")" : name;
    }

    @Override
    public Message.Status status() {
        Memory speed = new Memory(4);
        speed.setInt(0, 10);
        Win32.SystemParametersInfoW(SPI_GETMOUSESPEED, 0, speed, 0);
        Memory mouse = new Memory(12);
        mouse.clear();
        Win32.SystemParametersInfoW(SPI_GETMOUSE, 0, mouse, 0);
        return new Message.Status(
                System.getProperty("os.name", "Windows"),
                Math.clamp(speed.getInt(0), 1, 20),
                mouse.getInt(8) != 0,
                easeBetweenScreens(),
                locked(),
                false);
    }

    /**
     * "Facilitar o movimento do cursor entre telas", do Windows 11; ausente nas versões anteriores.
     */
    private static boolean easeBetweenScreens() {
        try {
            String key = "Control Panel\\Cursors";
            String value = "CursorDeadzoneJumpingSetting";
            return Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, key, value)
                    && Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, key, value) != 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Tela de bloqueio ou área de trabalho segura, como a do UAC. */
    private static boolean locked() {
        Pointer desktop = Win32.OpenInputDesktop(0, false, 0x0101);
        if (desktop == null) {
            return true;
        }
        Win32.CloseDesktop(desktop);
        return false;
    }

    @Override
    public Point cursor() {
        return aware(() -> {
            Memory p = new Memory(8);
            return Win32.GetCursorPos(p) ? new Point(p.getInt(0), p.getInt(4)) : null;
        });
    }

    @Override
    public void moveCursor(Point p) {
        aware(() -> Win32.SetCursorPos(p.x(), p.y()));
    }

    /** As coordenadas em pixels reais exigem essa configuração na própria thread. */
    private static <T> T aware(Supplier<T> action) {
        Pointer previous = Win32.SetThreadDpiAwarenessContext(PER_MONITOR_AWARE_V2);
        try {
            return action.get();
        } finally {
            if (previous != null) {
                Win32.SetThreadDpiAwarenessContext(previous);
            }
        }
    }
}
