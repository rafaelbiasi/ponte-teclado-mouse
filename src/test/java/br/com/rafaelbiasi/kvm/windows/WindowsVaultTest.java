package br.com.rafaelbiasi.kvm.windows;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WindowsVaultTest {
    @TempDir Path dir;

    @Test
    void contentIsProtectedAndReadBack() throws Exception { // RF-143
        WindowsVault vault = new WindowsVault(dir.resolve("pasta").resolve("canal.chave"));
        assertNull(vault.read(), "ainda não gravado");
        byte[] secret = "chave privada de teste".getBytes(StandardCharsets.UTF_8);
        vault.write(secret);
        byte[] stored = Files.readAllBytes(dir.resolve("pasta").resolve("canal.chave"));
        assertFalse(
                new String(stored, StandardCharsets.ISO_8859_1).contains("chave privada"),
                "o arquivo não guarda o conteúdo aberto");
        assertArrayEquals(secret, vault.read());
    }

    @Test
    void alteredFileIsRefused() throws Exception { // RF-143
        Path file = dir.resolve("canal.chave");
        WindowsVault vault = new WindowsVault(file);
        vault.write(new byte[] {1, 2, 3});
        byte[] stored = Files.readAllBytes(file);
        stored[stored.length - 1] ^= 1;
        Files.write(file, stored);
        assertThrows(IOException.class, vault::read);
    }

    @Test
    void setAsideKeepsTheFileWithoutReplacingOneKeptBefore() throws Exception { // RF-143
        Path file = dir.resolve("canal.chave");
        WindowsVault vault = new WindowsVault(file);
        vault.write(new byte[] {1});
        assertEquals("canal.chave.invalida", vault.setAside());
        assertNull(vault.read(), "depois de guardado, nada está gravado");

        vault.write(new byte[] {2});
        assertEquals("canal.chave.invalida-2", vault.setAside());
        assertArrayEquals(
                new byte[] {1}, new WindowsVault(dir.resolve("canal.chave.invalida")).read());
        assertArrayEquals(
                new byte[] {2}, new WindowsVault(dir.resolve("canal.chave.invalida-2")).read());
    }
}
