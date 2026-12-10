package br.com.rafaelbiasi.kvm.windows;

import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.clipboard.ClipboardSync;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;

/**
 * Área de transferência do Windows, usada nos dois papéis (RF-134). A leitura usa a API do Windows,
 * para conferir as marcas de conteúdo confidencial com a área de transferência aberta; a gravação
 * usa a do Java, que mantém uma janela própria como dona do conteúdo.
 */
public final class WindowsClipboard implements ClipboardSync.SystemClipboard {
    private static final int CF_UNICODETEXT = 13;
    private static final int WRITE_ATTEMPTS = 3;

    interface User extends Library {
        User INSTANCE = Native.load("user32", User.class);

        int GetClipboardSequenceNumber();

        boolean OpenClipboard(Pointer owner);

        boolean CloseClipboard();

        boolean IsClipboardFormatAvailable(int format);

        Pointer GetClipboardData(int format);

        int RegisterClipboardFormatW(WString name);
    }

    interface Kernel extends Library {
        Kernel INSTANCE = Native.load("kernel32", Kernel.class);

        Pointer GlobalLock(Pointer memory);

        boolean GlobalUnlock(Pointer memory);

        // SIZE_T: 64 bits no Windows de 64 bits, o único suportado.
        long GlobalSize(Pointer memory);
    }

    // Formatos com que programas como gerenciadores de senhas pedem que o conteúdo não seja
    // monitorado nem compartilhado (RF-137).
    private final int exclude = register("ExcludeClipboardContentFromMonitorProcessing");
    private final int viewerIgnore = register("Clipboard Viewer Ignore");
    private final int history = register("CanIncludeInClipboardHistory");
    private final int cloud = register("CanUploadToCloudClipboard");

    private static int register(String name) {
        return User.INSTANCE.RegisterClipboardFormatW(new WString(name));
    }

    @Override
    public long sequence() {
        return User.INSTANCE.GetClipboardSequenceNumber() & 0xFFFF_FFFFL;
    }

    @Override
    public ClipboardSync.Content read() {
        User user = User.INSTANCE;
        if (!user.OpenClipboard(null)) {
            return null; // em uso por outro programa
        }
        try {
            boolean confidential =
                    user.IsClipboardFormatAvailable(exclude)
                            || user.IsClipboardFormatAvailable(viewerIgnore)
                            || denied(history)
                            || denied(cloud);
            if (confidential) {
                return new ClipboardSync.Content(null, true);
            }
            return new ClipboardSync.Content(text(), false);
        } finally {
            user.CloseClipboard();
        }
    }

    /** O formato existe e vale zero: o programa de origem não permite o uso. */
    private static boolean denied(int format) {
        if (format == 0 || !User.INSTANCE.IsClipboardFormatAvailable(format)) {
            return false;
        }
        Pointer handle = User.INSTANCE.GetClipboardData(format);
        if (handle == null || Kernel.INSTANCE.GlobalSize(handle) < 4) {
            return false;
        }
        Pointer p = Kernel.INSTANCE.GlobalLock(handle);
        if (p == null) {
            return false;
        }
        try {
            return p.getInt(0) == 0;
        } finally {
            Kernel.INSTANCE.GlobalUnlock(handle);
        }
    }

    private static String text() {
        if (!User.INSTANCE.IsClipboardFormatAvailable(CF_UNICODETEXT)) {
            return null;
        }
        Pointer handle = User.INSTANCE.GetClipboardData(CF_UNICODETEXT);
        if (handle == null) {
            return null;
        }
        // Basta um caractere além do limite para saber que o texto não será enviado.
        int chars =
                (int) Math.min(Kernel.INSTANCE.GlobalSize(handle) / 2, Message.MAX_CLIPBOARD + 1L);
        Pointer p = Kernel.INSTANCE.GlobalLock(handle);
        if (p == null) {
            return null;
        }
        try {
            char[] buffer = p.getCharArray(0, chars);
            int end = 0;
            while (end < buffer.length && buffer[end] != 0) {
                end++;
            }
            return new String(buffer, 0, end);
        } finally {
            Kernel.INSTANCE.GlobalUnlock(handle);
        }
    }

    @Override
    public boolean write(String text) {
        for (int i = 0; i < WRITE_ATTEMPTS; i++) {
            try {
                Toolkit.getDefaultToolkit()
                        .getSystemClipboard()
                        .setContents(new StringSelection(text), null);
                return true;
            } catch (IllegalStateException e) {
                // Em uso por outro programa.
                try {
                    Thread.sleep(50);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }
}
