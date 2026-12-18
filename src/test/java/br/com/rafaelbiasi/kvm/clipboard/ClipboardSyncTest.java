package br.com.rafaelbiasi.kvm.clipboard;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.channel.TestKeys;
import br.com.rafaelbiasi.kvm.channel.TestText;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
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
        final ClipboardSync sync;
        final Endpoint endpoint;

        Computer(int role) {
            this(
                    role,
                    role == Endpoint.ROLE_REMOTE,
                    Endpoint.FEATURE_CLIPBOARD | Endpoint.FEATURE_CLIPBOARD_LIMIT);
        }

        /**
         * Um programa anterior: no computador remoto, com a própria escolha ({@code followsLocal}
         * falso); nos dois, sem o limite do computador local (RF-154).
         */
        Computer(int role, boolean followsLocal, int features) {
            sync = new ClipboardSync(settings, log, clipboard, followsLocal);
            endpoint = new Endpoint(role, features, 3_000 * MILLI, TestKeys.of(role), this);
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

    private Computer local = new Computer(Endpoint.ROLE_LOCAL);
    private Computer remote = new Computer(Endpoint.ROLE_REMOTE);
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
        local.with(SettingDefs.CLIPBOARD_TO_REMOTE, true)
                .with(SettingDefs.CLIPBOARD_FROM_REMOTE, true);
        run(1500);
    }

    @Test
    void textWithAccentsAndEmojisArrivesIdenticalBothWays() { // CA-53, RF-135
        bothWays();
        assertEquals("Ativa: envia e recebe", local.sync.status().text());
        assertEquals("Ativa: envia e recebe", remote.sync.status().text());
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
    void eachDirectionFollowsTheLocalSettings() { // CA-54, RF-134, RF-154
        run(1500);
        assertEquals("Desligada neste computador", local.sync.status().text());
        assertEquals(
                "Desligada nas configurações do computador local", remote.sync.status().text());
        local.clipboard.copy("não deve sair");
        remote.clipboard.copy("nem daqui");
        run(200);
        assertEquals(0, remote.clipboard.writes);
        assertEquals(0, local.clipboard.writes);
        assertEquals(0, local.clipboard.reads, "o conteúdo nem é lido");
        assertEquals(0, remote.clipboard.reads, "o conteúdo nem é lido");

        local.with(SettingDefs.CLIPBOARD_TO_REMOTE, true);
        run(200);
        assertEquals("Ativa: só envia", local.sync.status().text());
        assertEquals("Ativa: só recebe", remote.sync.status().text());
        remote.clipboard.copy("ainda não");
        local.clipboard.copy("para o remoto");
        run(200);
        assertEquals("para o remoto", remote.clipboard.text);
        assertEquals(0, local.clipboard.writes);
        assertEquals(0, remote.clipboard.reads, "o computador remoto não lê o que não envia");

        local.with(SettingDefs.CLIPBOARD_TO_REMOTE, false)
                .with(SettingDefs.CLIPBOARD_FROM_REMOTE, true);
        run(200);
        assertEquals("Ativa: só recebe", local.sync.status().text());
        assertEquals("Ativa: só envia", remote.sync.status().text());
        local.clipboard.copy("não vai mais");
        remote.clipboard.copy("para o local");
        run(200);
        assertEquals("para o local", local.clipboard.text);
        assertEquals(1, remote.clipboard.writes);
    }

    @Test
    void remoteWaitsForTheLocalSettingsBeforeAnswering() { // RF-154
        local.with(SettingDefs.CLIPBOARD_TO_REMOTE, true)
                .with(SettingDefs.CLIPBOARD_FROM_REMOTE, true);
        for (int i = 0; i < 150; i++) {
            run(10);
            assertNotEquals(
                    "Desligada no outro computador",
                    local.sync.status().text(),
                    "o computador remoto não se declara desligado antes de saber");
        }
        assertEquals("Ativa: envia e recebe", local.sync.status().text());
    }

    @Test
    void anOlderRemoteProgramKeepsItsOwnChoice() { // RF-134, RF-154
        remote = new Computer(Endpoint.ROLE_REMOTE, false, Endpoint.FEATURE_CLIPBOARD);
        bothWays();
        assertEquals("Desligada no outro computador", local.sync.status().text());
        local.clipboard.copy("não deve sair");
        run(200);
        assertEquals(0, remote.clipboard.writes);

        remote.with(SettingDefs.CLIPBOARD_TO_REMOTE, true); // envia, sem receber
        run(200);
        assertEquals("Ativa: só recebe", local.sync.status().text());
        remote.clipboard.copy("de um programa anterior");
        run(200);
        assertEquals("de um programa anterior", local.clipboard.text);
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
        local.with(SettingDefs.TRANSFER_CONFIRM, 1);
        bothWays();
        local.clipboard.copy(TestText.noise(2_000, 1));
        run(200);
        assertEquals(0, remote.clipboard.writes);
        ClipboardSync.Status waiting = local.sync.status();
        assertTrue(waiting.canSend() && waiting.canCancel(), waiting.toString());
        assertTrue(waiting.text().startsWith("Texto de 2,0 KB copiado ("), waiting.text());
        assertTrue(
                waiting.text().contains("comprimido; cerca de 1 s com o mouse parado"),
                waiting.text());
        assertEquals(-1, waiting.percent(), "nada em envio");
        assertTrue(waiting.waiting().startsWith("Texto de 2,0 KB copiado"), waiting.waiting());
        assertTrue(waiting.waiting().contains("com o mouse em uso"), "para a confirmação (RF-159)");

        local.sync.sendWaiting();
        local.sync.step();
        assertTrue(local.sync.status().text().startsWith("Enviando 2,0 KB: 0%"));
        assertEquals(0, local.sync.status().percent(), "a barra de progresso (RF-163)");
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
    void remoteUsesTheLocalConfirmationLimit() { // RF-136, RF-154
        local.with(SettingDefs.TRANSFER_CONFIRM, 1);
        bothWays();
        remote.clipboard.copy(TestText.noise(2_000, 3));
        run(200);
        assertEquals(0, local.clipboard.writes, "o limite do computador remoto, 256 KB, não vale");
        assertTrue(remote.sync.status().canSend(), remote.sync.status().toString());

        local.with(SettingDefs.TRANSFER_CONFIRM, 4096);
        run(200);
        String other = TestText.noise(2_000, 4);
        remote.clipboard.copy(other);
        run(500);
        assertEquals(other, local.clipboard.text, "a mudança chega ao computador remoto");
    }

    @Test
    void withAnOlderLocalProgramTheRemoteKeepsItsOwnLimit() { // RF-136, RF-154
        local = new Computer(Endpoint.ROLE_LOCAL, false, Endpoint.FEATURE_CLIPBOARD);
        local.with(SettingDefs.TRANSFER_CONFIRM, 1);
        bothWays();
        String text = TestText.noise(2_000, 5);
        remote.clipboard.copy(text);
        run(500);
        assertEquals(text, local.clipboard.text, "abaixo dos 256 KB do computador remoto");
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
        assertEquals(repetitive, remote.clipboard.text, "comprimido, fica abaixo de 256 KB");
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
