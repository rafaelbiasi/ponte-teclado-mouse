package br.com.rafaelbiasi.kvm.windows;

import br.com.rafaelbiasi.kvm.adapter.Ch9329;
import br.com.rafaelbiasi.kvm.remote.RemoteAgent;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.SetupApi;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Canal do adaptador visto pelo computador remoto: o HID personalizado do CH9329, com o driver HID
 * padrão do Windows e sem privilégio de administrador (Anexo A.1 da evolução). Relatórios de 65
 * bytes: identificador {@code 00}, quantidade de bytes e dados.
 */
public final class WindowsHidPort implements RemoteAgent.Port {
    /**
     * Fabricante do CH9329. O PID muda conforme o modo do adaptador, por isso a página de uso é que
     * identifica.
     */
    private static final String VENDOR = "vid_1a86";

    private static final int USAGE_PAGE = 0xFFA0;
    private static final int HIDP_STATUS_SUCCESS = 0x00110000;
    private static final Pattern IDS =
            Pattern.compile("vid_([0-9a-f]{4})&pid_([0-9a-f]{4})(?:&mi_([0-9a-f]{2}))?");

    interface Hid extends Library {
        Hid INSTANCE = Native.load("hid", Hid.class);

        void HidD_GetHidGuid(Guid.GUID guid);

        // BOOLEAN do Windows: um único byte.
        byte HidD_GetPreparsedData(WinNT.HANDLE device, PointerByReference data);

        byte HidD_FreePreparsedData(Pointer data);

        int HidP_GetCaps(Pointer data, Pointer caps);
    }

    interface Io extends Library {
        Io INSTANCE = Native.load("kernel32", Io.class);

        boolean CancelIoEx(WinNT.HANDLE file, Pointer overlapped);
    }

    private record Found(String path, int input, int output) {}

    private WinNT.HANDLE reading;
    private WinNT.HANDLE writing;
    private int inputLength;
    private int outputLength;
    private String description = "";

    @Override
    public synchronized void open() throws IOException {
        close();
        Found f = find();
        if (f == null) {
            throw new IOException(
                    "O canal do adaptador não foi encontrado. Confira se o cabo USB do adaptador está "
                            + "ligado a este computador e se o Gerenciador de Dispositivos mostra VID_1A86&PID_E129&MI_03.");
        }
        WinNT.HANDLE[] pair = openExclusive(f.path());
        if (pair == null) {
            int error = Native.getLastError();
            throw new IOException(
                    "O canal do adaptador está em uso por outro programa (erro "
                            + error
                            + "). A aplicação só usa o canal sozinha; feche o outro programa.");
        }
        reading = pair[0];
        writing = pair[1];
        inputLength = f.input();
        outputLength = f.output();
        Matcher m = IDS.matcher(f.path().toLowerCase(Locale.ROOT));
        description =
                m.find()
                        ? ("VID "
                                        + m.group(1)
                                        + ", PID "
                                        + m.group(2)
                                        + (m.group(3) == null ? "" : ", interface " + m.group(3)))
                                .toUpperCase(Locale.ROOT)
                        : "HID";
    }

    @Override
    public byte[] read() throws IOException {
        WinNT.HANDLE h;
        int length;
        synchronized (this) {
            h = reading;
            length = inputLength;
        }
        if (h == null) {
            throw new IOException("O canal não está aberto.");
        }
        byte[] report = new byte[length];
        IntByReference read = new IntByReference();
        if (!Kernel32.INSTANCE.ReadFile(h, report, length, read, null)) {
            throw new IOException(
                    "leitura recusada pelo Windows (erro " + Native.getLastError() + ")");
        }
        int n = report[1] & 0xFF;
        // O chip não confere a quantidade; acima de 63, o conteúdo não é confiável (Anexo A.1).
        if (read.getValue() < 2
                || n == 0
                || n > Ch9329.MAX_CHANNEL_DATA
                || n > read.getValue() - 2) {
            return null;
        }
        return Arrays.copyOfRange(report, 2, 2 + n);
    }

    @Override
    public void write(byte[] data) throws IOException {
        WinNT.HANDLE h;
        int length;
        synchronized (this) {
            h = writing;
            length = outputLength;
        }
        if (h == null) {
            throw new IOException("O canal não está aberto.");
        }
        if (data.length > Ch9329.MAX_CHANNEL_DATA || data.length > length - 2) {
            throw new IllegalArgumentException("Bloco grande demais para o canal.");
        }
        byte[] report = new byte[length];
        report[1] = (byte) data.length;
        System.arraycopy(data, 0, report, 2, data.length);
        IntByReference written = new IntByReference();
        if (!Kernel32.INSTANCE.WriteFile(h, report, length, written, null)) {
            throw new IOException(
                    "envio recusado pelo Windows (erro " + Native.getLastError() + ")");
        }
    }

    @Override
    public synchronized void close() {
        if (reading != null) {
            Io.INSTANCE.CancelIoEx(reading, null); // libera a leitura em andamento
            Kernel32.INSTANCE.CloseHandle(reading);
            reading = null;
        }
        if (writing != null) {
            Kernel32.INSTANCE.CloseHandle(writing);
            writing = null;
        }
    }

    @Override
    public String description() {
        return description;
    }

    /**
     * Identificadores de leitura e de escrita, ou {@code null}. Cada um só admite o outro: enquanto
     * a aplicação usa o canal, nenhum outro programa lê o que chega nem envia em nome dela
     * (RF-140).
     */
    static WinNT.HANDLE[] openExclusive(String path) {
        WinNT.HANDLE read = create(path, WinNT.GENERIC_READ, WinNT.FILE_SHARE_WRITE);
        if (read == null) {
            return null;
        }
        WinNT.HANDLE write = create(path, WinNT.GENERIC_WRITE, WinNT.FILE_SHARE_READ);
        if (write == null) {
            int error = Native.getLastError();
            Kernel32.INSTANCE.CloseHandle(read);
            Kernel32.INSTANCE.SetLastError(error);
            return null;
        }
        return new WinNT.HANDLE[] {read, write};
    }

    static WinNT.HANDLE create(String path, int access, int share) {
        WinNT.HANDLE h =
                Kernel32.INSTANCE.CreateFile(
                        path, access, share, null, WinNT.OPEN_EXISTING, 0, null);
        return h == null || WinBase.INVALID_HANDLE_VALUE.equals(h) ? null : h;
    }

    /** Interface HID do fabricante com a página de uso do canal. */
    private static Found find() {
        Guid.GUID guid = new Guid.GUID();
        Hid.INSTANCE.HidD_GetHidGuid(guid);
        WinNT.HANDLE set =
                SetupApi.INSTANCE.SetupDiGetClassDevs(
                        guid, null, null, SetupApi.DIGCF_PRESENT | SetupApi.DIGCF_DEVICEINTERFACE);
        if (set == null || WinBase.INVALID_HANDLE_VALUE.equals(set)) {
            return null;
        }
        try {
            for (int i = 0; ; i++) {
                SetupApi.SP_DEVICE_INTERFACE_DATA data = new SetupApi.SP_DEVICE_INTERFACE_DATA();
                if (!SetupApi.INSTANCE.SetupDiEnumDeviceInterfaces(set, null, guid, i, data)) {
                    return null;
                }
                String path = path(set, data);
                if (path == null || !path.toLowerCase(Locale.ROOT).contains(VENDOR)) {
                    continue;
                }
                Found f = inspect(path);
                if (f != null) {
                    return f;
                }
            }
        } finally {
            SetupApi.INSTANCE.SetupDiDestroyDeviceInfoList(set);
        }
    }

    private static String path(WinNT.HANDLE set, SetupApi.SP_DEVICE_INTERFACE_DATA data) {
        IntByReference required = new IntByReference();
        SetupApi.INSTANCE.SetupDiGetDeviceInterfaceDetail(set, data, null, 0, required, null);
        if (required.getValue() <= 4) {
            return null;
        }
        Memory detail = new Memory(required.getValue());
        detail.clear();
        detail.setInt(0, 8); // cbSize de SP_DEVICE_INTERFACE_DETAIL_DATA_W em 64 bits
        if (!SetupApi.INSTANCE.SetupDiGetDeviceInterfaceDetail(
                set, data, detail, required.getValue(), null, null)) {
            return null;
        }
        return detail.getWideString(4);
    }

    /** Sem acesso de leitura ou escrita, apenas para conferir a página de uso. */
    private static Found inspect(String path) {
        WinNT.HANDLE h = create(path, 0, WinNT.FILE_SHARE_READ | WinNT.FILE_SHARE_WRITE);
        if (h == null) {
            return null;
        }
        PointerByReference preparsed = new PointerByReference();
        try {
            if (Hid.INSTANCE.HidD_GetPreparsedData(h, preparsed) == 0) {
                return null;
            }
            Memory caps = new Memory(64);
            caps.clear();
            int status = Hid.INSTANCE.HidP_GetCaps(preparsed.getValue(), caps);
            Hid.INSTANCE.HidD_FreePreparsedData(preparsed.getValue());
            int usagePage = caps.getShort(2) & 0xFFFF;
            int input = caps.getShort(4) & 0xFFFF;
            int output = caps.getShort(6) & 0xFFFF;
            return status == HIDP_STATUS_SUCCESS
                            && usagePage == USAGE_PAGE
                            && input >= 3
                            && output >= 3
                    ? new Found(path, input, output)
                    : null;
        } finally {
            Kernel32.INSTANCE.CloseHandle(h);
        }
    }
}
