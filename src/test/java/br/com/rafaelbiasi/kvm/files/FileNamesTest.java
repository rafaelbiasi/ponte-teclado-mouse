package br.com.rafaelbiasi.kvm.files;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileNamesTest {
    @TempDir Path folder;

    @Test
    void pathsBecomeASimpleName() { // RF-160, CA-88
        assertEquals("evil.exe", FileNames.safe("..\\..\\Windows\\System32\\evil.exe"));
        assertEquals("passwd", FileNames.safe("/etc/passwd"));
        assertEquals("x.txt", FileNames.safe("C:\\x.txt"));
        assertEquals("x.txt", FileNames.safe("\\\\servidor\\pasta\\x.txt"));
        assertEquals("C_x.txt", FileNames.safe("C:x.txt"));
        assertEquals("a.txt_zone", FileNames.safe("a.txt:zone"), "sem fluxo alternativo do NTFS");
    }

    @Test
    void dotsSpacesAndForbiddenCharactersAreRemoved() { // RF-160
        assertEquals("arquivo", FileNames.safe(".."));
        assertEquals("arquivo", FileNames.safe(" . "));
        assertEquals("arquivo", FileNames.safe(""));
        assertEquals("nota.txt", FileNames.safe("nota.txt. . "));
        assertEquals("bashrc", FileNames.safe(".bashrc"));
        assertEquals("a_b_c_d_e_f_.txt", FileNames.safe("a<b>c\"d|e?f*.txt"));
    }

    @Test
    void reversedTextCannotDisguiseTheExtension() { // RF-160, RF-139
        assertEquals("foto_gpj.exe", FileNames.safe("foto\u202Egpj.exe"));
    }

    @Test
    void deviceNamesOfWindowsAreNotUsed() { // RF-160
        assertEquals("_CON", FileNames.safe("CON"));
        assertEquals("_nul.txt", FileNames.safe("nul.txt"));
        assertEquals("_COM1.tar.gz", FileNames.safe("COM1.tar.gz"));
        assertEquals("console.txt", FileNames.safe("console.txt"));
    }

    @Test
    void longNamesKeepTheExtension() { // RF-160
        String name = FileNames.safe("a".repeat(300) + ".pdf");
        assertEquals(FileNames.MAX_LENGTH, name.length());
        assertTrue(name.endsWith("a.pdf"));
        String emoji = FileNames.safe("😀".repeat(150));
        assertFalse(Character.isHighSurrogate(emoji.charAt(emoji.length() - 1)));
    }

    @Test
    void existingFilesAreNeverReplaced() throws IOException { // RF-160, CA-88
        Files.writeString(folder.resolve("foto.png"), "1");
        Files.writeString(folder.resolve("foto (1).png"), "2");
        Path partial = Files.writeString(folder.resolve("~ponte-1.parcial"), "novo");
        Path placed = FileNames.place(folder, "foto.png", partial);
        assertEquals("foto (2).png", placed.getFileName().toString());
        assertEquals("1", Files.readString(folder.resolve("foto.png")));
        assertEquals("2", Files.readString(folder.resolve("foto (1).png")));
        assertEquals("novo", Files.readString(placed));
        assertFalse(Files.exists(partial));
    }

    @Test
    void numberGoesBeforeTheExtension() {
        assertEquals("a.tar (3).gz", FileNames.numbered("a.tar.gz", 3));
        assertEquals("relatório (1).pdf", FileNames.numbered("relatório.pdf", 1));
        assertEquals("LEIAME (2)", FileNames.numbered("LEIAME", 2));
        assertEquals("x.txt", FileNames.numbered("x.txt", 0));
    }
}
