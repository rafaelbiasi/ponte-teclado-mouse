package br.com.rafaelbiasi.kvm.base;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EventLogTest {
    @Test
    void levelsAreMarked() { // RF-90
        EventLog log = new EventLog();
        log.info("conectado");
        log.warn("lento");
        log.failure("sem resposta");
        String[] lines = log.text().split("\n");
        assertEquals(3, lines.length);
        assertTrue(lines[0].matches("\\d\\d:\\d\\d:\\d\\d  conectado"), lines[0]);
        assertTrue(lines[1].endsWith("  Aviso: lento"), lines[1]);
        assertTrue(lines[2].endsWith("  FALHA: sem resposta"), lines[2]);
        assertEquals("FALHA: sem resposta", log.last());
    }

    @Test
    void listenerReceivesLevelAndMessage() {
        EventLog log = new EventLog();
        List<String> seen = new ArrayList<>();
        log.listen((level, message) -> seen.add(level + " " + message));
        log.warn("lento");
        log.info("ok");
        assertEquals(List.of("WARNING lento", "INFO ok"), seen);
    }

    @Test
    void copyReceivesTheSameLineWithTheDate() { // RF-147
        EventLog log = new EventLog();
        List<String> copied = new ArrayList<>();
        log.copyTo(copied::add);
        log.warn("lento");
        assertEquals(1, copied.size());
        assertTrue(
                copied.getFirst()
                        .matches("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d  Aviso: lento\n"));
        assertTrue(copied.getFirst().endsWith(log.text()), "a mesma linha da janela");
    }

    @Test
    void oldestLinesLeaveWhenTheLimitIsReached() { // RF-90
        EventLog log = new EventLog();
        log.info("aaaa");
        log.info("bbbb");
        log.info("cccc");
        log.limit(30); // cada linha tem 15 caracteres
        assertFalse(log.text().contains("aaaa"));
        assertTrue(log.text().contains("bbbb"));
        assertTrue(log.text().contains("cccc"));
        log.limit(1);
        assertFalse(log.text().contains("bbbb"));
        assertTrue(log.text().contains("cccc"), "a última linha fica sempre");
    }

    @Test
    void versionChangesWithTheText() {
        EventLog log = new EventLog();
        long v = log.version();
        log.info("x");
        assertTrue(log.version() > v);
        v = log.version();
        log.limit(100);
        assertTrue(log.version() > v);
    }
}
