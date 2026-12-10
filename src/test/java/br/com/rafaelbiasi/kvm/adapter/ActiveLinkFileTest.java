package br.com.rafaelbiasi.kvm.adapter;

import static org.junit.jupiter.api.Assertions.*;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ActiveLinkFileTest {
    @TempDir Path dir;

    @Test
    void markerRecordsTheConnection() throws Exception { // RF-82
        ActiveLinkFile marker = new ActiveLinkFile(dir.resolve("pasta"));
        assertFalse(marker.exists());
        marker.write("COM7", 115200, 3, true);
        assertTrue(marker.exists());
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(dir.resolve("pasta").resolve("conexao.ativa"))) {
            p.load(r);
        }
        assertEquals("COM7", p.getProperty("porta"));
        assertEquals("115200", p.getProperty("velocidade"));
        assertEquals("3", p.getProperty("endereco"));
        assertEquals("true", p.getProperty("absoluto"));
        marker.clear();
        assertFalse(marker.exists());
        marker.clear(); // sem arquivo, nada acontece
    }

    @Test
    void releaseWithoutUsableDataFails() throws Exception { // RF-82
        ActiveLinkFile marker = new ActiveLinkFile(dir);
        assertFalse(marker.release(), "sem arquivo");
        Files.writeString(dir.resolve("conexao.ativa"), "porta=COM7\nvelocidade=rapida\n");
        assertFalse(marker.release(), "velocidade inválida: nenhuma porta é aberta");
        assertTrue(marker.exists(), "fica para a próxima tentativa");
    }
}
