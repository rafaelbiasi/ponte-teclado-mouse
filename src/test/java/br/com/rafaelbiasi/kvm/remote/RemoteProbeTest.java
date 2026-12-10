package br.com.rafaelbiasi.kvm.remote;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.channel.Probe;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

class RemoteProbeTest {
    /** Canal com o teste do computador local em execução do outro lado. */
    private static final class Port implements RemoteAgent.Port {
        final List<byte[]> written = new CopyOnWriteArrayList<>();
        volatile boolean silent;
        volatile boolean missing;
        volatile boolean closed;
        private int sent;

        @Override
        public void open() throws IOException {
            if (missing) {
                throw new IOException("Adaptador não encontrado.");
            }
        }

        @Override
        public byte[] read() {
            try {
                Thread.sleep(silent ? 60_000 : 20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            return Probe.message(Probe.LOCAL, sent++);
        }

        @Override
        public void write(byte[] data) {
            written.add(data);
        }

        @Override
        public void close() {
            closed = true;
        }

        @Override
        public String description() {
            return "canal simulado";
        }
    }

    private final ByteArrayOutputStream text = new ByteArrayOutputStream();
    private final PrintStream out = new PrintStream(text, true, StandardCharsets.UTF_8);

    private String output() {
        return text.toString(StandardCharsets.UTF_8);
    }

    @Test
    void echoesWhatArrivesAndSendsItsOwn() { // RF-132
        Port port = new Port();
        assertTrue(RemoteProbe.run(port, 1, out), output());
        assertTrue(port.closed);
        assertTrue(
                port.written.stream().anyMatch(w -> Probe.check(w, Probe.ECHO) >= 0),
                "devolve as mensagens do computador local");
        assertTrue(port.written.stream().anyMatch(w -> Probe.check(w, Probe.REMOTE) >= 0));
        assertTrue(output().contains("canal simulado"), output());
        assertTrue(output().contains("dados recebidos do computador local"), output());
    }

    @Test
    void nothingFromTheLocalComputerFails() { // RF-132
        Port port = new Port();
        port.silent = true;
        assertFalse(RemoteProbe.run(port, 1, out));
        assertTrue(output().contains("nada chegou do computador local"), output());
    }

    @Test
    void missingAdapterIsExplained() {
        Port port = new Port();
        port.missing = true;
        assertFalse(RemoteProbe.run(port, 1, out));
        assertTrue(output().contains("Adaptador não encontrado."), output());
    }
}
