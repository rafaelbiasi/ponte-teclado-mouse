package br.com.rafaelbiasi.kvm.windows;

import com.sun.jna.Callback;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;

/**
 * Funções do Windows usadas a cada evento, com mapeamento direto e tipos primitivos para custo
 * mínimo.
 */
final class Win32 {
    static final int WH_KEYBOARD_LL = 13;
    static final int WH_MOUSE_LL = 14;

    interface HookProc extends Callback {
        long callback(int code, long wParam, Pointer lParam);
    }

    static {
        Native.register(Win32.class, "user32");
    }

    private Win32() {}

    static native Pointer SetWindowsHookExW(int id, HookProc proc, Pointer module, int thread);

    static native boolean UnhookWindowsHookEx(Pointer hook);

    static native long CallNextHookEx(Pointer hook, int code, long wParam, Pointer lParam);

    static native boolean GetCursorPos(Pointer point);

    static native boolean SetCursorPos(int x, int y);

    static native short GetAsyncKeyState(int vk);

    static native short GetKeyState(int vk);

    static native boolean RegisterRawInputDevices(Pointer devices, int count, int size);

    static native int GetRawInputData(
            Pointer input, int command, Pointer data, Pointer size, int headerSize);

    static native int GetRawInputBuffer(Pointer data, Pointer size, int headerSize);

    static native Pointer SetThreadDpiAwarenessContext(Pointer context);

    static native int MsgWaitForMultipleObjects(
            int count, Pointer handles, boolean waitAll, int millis, int wakeMask);

    static native void keybd_event(byte vk, byte scan, int flags, Pointer extra);

    static native Pointer OpenInputDesktop(int flags, boolean inherit, int access);

    static native boolean CloseDesktop(Pointer desktop);

    static native Pointer GetForegroundWindow();

    static native int GetWindowThreadProcessId(Pointer window, Pointer pid);

    static native boolean ChangeWindowMessageFilterEx(
            Pointer window, int message, int action, Pointer result);

    static native boolean AllowSetForegroundWindow(int pid);

    static native Pointer RegisterSuspendResumeNotification(Pointer recipient, int flags);

    static native boolean UnregisterSuspendResumeNotification(Pointer handle);

    static native Pointer CreateCursor(
            Pointer instance, int hotX, int hotY, int w, int h, byte[] and, byte[] xor);

    static native boolean SetSystemCursor(Pointer cursor, int id);

    static native boolean SystemParametersInfoW(int action, int param, Pointer value, int flags);

    static native boolean EnumDisplayDevicesW(WString device, int index, Pointer info, int flags);

    static native Pointer GetKeyboardLayout(int thread);

    static native short VkKeyScanExW(char c, Pointer layout);

    static native int MapVirtualKeyExW(int code, int type, Pointer layout);

    static native int ToUnicodeEx(
            int vk, int scan, byte[] state, char[] out, int size, int flags, Pointer layout);
}
