package br.com.rafaelbiasi.kvm.loopback;

import com.sun.jna.Callback;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

/** Funções do Windows usadas pela blindagem dos testes em laço. */
final class Native32 {
    static final int WH_KEYBOARD_LL = 13;
    static final int WH_MOUSE_LL = 14;

    interface HookProc extends Callback {
        long callback(int code, long wParam, Pointer lParam);
    }

    static {
        Native.register(Native32.class, "user32");
    }

    private Native32() {}

    static native Pointer SetWindowsHookExW(int id, HookProc proc, Pointer module, int thread);

    static native boolean UnhookWindowsHookEx(Pointer hook);

    static native long CallNextHookEx(Pointer hook, int code, long wParam, Pointer lParam);

    static native boolean RegisterRawInputDevices(Pointer devices, int count, int size);

    static native int GetRawInputData(
            Pointer input, int command, Pointer data, Pointer size, int headerSize);

    static native int GetRawInputDeviceInfoW(
            Pointer device, int command, Pointer data, Pointer size);

    static native void keybd_event(byte vk, byte scan, int flags, Pointer extra);

    static native void mouse_event(int flags, int dx, int dy, int data, Pointer extra);

    static native short GetKeyState(int vk);

    static native Pointer GetForegroundWindow();

    static native boolean SetForegroundWindow(Pointer window);

    static native int MapVirtualKeyW(int code, int type);

    static native Pointer SetThreadDpiAwarenessContext(Pointer context);
}
