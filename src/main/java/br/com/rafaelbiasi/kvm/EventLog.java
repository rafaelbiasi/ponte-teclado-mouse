package br.com.rafaelbiasi.kvm;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.function.BiConsumer;

/** Registro de eventos com tamanho limitado (RF-90). Nunca recebe o conteúdo digitado (RF-91). */
public final class EventLog {
    public enum Level {
        INFO,
        WARNING,
        FAILURE
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final ArrayDeque<String> lines = new ArrayDeque<>();
    private volatile BiConsumer<Level, String> listener = (l, m) -> {};
    private volatile String last = "";
    private int size;
    private int limit = 24_000;
    private long version;

    public void info(String message) {
        add(Level.INFO, message);
    }

    public void warn(String message) {
        add(Level.WARNING, message);
    }

    public void failure(String message) {
        add(Level.FAILURE, message);
    }

    private void add(Level level, String message) {
        String prefix =
                level == Level.FAILURE ? "FALHA: " : level == Level.WARNING ? "Aviso: " : "";
        String line = LocalTime.now().format(TIME) + "  " + prefix + message + "\n";
        synchronized (this) {
            lines.add(line);
            size += line.length();
            trim();
            version++;
        }
        last = prefix + message;
        listener.accept(level, message);
    }

    private void trim() {
        while (size > limit && lines.size() > 1) {
            size -= lines.remove().length();
        }
    }

    public synchronized void limit(int characters) {
        limit = characters;
        trim();
        version++;
    }

    public synchronized long version() {
        return version;
    }

    public synchronized String text() {
        return String.join("", lines);
    }

    public String last() {
        return last;
    }

    /** O ouvinte não pode bloquear: é chamado pelas threads de captura e de comunicação. */
    public void listen(BiConsumer<Level, String> l) {
        listener = l;
    }
}
