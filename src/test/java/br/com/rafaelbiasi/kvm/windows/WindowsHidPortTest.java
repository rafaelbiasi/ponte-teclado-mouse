package br.com.rafaelbiasi.kvm.windows;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinNT;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A interface HID segue a mesma verificação de compartilhamento do Windows que um arquivo comum,
 * usado aqui no lugar do adaptador.
 */
class WindowsHidPortTest {
    private static final int SHARE_ALL = WinNT.FILE_SHARE_READ | WinNT.FILE_SHARE_WRITE;

    @TempDir Path dir;

    @Test
    void noOtherProgramReadsOrWritesTheChannelWhileInUse() throws Exception { // RF-140
        String path = Files.createFile(dir.resolve("canal")).toString();
        WinNT.HANDLE[] pair = WindowsHidPort.openExclusive(path);
        assertNotNull(pair);
        try {
            assertNull(WindowsHidPort.create(path, WinNT.GENERIC_READ, SHARE_ALL));
            assertNull(WindowsHidPort.create(path, WinNT.GENERIC_WRITE, SHARE_ALL));
            // Sem leitura nem escrita, como na busca do adaptador, continua possível.
            WinNT.HANDLE query = WindowsHidPort.create(path, 0, SHARE_ALL);
            assertNotNull(query);
            Kernel32.INSTANCE.CloseHandle(query);
        } finally {
            close(pair);
        }
    }

    @Test
    void channelInUseByAnotherProgramIsNotOpened() throws Exception { // RF-140
        String path = Files.createFile(dir.resolve("canal")).toString();
        // Com outro programa escrevendo, a leitura abre e a escrita é recusada: a leitura não
        // pode ficar aberta.
        for (int access : new int[] {WinNT.GENERIC_READ, WinNT.GENERIC_WRITE}) {
            WinNT.HANDLE other = WindowsHidPort.create(path, access, SHARE_ALL);
            assertNotNull(other);
            try {
                assertNull(WindowsHidPort.openExclusive(path));
            } finally {
                Kernel32.INSTANCE.CloseHandle(other);
            }
            WinNT.HANDLE[] pair = WindowsHidPort.openExclusive(path);
            assertNotNull(pair, "nada da tentativa recusada pode ficar aberto");
            close(pair);
        }
    }

    private static void close(WinNT.HANDLE[] pair) {
        for (WinNT.HANDLE h : pair) {
            Kernel32.INSTANCE.CloseHandle(h);
        }
    }
}
