package br.com.rafaelbiasi.kvm.windows;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GuardTest {
    @TempDir Path dir;

    @Test
    void libraryExtractedByJnaIsErasedWithItsMarkAndEmptyFolder() throws Exception { // RF-148
        Path folder = Files.createDirectory(dir.resolve("jna--369579489"));
        Path library = Files.writeString(folder.resolve("jna2977361254565872442.dll"), "x");
        Files.writeString(folder.resolve("jna2977361254565872442.dll.x"), "");

        assertTrue(Guard.eraseExtracted(library.toString()));
        assertFalse(Files.exists(folder));
    }

    @Test
    void folderSharedWithOtherProgramsIsKept() throws Exception { // RF-148
        Path folder = Files.createDirectory(dir.resolve("jna--369579489"));
        Path library = Files.writeString(folder.resolve("jna1.dll"), "x");
        Path other = Files.writeString(folder.resolve("jna2.dll"), "x");

        assertTrue(Guard.eraseExtracted(library.toString()));
        assertFalse(Files.exists(library));
        assertTrue(Files.exists(other));
    }

    @Test
    void libraryInstalledInTheSystemIsNeverErased() throws Exception { // RF-148
        Path library = Files.writeString(dir.resolve("jnidispatch.dll"), "x");

        assertTrue(Guard.eraseExtracted(library.toString()));
        assertTrue(Files.exists(library));
        assertTrue(Guard.eraseExtracted(""), "JNA ainda não carregado");
    }

    @Test
    void libraryExtractedByFlatLafIsErasedWithItsMarkAndEmptyFolder() throws Exception { // RF-148
        Path folder = Files.createDirectory(dir.resolve("flatlaf.temp"));
        Path library =
                Files.writeString(
                        folder.resolve("flatlaf-windows-x86_64-266591898925000.dll"), "x");
        Files.writeString(folder.resolve(library.getFileName() + ".delete"), "");

        assertTrue(Guard.eraseFlatLaf(library.toString()));
        assertFalse(Files.exists(folder));
    }

    @Test
    void flatLafFolderWithOtherLibrariesIsKept() throws Exception { // RF-148
        Path folder = Files.createDirectory(dir.resolve("flatlaf.temp"));
        Path library = Files.writeString(folder.resolve("flatlaf-windows-x86_64-1.dll"), "x");
        Path other = Files.writeString(folder.resolve("flatlaf-windows-x86_64-2.dll"), "x");

        assertTrue(Guard.eraseFlatLaf(library.toString()));
        assertFalse(Files.exists(library));
        assertTrue(Files.exists(other));
    }

    @Test
    void onlyTheLibraryExtractedByFlatLafIsErased() throws Exception { // RF-148
        Path elsewhere = Files.writeString(dir.resolve("flatlaf-windows-x86_64-1.dll"), "x");
        Path folder = Files.createDirectory(dir.resolve("flatlaf.temp"));
        Path unknown = Files.writeString(folder.resolve("outra.dll"), "x");

        assertTrue(Guard.eraseFlatLaf(elsewhere.toString()));
        assertTrue(Guard.eraseFlatLaf(unknown.toString()));
        assertTrue(Files.exists(elsewhere));
        assertTrue(Files.exists(unknown));
        assertTrue(Guard.eraseFlatLaf(""), "FlatLaf sem a biblioteca");
    }
}
