package br.com.rafaelbiasi.kvm;

import br.com.rafaelbiasi.kvm.config.Settings;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Cópia do registro em arquivo, opcional (RF-147). A gravação fica na thread {@code registro}: quem
 * registra, inclusive a thread de captura, nunca espera pelo disco. Ao passar do tamanho, o arquivo
 * passa a {@code registro.1.txt}, os anteriores avançam e os além do número mantido são apagados.
 */
public final class LogFile {
    static final String NAME = "registro.txt";

    /** Maior número de arquivos anteriores aceito pela configuração. */
    static final int MAX_KEEP = 10;

    /** Linhas à espera além das quais as novas são descartadas, se o disco não acompanhar. */
    static final int MAX_QUEUED = 10_000;

    /** Marca de encerramento na fila, reconhecida pela identidade, não pelo texto. */
    @SuppressWarnings("StringOperationCanBeSimplified")
    private static final String END = new String("fim");

    private final Path directory;
    private final EventLog log;
    private final BlockingQueue<String> queue = new LinkedBlockingQueue<>(MAX_QUEUED);
    private final AtomicLong dropped = new AtomicLong();
    private final Thread thread;

    private volatile boolean enabled;

    /** Encerrada: as linhas novas não entram mais na fila. */
    private volatile boolean closed;

    private volatile long maxBytes = 1024 * 1024;
    private volatile int keep = 3;

    /** Configuração mudou: a gravação suspensa por uma falha é tentada de novo. */
    private volatile boolean changed;

    // Somente a thread de gravação.
    private BufferedWriter writer;
    private long size;
    private boolean failed;
    private boolean separated;

    /** Passa a receber as linhas de {@code log}; nada é gravado até {@link #configure}. */
    public LogFile(Path directory, EventLog log) {
        this.directory = directory;
        this.log = log;
        thread = Thread.ofPlatform().daemon().name("registro").start(this::run);
        log.copyTo(this::offer);
    }

    /** Aplica as configurações do registro em arquivo. Pode ser chamado de qualquer thread. */
    public void apply(Settings settings) {
        configure(
                settings.get(Settings.LOG_FILE),
                settings.get(Settings.LOG_FILE_SIZE) * 1024L,
                settings.get(Settings.LOG_FILE_KEEP));
    }

    /** Pode ser chamado de qualquer thread. */
    public void configure(boolean enabled, long maxBytes, int keep) {
        this.maxBytes = maxBytes;
        this.keep = Math.clamp(keep, 0, MAX_KEEP);
        this.enabled = enabled;
        changed = true;
    }

    /** Grava o que estiver à espera e encerra a gravação, esperando no máximo um segundo. */
    public void close() {
        try {
            if (queue.offer(END, 500, TimeUnit.MILLISECONDS)) {
                closed = true;
                thread.join(1000);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Nunca bloqueia (RQ-02). */
    private void offer(String line) {
        if (enabled && !closed && !queue.offer(line)) {
            dropped.incrementAndGet();
        }
    }

    private void run() {
        try {
            while (true) {
                String line = queue.take();
                if (line == END) {
                    closeWriter();
                    return;
                }
                if (changed) {
                    changed = false;
                    failed = false;
                }
                if (!enabled) {
                    closeWriter();
                    continue;
                }
                if (failed) {
                    continue;
                }
                try {
                    write(line);
                    if (queue.isEmpty()) {
                        writer.flush(); // o que já chegou sobrevive ao encerramento à força
                    }
                } catch (IOException e) {
                    failed = true;
                    closeWriter();
                    log.warn(
                            "O registro não pôde ser gravado em "
                                    + NAME
                                    + " ("
                                    + e.getMessage()
                                    + "); a gravação fica suspensa até as configurações serem"
                                    + " salvas de novo ou a aplicação ser reaberta.");
                }
            }
        } catch (InterruptedException e) {
            closeWriter();
        }
    }

    private void write(String line) throws IOException {
        if (writer == null) {
            open();
        }
        long lost = dropped.getAndSet(0);
        if (lost > 0) {
            line = "(" + lost + " linhas do registro não foram gravadas a tempo)\n" + line;
        }
        long bytes = line.getBytes(StandardCharsets.UTF_8).length;
        if (size > 0 && size + bytes > maxBytes) {
            rotate();
        }
        writer.write(line);
        size += bytes;
    }

    private void open() throws IOException {
        Files.createDirectories(directory);
        Path file = directory.resolve(NAME);
        size = Files.exists(file) ? Files.size(file) : 0;
        writer =
                Files.newBufferedWriter(
                        file,
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.APPEND);
        if (!separated && size > 0) {
            // Separa esta execução da anterior.
            writer.write("\n");
            size++;
        }
        separated = true;
    }

    private void rotate() throws IOException {
        writer.close();
        writer = null;
        int k = keep;
        for (int i = MAX_KEEP; i > k; i--) {
            Files.deleteIfExists(rotated(i));
        }
        for (int i = k - 1; i >= 1; i--) {
            if (Files.exists(rotated(i))) {
                Files.move(rotated(i), rotated(i + 1), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        Path file = directory.resolve(NAME);
        if (k > 0) {
            Files.move(file, rotated(1), StandardCopyOption.REPLACE_EXISTING);
        } else {
            Files.deleteIfExists(file);
        }
        open();
    }

    private Path rotated(int i) {
        return directory.resolve("registro." + i + ".txt");
    }

    private void closeWriter() {
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException e) {
                // O que não foi gravado se perde; o registro na memória continua.
            }
            writer = null;
        }
    }
}
