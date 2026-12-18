package br.com.rafaelbiasi.kvm.files;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.channel.TestKeys;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileTransferTest {
    private static final long MILLI = 1_000_000L;

    @TempDir Path temp;

    /** Um computador com a aplicação, ligado ao outro pelo canal, com a pasta dos recebidos. */
    final class Computer implements Endpoint.Listener {
        final Settings settings = new Settings(null);
        final EventLog log = new EventLog();
        final FileTransfer files;
        final Endpoint endpoint;
        final Path folder;

        Computer(int role, String name) {
            this(role, name, Endpoint.FEATURE_FILES);
        }

        Computer(int role, String name, int features) {
            folder = temp.resolve(name);
            with(SettingDefs.FILES_FOLDER, folder.toString());
            files = new FileTransfer(settings, log, role == Endpoint.ROLE_REMOTE);
            endpoint = new Endpoint(role, features, 3_000 * MILLI, TestKeys.of(role), this);
        }

        @Override
        public void stateChanged(Endpoint.State state, int features) {
            if (state == Endpoint.State.CONNECTED) {
                files.connected(endpoint, features);
            } else {
                files.disconnected(endpoint);
            }
        }

        @Override
        public void received(Message message) {
            files.received(endpoint, message);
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

        /** Arquivos com nome final na pasta dos recebidos, sem os temporários. */
        List<String> received() throws IOException {
            if (!Files.isDirectory(folder)) {
                return List.of();
            }
            try (Stream<Path> s = Files.list(folder)) {
                return s.map(p -> p.getFileName().toString())
                        .filter(n -> !n.startsWith(FileTransfer.PARTIAL_PREFIX))
                        .sorted()
                        .toList();
            }
        }

        List<Path> partials() throws IOException {
            if (!Files.isDirectory(folder)) {
                return List.of();
            }
            try (Stream<Path> s = Files.list(folder)) {
                return s.filter(p ->
                                p.getFileName().toString().startsWith(FileTransfer.PARTIAL_PREFIX))
                        .toList();
            }
        }
    }

    private Computer local;
    private Computer remote;

    @BeforeEach
    void computers() {
        local = new Computer(Endpoint.ROLE_LOCAL, "local");
        remote = new Computer(Endpoint.ROLE_REMOTE, "remoto");
    }

    private long now = 1_000_000_000_000L;

    /** Cabo removido: nada passa entre os dois. */
    private boolean cut;

    /** Canal e as duas threads dos arquivos, por {@code millis} ms simulados. */
    private void run(long millis) {
        for (long i = 0; i < millis; i++) {
            now += MILLI;
            transfer(local, remote);
            transfer(remote, local);
            if (i % 10 == 0) {
                local.files.step();
                remote.files.step();
            }
        }
    }

    /**
     * Um bloco por ms em cada sentido, para que as transferências levem algum tempo. Com o cabo
     * removido, os blocos se perdem.
     */
    private void transfer(Computer from, Computer to) {
        byte[] s = from.endpoint.next(now, 63);
        if (s != null && !cut) {
            to.endpoint.receive(s, now);
        }
    }

    /** Os dois sentidos, escolhidos só no computador local (RF-158). */
    private void allowBothWays() {
        local.with(SettingDefs.FILES_TO_REMOTE, true).with(SettingDefs.FILES_FROM_REMOTE, true);
        run(1500);
    }

    private Path file(String name, int size, long seed) throws IOException {
        byte[] data = new byte[size];
        new Random(seed).nextBytes(data);
        Path dir = Files.createDirectories(temp.resolve("origem"));
        return Files.write(dir.resolve(name), data);
    }

    private void send(Computer from, Path path) throws IOException {
        from.files.send(FileTransfer.prepare(path));
    }

    @Test
    void fileArrivesIdenticalInBothDirections() throws IOException { // RF-158, CA-87
        allowBothWays();
        Path photo = file("foto.png", 40_000, 1);
        send(local, photo);
        run(20_000);
        assertEquals(List.of("foto.png"), remote.received());
        assertArrayEquals(
                Files.readAllBytes(photo), Files.readAllBytes(remote.folder.resolve("foto.png")));
        assertTrue(local.log.text().contains("Arquivo foto.png enviado"), local.log.text());

        Path report = file("relatório.pdf", 30_000, 2);
        send(remote, report);
        run(20_000);
        assertArrayEquals(
                Files.readAllBytes(report),
                Files.readAllBytes(local.folder.resolve("relatório.pdf")));
        assertEquals(List.of(), remote.partials());
        assertEquals(List.of(), local.partials());
    }

    @Test
    void directionsAreOffByDefaultAndChosenOnlyOnTheLocalComputer() throws IOException { // RF-158
        // As escolhas gravadas no computador remoto não valem: ele segue o local.
        remote.with(SettingDefs.FILES_TO_REMOTE, true).with(SettingDefs.FILES_FROM_REMOTE, true);
        run(1500);
        assertFalse(local.files.status().canSend());
        assertFalse(remote.files.status().canSend());
        assertEquals("Desligado neste computador", local.files.status().text());
        assertEquals(
                "Desligado nas configurações do computador local", remote.files.status().text());

        // Mesmo pedido, o envio não sai sem o sentido ligado no computador local.
        send(remote, file("a.txt", 100, 3));
        run(2_000);
        assertEquals(List.of(), local.received());
        assertTrue(remote.log.text().contains("não está permitido"), remote.log.text());

        local.with(SettingDefs.FILES_TO_REMOTE, true);
        run(200);
        assertTrue(local.files.status().canSend());
        assertEquals("Ativo: só envia", local.files.status().text());
        assertEquals("Ativo: só recebe", remote.files.status().text());
        assertFalse(remote.files.status().canSend(), "do remoto para o local, ainda desligado");

        local.with(SettingDefs.FILES_FROM_REMOTE, true);
        run(200);
        assertTrue(remote.files.status().canSend());
        assertEquals("Ativo: envia e recebe", remote.files.status().text());
    }

    @Test
    void turningADirectionOffOnTheLocalComputerStopsTheRemoteSending()
            throws IOException { // RF-158
        allowBothWays();
        send(remote, file("grande.bin", 300 << 10, 11));
        run(2_000);
        assertEquals(1, local.partials().size(), "a caminho");
        local.with(SettingDefs.FILES_FROM_REMOTE, false);
        run(2_000);
        assertEquals(List.of(), local.partials(), "o temporário foi apagado");
        assertEquals(List.of(), local.received());
        assertTrue(remote.log.text().contains("grande.bin não foi enviado"), remote.log.text());
        assertFalse(remote.files.status().canCancel());
    }

    @Test
    void largeFilesNeedConfirmationWithTheLocalLimitOnBothComputers() throws IOException { // RF-159
        allowBothWays();
        FileTransfer.Prepared small = FileTransfer.prepare(file("p.bin", 200 << 10, 4));
        FileTransfer.Prepared large = FileTransfer.prepare(file("g.bin", 300 << 10, 5));
        assertFalse(local.files.needsConfirmation(small));
        assertTrue(local.files.needsConfirmation(large), "acima de 256 KB comprimido");
        assertTrue(large.estimate().contains("comprimido; cerca de"), large.estimate());
        assertTrue(large.estimate().contains("com o mouse em uso"), large.estimate());

        local.with(SettingDefs.TRANSFER_CONFIRM, 100);
        run(200);
        assertTrue(remote.files.needsConfirmation(small), "o computador remoto segue o local");
    }

    @Test
    void transferContinuesAfterTheCableIsRemovedAndArrivesIdentical()
            throws IOException { // RF-161, CA-87
        allowBothWays();
        Path big = file("dados.bin", 500 << 10, 6);
        send(local, big);
        run(3_000);
        int before = local.files.status().percent();
        assertTrue(before > 0 && before < 100, "em andamento: " + before);
        assertEquals(List.of(), remote.received(), "incompleto, sem o nome final");
        assertEquals(1, remote.partials().size());

        cut = true;
        run(4_000);
        assertTrue(
                local.files.status().text().contains("continua quando o canal voltar"),
                local.files.status().text());
        cut = false;
        run(60_000);

        assertEquals(List.of("dados.bin"), remote.received());
        assertArrayEquals(
                Files.readAllBytes(big), Files.readAllBytes(remote.folder.resolve("dados.bin")));
        assertEquals(List.of(), remote.partials());
        assertTrue(local.log.text().contains("Continuando o envio de dados.bin"), local.log.text());
    }

    @Test
    void receiverResumesFromItsTemporaryFileAfterReopening() throws IOException { // RF-161
        allowBothWays();
        Path big = file("dados.bin", 200 << 10, 7);
        send(local, big);
        run(1_500);
        Path partial = remote.partials().getFirst();
        long written = Files.size(partial);
        assertTrue(written > 0 && written < 200 << 10, "em andamento: " + written);

        // O programa do computador remoto é reaberto: outra ponta, sem nada na memória.
        cut = true;
        run(4_000);
        Computer reopened = new Computer(Endpoint.ROLE_REMOTE, "remoto");
        remote = reopened;
        cut = false;
        run(60_000);
        assertArrayEquals(
                Files.readAllBytes(big), Files.readAllBytes(reopened.folder.resolve("dados.bin")));
        assertTrue(reopened.log.text().contains("a partir de"), reopened.log.text());
    }

    @Test
    void receivedNameStaysInsideTheFolderAndNeverReplacesAFile()
            throws IOException { // RF-160, CA-88
        allowBothWays();
        Files.createDirectories(remote.folder);
        Files.writeString(remote.folder.resolve("nota.txt"), "original");
        Path source = file("qualquer.txt", 1_000, 8);
        FileTransfer.Prepared real = FileTransfer.prepare(source);
        for (String name : List.of("..\\..\\nota.txt", "../nota.txt", "C:\\Windows\\nota.txt")) {
            local.files.send(
                    new FileTransfer.Prepared(
                            real.path(), name, real.size(), real.sha256(), real.wire()));
            run(5_000);
        }
        assertEquals("original", Files.readString(remote.folder.resolve("nota.txt")));
        assertEquals(
                List.of("nota (1).txt", "nota (2).txt", "nota (3).txt", "nota.txt"),
                remote.received());
        try (Stream<Path> all = Files.walk(temp)) {
            assertEquals(
                    List.of(),
                    all.filter(p -> p.getFileName().toString().startsWith("nota"))
                            .filter(p -> !p.getParent().equals(remote.folder))
                            .toList(),
                    "nada fora da pasta");
        }
    }

    @Test
    void contentThatDoesNotMatchIsDiscarded() throws IOException { // RF-161
        allowBothWays();
        FileTransfer.Prepared p = FileTransfer.prepare(file("x.bin", 5_000, 9));
        byte[] wrong = p.sha256();
        wrong[0] ^= 1;
        local.files.send(new FileTransfer.Prepared(p.path(), "x.bin", p.size(), wrong, p.wire()));
        run(10_000);
        assertEquals(List.of(), remote.received());
        assertEquals(List.of(), remote.partials());
        assertTrue(remote.log.text().contains("não conferiu"), remote.log.text());
        assertTrue(local.log.text().contains("não conseguiu gravar ou conferir"));
    }

    @Test
    void cancellingOnEitherSideDiscardsWhatArrived() throws IOException { // RF-161, RF-163
        allowBothWays();
        send(local, file("a.bin", 300 << 10, 10));
        run(1_000);
        assertTrue(local.files.status().canCancel());
        assertEquals(1, remote.partials().size());
        local.files.cancel();
        run(1_000);
        assertEquals(List.of(), remote.partials());
        assertEquals(List.of(), remote.received());
        assertFalse(local.files.status().canCancel());
        assertTrue(remote.log.text().contains("cancelou o envio de a.bin"), remote.log.text());

        send(local, file("b.bin", 300 << 10, 11));
        run(1_000);
        assertTrue(remote.files.status().canCancel(), "quem recebe também cancela");
        remote.files.cancel();
        run(1_000);
        assertEquals(List.of(), remote.partials());
        assertEquals(List.of(), remote.received());
        assertFalse(local.files.status().canCancel());
        assertTrue(local.log.text().contains("cancelado no outro computador"), local.log.text());
    }

    @Test
    void onlyOneFileAtATime() throws IOException { // RF-162
        allowBothWays();
        send(local, file("a.bin", 300 << 10, 12));
        run(500);
        assertFalse(local.files.status().canSend());
        assertFalse(remote.files.status().canSend());
        send(remote, file("b.bin", 1_000, 13));
        run(1_000);
        assertTrue(remote.log.text().contains("Já há um arquivo em transferência"));
    }

    @Test
    void withoutTheFeatureOnTheOtherSideNothingIsOffered() throws IOException { // RF-112
        local = new Computer(Endpoint.ROLE_LOCAL, "antigo", 0);
        allowBothWays();
        assertFalse(remote.files.status().canSend());
        assertEquals("Sem o programa do outro computador", remote.files.status().text());
    }

    @Test
    void statusShowsProgressWhileSending() throws IOException { // RF-163
        allowBothWays();
        send(local, file("a.bin", 300 << 10, 14));
        run(2_000);
        FileTransfer.Status s = local.files.status();
        assertTrue(s.percent() > 0 && s.percent() < 100, s.toString());
        assertTrue(s.text().startsWith("Enviando a.bin (300,0 KB): "), s.text());
        FileTransfer.Status r = remote.files.status();
        assertTrue(r.text().startsWith("Recebendo a.bin (300,0 KB): "), r.text());
        assertTrue(r.percent() >= 0, r.toString());
        run(60_000);
        assertEquals(-1, local.files.status().percent());
        assertTrue(local.files.status().text().endsWith("Último: a.bin enviado"));
    }
}
