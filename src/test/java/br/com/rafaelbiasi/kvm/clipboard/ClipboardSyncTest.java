package br.com.rafaelbiasi.kvm.clipboard;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.EventLog;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.channel.TestKeys;
import br.com.rafaelbiasi.kvm.channel.TestText;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.config.Settings.ClipboardMode;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class ClipboardSyncTest {
    private static final long MILLI = 1_000_000L;

    /** Área de transferência simulada. */
    static final class FakeClipboard implements ClipboardSync.SystemClipboard {
        long sequence = 1;
        String text;
        boolean confidential;
        boolean busy;
        int reads;
        int writes;

        void copy(String t) {
            text = t;
            confidential = false;
            sequence++;
        }

        void copySecret(String t) {
            text = t;
            confidential = true;
            sequence++;
        }

        @Override
        public long sequence() {
            return sequence;
        }

        @Override
        public ClipboardSync.Content read() {
            if (busy) {
                return null;
            }
            reads++;
            return new ClipboardSync.Content(confidential ? null : text, confidential);
        }

        @Override
        public boolean write(String t) {
            copy(t);
            writes++;
            return true;
        }
    }

    /** Um computador com a aplicação, ligado ao outro pelo canal. */
    static final class Computer implements Endpoint.Listener {
        final Settings settings = new Settings(null);
        final EventLog log = new EventLog();
        final FakeClipboard clipboard = new FakeClipboard();
        final ClipboardSync sync = new ClipboardSync(settings, log, clipboard);
        final Endpoint endpoint;

        Computer(int role) {
            endpoint =
                    new Endpoint(
                            role,
                            Endpoint.FEATURE_CLIPBOARD,
                            3_000 * MILLI,
                            TestKeys.of(role),
                            this);
        }

        @Override
        public void stateChanged(Endpoint.State state, int features) {
            if (state == Endpoint.State.CONNECTED) {
                sync.connected(endpoint, features);
            } else {
                sync.disconnected(endpoint);
            }
        }

        @Override
        public void received(Message message) {
            sync.received(endpoint, message);
        }

        @SuppressWarnings("unchecked")
        <T> Computer with(Setting<T> s, T value) {
            try {
                settings.set((Setting<Object>) s, value);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return this;
        }
    }

    private final Computer local = new Computer(Endpoint.ROLE_LOCAL);
    private final Computer remote = new Computer(Endpoint.ROLE_REMOTE);
    private long now = 1_000_000_000_000L;

    /** Canal e as duas threads da área de transferência, por {@code millis} ms simulados. */
    private void run(long millis) {
        for (long i = 0; i < millis; i++) {
            now += MILLI;
            transfer(local, remote);
            transfer(remote, local);
            if (i % 10 == 0) {
                local.sync.step();
                remote.sync.step();
            }
        }
    }

    private void transfer(Computer from, Computer to) {
        for (byte[] s; (s = from.endpoint.next(now, 63)) != null; ) {
            to.endpoint.receive(s, now);
        }
    }

    private void bothWays() {
        local.with(Settings.CLIPBOARD, ClipboardMode.BOTH);
        remote.with(Settings.CLIPBOARD, ClipboardMode.BOTH);
        run(1500);
    }

    @Test
    void textWithAccentsAndEmojisArrivesIdenticalBothWays() { // CA-53, RF-135
        bothWays();
        assertEquals("Ativa: envia e recebe", local.sync.status().text());
        String text = "Ação: café com pão ✓ 😀\r\n\tsegunda linha";
        local.clipboard.copy(text);
        run(200);
        assertEquals(text, remote.clipboard.text);
        String back = "Resposta 🎉 çÇ";
        remote.clipboard.copy(back);
        run(200);
        assertEquals(back, local.clipboard.text);
        assertTrue(remote.log.text().contains("recebida do outro computador: 47 bytes"));
        assertFalse(remote.log.text().contains("café"), "o registro não mostra o conteúdo");
        assertFalse(local.log.text().contains("Resposta"), "o registro não mostra o conteúdo");
    }

    @Test
    void nothingIsSentWithoutPermissionOnBothComputers() { // CA-54, RF-134
        local.with(Settings.CLIPBOARD, ClipboardMode.BOTH);
        run(1500);
        local.clipboard.copy("não deve sair");
        run(200);
        assertEquals("Desligada no outro computador", local.sync.status().text());
        assertEquals(0, remote.clipboard.writes);
        assertEquals(0, local.clipboard.reads, "o conteúdo nem é lido");

        remote.with(Settings.CLIPBOARD, ClipboardMode.SEND);
        local.with(Settings.CLIPBOARD, ClipboardMode.SEND);
        run(200);
        local.clipboard.copy("também não");
        run(200);
        assertEquals(
                "Os sentidos permitidos nos dois computadores não combinam",
                local.sync.status().text());
        assertEquals(0, remote.clipboard.writes);

        remote.with(Settings.CLIPBOARD, ClipboardMode.RECEIVE);
        run(200);
        assertEquals("Ativa: só envia", local.sync.status().text());
        local.clipboard.copy("agora sim");
        run(200);
        assertEquals("agora sim", remote.clipboard.text);
    }

    @Test
    void whatWasCopiedBeforeIsNotSent() { // RF-134
        local.clipboard.copy("copiado antes");
        bothWays();
        run(500);
        assertEquals(0, remote.clipboard.writes);
    }

    @Test
    void receivedTextIsNotSentBack() { // RF-138
        bothWays();
        local.clipboard.copy("ida");
        run(500);
        assertEquals(1, remote.clipboard.writes);
        assertEquals(0, local.clipboard.writes, "não volta ao computador de origem");
        assertEquals(1, remote.clipboard.reads, "lido para conferir, mas não reenviado");
    }

    @Test
    void confidentialContentIsNotSent() { // RF-137
        bothWays();
        local.clipboard.copySecret("senha");
        run(500);
        assertEquals(0, remote.clipboard.writes);
        assertTrue(local.log.text().contains("confidencial"));
    }

    @Test
    void largeTextWaitsForTheUserAndCanBeCancelled() { // CA-55, RF-136
        local.with(Settings.CLIPBOARD_CONFIRM, 1);
        bothWays();
        local.clipboard.copy(TestText.noise(2_000, 1));
        run(200);
        assertEquals(0, remote.clipboard.writes);
        ClipboardSync.Status waiting = local.sync.status();
        assertTrue(waiting.canSend() && waiting.canCancel(), waiting.toString());
        assertTrue(waiting.text().startsWith("Texto de 2,0 KB copiado ("), waiting.text());
        assertTrue(
                waiting.text().contains("comprimido, cerca de 1 s com o mouse parado"),
                waiting.text());

        local.sync.sendWaiting();
        local.sync.step();
        assertTrue(local.sync.status().text().startsWith("Enviando 2,0 KB: 0%"));
        local.sync.cancel();
        local.sync.step();
        run(500);
        assertEquals(0, remote.clipboard.writes);
        assertFalse(local.sync.status().canCancel());
        assertTrue(local.log.text().contains("cancelado"));

        String other = TestText.noise(2_000, 2);
        local.clipboard.copy(other);
        run(100);
        local.sync.sendWaiting();
        run(500);
        assertEquals(other, remote.clipboard.text);
        assertTrue(local.log.text().contains("enviada ao outro computador: 2,0 KB"));
    }

    @Test
    void textAboveTheLimitIsNeverSent() { // RF-136
        bothWays();
        local.clipboard.copy("z".repeat(Message.MAX_CLIPBOARD + 1));
        run(200);
        assertFalse(local.sync.status().canSend());
        assertEquals(0, remote.clipboard.writes);
        assertTrue(local.log.text().contains("passa de 4,0 MB"));
    }

    @Test
    void confirmationLimitCountsTheCompressedSize() { // RF-136, RF-144
        bothWays();
        String repetitive = "linha de log repetida;".repeat(10_000); // 220 KB
        local.clipboard.copy(repetitive);
        run(2_000);
        assertEquals(repetitive, remote.clipboard.text, "comprimido, fica abaixo de 64 KB");
        assertTrue(local.log.text().contains("enviada ao outro computador: 214,8 KB ("));
    }

    @Test
    void textUpToTheNewLimitArrivesIdentical() { // RF-136
        bothWays();
        String big = "Ação 😀 ".repeat(Message.MAX_CLIPBOARD / 14);
        assertTrue(big.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 3 << 20);
        local.clipboard.copy(big);
        run(5_000);
        assertEquals(big, remote.clipboard.text);
    }

    @Test
    void busyClipboardIsReadOnTheNextStep() { // RF-135
        bothWays();
        local.clipboard.busy = true;
        local.clipboard.copy("depois");
        run(100);
        local.clipboard.busy = false;
        run(200);
        assertEquals("depois", remote.clipboard.text);
    }
}
