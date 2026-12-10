package br.com.rafaelbiasi.kvm.windows;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.ptr.IntByReference;

/** Uma única execução por computador (RF-78). */
public final class SingleInstance {
    private static WinNT.HANDLE mutex;

    private SingleInstance() {}

    /** Falso se já houver uma execução, deste ou de outro usuário. */
    public static boolean acquire() {
        WinNT.HANDLE h = Kernel32.INSTANCE.CreateMutex(null, false, "Global\\PonteTecladoMouse");
        int error = Native.getLastError();
        if (h == null) {
            return error != 5; // acesso negado: pertence a outro usuário
        }
        if (error == 183) {
            Kernel32.INSTANCE.CloseHandle(h);
            return false;
        }
        mutex = h;
        return true;
    }

    public static void release() {
        if (mutex != null) {
            Kernel32.INSTANCE.CloseHandle(mutex);
            mutex = null;
        }
    }

    /** Traz a janela existente para a frente; falso se ela não estiver nesta sessão. */
    public static boolean showExisting() throws InterruptedException {
        // A outra execução pode estar começando.
        for (int i = 0; i < 30; i++) {
            HWND window = User32.INSTANCE.FindWindow(null, WindowsInput.WINDOW_TITLE);
            if (window != null) {
                IntByReference pid = new IntByReference();
                User32.INSTANCE.GetWindowThreadProcessId(window, pid);
                Win32.AllowSetForegroundWindow(pid.getValue());
                User32.INSTANCE.PostMessage(
                        window, WindowsInput.WM_SHOW_APPLICATION, new WPARAM(0), new LPARAM(0));
                return true;
            }
            Thread.sleep(100);
        }
        return false;
    }
}
