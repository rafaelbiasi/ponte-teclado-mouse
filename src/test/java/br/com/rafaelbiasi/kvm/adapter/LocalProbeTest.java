package br.com.rafaelbiasi.kvm.adapter;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.channel.Probe;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class LocalProbeTest {
    /** Adaptador com o teste do computador remoto em execução do outro lado. */
    private static final class Remote implements Transport {
        boolean usb = true;
        boolean refuse;
        boolean silent;
        final List<Integer> commands = new ArrayList<>();
        private byte[] pending = {};
        private int sent;

        private void inject(byte[] f) {
            byte[] joined = Arrays.copyOf(pending, pending.length + f.length);
            System.arraycopy(f, 0, joined, pending.length, f.length);
            pending = joined;
        }

        @Override
        public void open() {}

        @Override
        public void setBaud(int baud) {}

        @Override
        public void write(byte[] f) {
            int command = f[3];
            commands.add(command);
            if (command == Ch9329.GET_INFO) {
                byte[] info = {0x38, (byte) (usb ? 1 : 0), 0, 0, 0, 0, 0, 0};
                inject(Ch9329.frame(0, 0x81, info));
            } else if (command == Ch9329.CHANNEL_SEND) {
                if (refuse) {
                    inject(Ch9329.frame(0, 0xC6, (byte) 0xE5));
                    return;
                }
                inject(Ch9329.frame(0, 0x86, (byte) 0));
                if (!silent) {
                    byte[] data = Arrays.copyOfRange(f, 5, f.length - 1);
                    inject(Ch9329.frame(0, 0x87, Probe.echo(data)));
                    inject(Ch9329.frame(0, 0x87, Probe.message(Probe.REMOTE, sent++)));
                }
            }
        }

        @Override
        public int read(byte[] buffer, int timeoutMillis) {
            return poll(buffer);
        }

        @Override
        public int poll(byte[] buffer) {
            int n = Math.min(buffer.length, pending.length);
            System.arraycopy(pending, 0, buffer, 0, n);
            pending = Arrays.copyOfRange(pending, n, pending.length);
            return n;
        }

        @Override
        public void discardInput() {}

        @Override
        public void close() {}
    }

    private final ByteArrayOutputStream text = new ByteArrayOutputStream();
    private final PrintStream out = new PrintStream(text, true, StandardCharsets.UTF_8);

    private String output() {
        return text.toString(StandardCharsets.UTF_8);
    }

    @Test
    void exchangeInBothDirections() { // RF-132
        Remote remote = new Remote();
        assertTrue(LocalProbe.run(remote, 0, 1, out), output());
        assertTrue(output().contains("o canal funciona nos dois sentidos"), output());
        assertTrue(
                remote.commands.stream()
                        .allMatch(c -> c == Ch9329.GET_INFO || c == Ch9329.CHANNEL_SEND),
                "nenhuma tecla, movimento ou gravação: " + remote.commands);
    }

    @Test
    void nothingFromTheRemoteComputerFails() { // RF-132
        Remote remote = new Remote();
        remote.silent = true;
        assertFalse(LocalProbe.run(remote, 0, 1, out));
        assertTrue(output().contains("não houve troca nos dois sentidos"), output());
    }

    @Test
    void adapterNotRecognizedByTheRemoteComputer() {
        Remote remote = new Remote();
        remote.usb = false;
        assertFalse(LocalProbe.run(remote, 0, 1, out));
        assertTrue(output().contains("não o reconheceu pelo USB"), output());
    }

    @Test
    void refusedSendIsExplained() {
        Remote remote = new Remote();
        remote.refuse = true;
        assertFalse(LocalProbe.run(remote, 0, 1, out));
        assertTrue(output().contains("recusou o envio de dados"), output());
    }
}
