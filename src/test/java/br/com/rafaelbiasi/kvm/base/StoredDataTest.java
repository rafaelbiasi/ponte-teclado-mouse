package br.com.rafaelbiasi.kvm.base;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.local.Application;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoredDataTest {
    @TempDir Path dir;

    @Test
    void everyFileTheApplicationWritesIsErasedWithTheFolder() throws Exception { // RF-148
        Path home = dir.resolve("PonteTecladoMouse");
        new Settings(home.resolve("configuracoes.properties")).set(SettingDefs.BAUD, 9600);
        EventLog log = new EventLog();
        LogFile file = new LogFile(home, log);
        file.configure(true, 64, 2);
        for (int i = 0; i < 20; i++) {
            log.info("evento " + i);
        }
        file.close();
        assertTrue(Files.exists(home.resolve("registro.2.txt")), "houve rotação");
        for (String name :
                List.of(
                        "configuracoes.properties.tmp",
                        Application.VAULT,
                        Application.VAULT + ".novo",
                        Application.VAULT + ".invalida",
                        Application.VAULT + ".invalida-2",
                        "conexao.ativa")) {
            Files.writeString(home.resolve(name), "x");
        }

        assertEquals(List.of(), StoredData.erase(home));
        assertFalse(Files.exists(home), "a pasta, vazia, também é apagada");
    }

    @Test
    void otherFilesAndTheirFolderAreKept() throws Exception { // RF-148
        Files.writeString(dir.resolve("configuracoes.properties"), "x");
        Files.writeString(dir.resolve("kvm.jar"), "x");
        Files.writeString(dir.resolve("registro.antigo.txt"), "x");

        assertEquals(List.of(), StoredData.erase(dir));
        assertFalse(Files.exists(dir.resolve("configuracoes.properties")));
        assertTrue(Files.exists(dir.resolve("kvm.jar")));
        assertTrue(Files.exists(dir.resolve("registro.antigo.txt")));
    }

    @Test
    void aMissingFolderIsNotAProblem() { // RF-148
        assertEquals(List.of(), StoredData.erase(dir.resolve("nunca criada")));
    }
}
