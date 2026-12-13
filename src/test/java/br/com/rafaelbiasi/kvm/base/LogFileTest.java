package br.com.rafaelbiasi.kvm.base;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogFileTest {
    @TempDir Path dir;

    private List<String> lines(String name) throws Exception {
        return Files.readAllLines(dir.resolve(name), StandardCharsets.UTF_8);
    }

    @Test
    void nothingIsWrittenUntilEnabled() { // RF-147
        EventLog log = new EventLog();
        LogFile file = new LogFile(dir, log);
        log.info("conectado");
        file.close();
        assertFalse(Files.exists(dir.resolve(LogFile.NAME)));
    }

    @Test
    void linesAreCopiedWithDateAndTime() throws Exception { // RF-147
        EventLog log = new EventLog();
        LogFile file = new LogFile(dir, log);
        file.configure(true, 1024 * 1024, 3);
        log.info("conectado");
        log.warn("lento");
        file.close();
        List<String> lines = lines(LogFile.NAME);
        assertEquals(2, lines.size());
        assertTrue(
                lines.get(0).matches("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d  conectado"),
                lines.get(0));
        assertTrue(lines.get(1).endsWith("  Aviso: lento"), lines.get(1));
    }

    @Test
    void eachExecutionIsSeparatedFromThePreviousOne() throws Exception { // RF-147
        for (String text : List.of("primeira", "segunda")) {
            EventLog log = new EventLog();
            LogFile file = new LogFile(dir, log);
            file.configure(true, 1024 * 1024, 3);
            log.info(text);
            file.close();
        }
        List<String> lines = lines(LogFile.NAME);
        assertEquals(3, lines.size());
        assertTrue(lines.get(0).endsWith("primeira"));
        assertEquals("", lines.get(1));
        assertTrue(lines.get(2).endsWith("segunda"));
    }

    @Test
    void fullFilesRotateAndOnlyTheConfiguredNumberIsKept() throws Exception { // RF-147
        EventLog log = new EventLog();
        LogFile file = new LogFile(dir, log);
        file.configure(true, 200, 2);
        for (int i = 0; i < 40; i++) {
            log.info(String.format("linha %02d", i)); // 30 bytes cada uma
        }
        file.close();
        assertTrue(Files.exists(dir.resolve("registro.1.txt")));
        assertTrue(Files.exists(dir.resolve("registro.2.txt")));
        assertFalse(Files.exists(dir.resolve("registro.3.txt")));
        for (String name : List.of(LogFile.NAME, "registro.1.txt", "registro.2.txt")) {
            assertTrue(Files.size(dir.resolve(name)) <= 200, name);
        }
        assertTrue(lines(LogFile.NAME).getLast().endsWith("linha 39"), "o mais recente fica");
        assertTrue(
                lines("registro.1.txt").getLast().compareTo(lines(LogFile.NAME).getFirst()) < 0,
                "o anterior termina antes do atual");
    }

    @Test
    void aWriteFailureIsWarnedOnceAndSuspendsTheFile() throws Exception { // RF-147
        Path notADirectory = dir.resolve("arquivo");
        Files.writeString(notADirectory, "x");
        EventLog log = new EventLog();
        LogFile file = new LogFile(notADirectory, log);
        file.configure(true, 1024 * 1024, 3);
        log.info("um");
        log.info("dois");
        file.close();
        String text = log.text();
        assertEquals(1, text.split("não pôde ser gravado", -1).length - 1, text);
        assertTrue(text.contains("a gravação fica suspensa"), text);
    }
}
