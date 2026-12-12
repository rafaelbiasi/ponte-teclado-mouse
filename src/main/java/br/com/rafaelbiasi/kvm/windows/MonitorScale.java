package br.com.rafaelbiasi.kvm.windows;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.POINT;
import com.sun.jna.platform.win32.WinUser.HMONITOR;
import com.sun.jna.ptr.IntByReference;

/** Escala do Windows de cada monitor, em porcentagem: 100 equivale a 96 DPI. */
final class MonitorScale {
    private static final int MONITOR_DEFAULTTONEAREST = 2;

    interface Shcore extends Library {
        Shcore INSTANCE = Native.load("shcore", Shcore.class);

        int GetDpiForMonitor(Pointer monitor, int type, IntByReference x, IntByReference y);
    }

    private MonitorScale() {}

    /** Escala do monitor; 100 se o Windows não a informar. */
    static int of(Pointer monitor) {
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

    /**
     * Escala do monitor que contém o ponto, ou do mais próximo. O ponto está em pixels físicos se a
     * thread trabalhar com eles (RF-70).
     */
    static int at(int x, int y) {
        try {
            HMONITOR m =
                    User32.INSTANCE.MonitorFromPoint(
                            new POINT.ByValue(x, y), MONITOR_DEFAULTTONEAREST);
            return m == null ? 100 : of(m.getPointer());
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            return 100;
        }
    }
}
