package br.com.rafaelbiasi.kvm.files;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.channel.Message.FileStatus;
import br.com.rafaelbiasi.kvm.channel.Throughput;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.jspecify.annotations.Nullable;

/**
 * Envio de arquivos entre os dois computadores (RF-158 a RF-163), igual nos dois papéis e sem
 * dependência do Windows. Cada computador decide se envia e se recebe; o envio é sempre pedido pelo
 * usuário, um arquivo por vez.
 *
 * <p>O arquivo vai em partes pela sequência dos arquivos do canal, comprimidas e cifradas como o
 * texto da área de transferência, e só usa o canal quando a área de transferência não o usa
 * (RF-162). Quem recebe grava as partes num arquivo temporário da pasta escolhida, sem o nome
 * final; depois de uma queda do canal, a transferência continua de onde parou, e o arquivo só ganha
 * o nome final depois de conferido (RF-161).
 *
 * <p>Disco e canal são usados só pela thread {@code arquivos}: as do canal entregam o que chega e
 * nunca esperam por ela. A interface consulta {@link #status} e pede o envio ou o cancelamento, sem
 * esperar.
 */
public final class FileTransfer {
    /** Arquivo conferido e pronto para o envio, com o tamanho que passará pelo canal. */
    public record Prepared(Path path, String name, int size, byte[] sha256, long wire) {
        /** Tamanho e tempo estimado, para a pergunta e o registro (RF-159). */
        public String estimate() {
            return Throughput.estimate(wire);
        }
    }

    /**
     * Situação para a interface: texto, progresso de 0 a 100 ou -1 sem transferência, se um envio
     * pode ser pedido e se há algo a cancelar (RF-163).
     */
    public record Status(String text, int percent, boolean canSend, boolean canCancel) {}

    /** Início do nome dos arquivos ainda incompletos, na pasta dos recebidos (RF-161). */
    static final String PARTIAL_PREFIX = "~ponte-";

    static final String PARTIAL_SUFFIX = ".parcial";

    private static final long POLL_MILLIS = 100;

    /**
     * Partes na fila do canal ao mesmo tempo: o bastante para não haver pausa entre elas, e pouco
     * para que cancelar e pausar não esperem.
     */
    private static final int QUEUED_CHUNKS = 2;

    /** Transferências concluídas lembradas, para responder a uma oferta repetida após uma queda. */
    private static final int FINISHED_KEPT = 32;

    private enum Phase {
        /** Sem o canal: continua quando ele voltar. */
        WAITING_CHANNEL,
        /** Oferta enviada, aguardando a resposta. */
        OFFERED,
        SENDING,
        /** Tudo enviado: aguardando a conferência do outro computador. */
        CHECKING
    }

    private record Incoming(Endpoint from, int generation, Message message) {}

    /** Parte na fila do canal: até onde ela vai no arquivo e quanto ocupa no canal. */
    private record Queued(int end, long wire) {}

    /** Envio em andamento; só a thread dos arquivos o altera. */
    private static final class Sending {
        final Prepared file;
        final long id;
        Phase phase = Phase.WAITING_CHANNEL;
        int offeredIn = -1;
        int next;
        int confirmed;
        final ArrayDeque<Queued> queued = new ArrayDeque<>();
        long queuedWire;

        Sending(Prepared file, long id) {
            this.file = file;
            this.id = id;
        }
    }

    /** Recebimento em andamento; só a thread dos arquivos o altera. */
    private static final class Receiving {
        final long id;
        final String name;
        final int size;
        final byte[] sha256;
        final Path folder;
        final Path partial;
        int written;

        Receiving(Message.FileOffer o, String name, Path folder, Path partial) {
            this.id = o.id();
            this.name = name;
            this.size = o.size();
            this.sha256 = o.sha256();
            this.folder = folder;
            this.partial = partial;
        }
    }

    private final Settings settings;
    private final EventLog log;

    /** No papel de computador remoto: o limite de confirmação vem do computador local (RF-159). */
    private final boolean followsLocal;

    private final ConcurrentLinkedQueue<Incoming> inbox = new ConcurrentLinkedQueue<>();
    private final SecureRandom random = new SecureRandom();

    /** Outra ponta, se as duas suportarem os arquivos. */
    private volatile @Nullable Endpoint peer;

    /** Muda a cada conexão, também da mesma ponta, para reoferecer o arquivo (RF-161). */
    private volatile int generation;

    /** O que a outra ponta permite, nesta conexão. */
    private volatile Message.@Nullable FileRules peerRules;

    /**
     * No computador remoto, a última escolha recebida do computador local. Fica de uma conexão para
     * outra: esquecê-la numa queda do cabo cancelaria o que estava a caminho, em vez de retomá-lo
     * (RF-161). O computador local confere a própria escolha antes de enviar ou de aceitar.
     */
    private volatile Message.@Nullable FileRules localRules;

    private volatile @Nullable Prepared requested;
    private volatile boolean cancelRequested;
    private volatile boolean stopped;
    private volatile Status current;

    // Usados só pela thread dos arquivos.
    private @Nullable Sending sending;
    private @Nullable Receiving receiving;
    private Message.@Nullable FileRules sentRules;
    private int rulesSentIn = -1;
    private @Nullable String last;

    /** Resultado das últimas recebidas, para uma oferta repetida depois de uma queda. */
    private final Map<Long, FileStatus> finished =
            new LinkedHashMap<>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, FileStatus> e) {
                    return size() > FINISHED_KEPT;
                }
            };

    /** {@code followsLocal}: no papel de computador remoto. */
    public FileTransfer(Settings settings, EventLog log, boolean followsLocal) {
        this.settings = settings;
        this.log = log;
        this.followsLocal = followsLocal;
        current = compute();
    }

    public FileTransfer start() {
        Thread.ofPlatform()
                .daemon()
                .name("arquivos")
                .start(() -> {
                    while (!stopped) {
                        try {
                            step();
                        } catch (RuntimeException e) {
                            log.warn(Texts.get("files.error", e));
                        }
                        try {
                            Thread.sleep(POLL_MILLIS);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                });
        return this;
    }

    public void stop() {
        stopped = true;
    }

    // ---------------------------------------------------------------- canal (qualquer thread)

    /** A outra ponta conectou; {@code features}, os recursos das duas. */
    public void connected(Endpoint e, int features) {
        if ((features & Endpoint.FEATURE_FILES) == 0) {
            disconnected(peer);
            return;
        }
        peerRules = null;
        generation++;
        peer = e;
    }

    public void disconnected(@Nullable Endpoint e) {
        if (e != null && e == peer) {
            peer = null;
            peerRules = null;
        }
    }

    public void received(Endpoint e, Message m) {
        if (e != peer) {
            return; // de uma conexão anterior
        }
        if (m instanceof Message.FileRules r) {
            peerRules = r;
            if (followsLocal) {
                localRules = r;
            }
        } else {
            inbox.add(new Incoming(e, generation, m));
        }
    }

    // ---------------------------------------------------------------- interface (qualquer thread)

    /**
     * Confere o arquivo e calcula quanto ele ocupará no canal, comprimido em partes como será
     * enviado. Lê o arquivo inteiro: deve ser chamado fora da thread da interface.
     */
    public static Prepared prepare(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException(Texts.get("files.notAFile"));
        }
        if (Files.size(path) > Message.MAX_FILE) {
            throw new IOException(Texts.get("files.tooLarge", Throughput.size(Message.MAX_FILE)));
        }
        MessageDigest sha = sha256();
        long wire = 0;
        int size = 0;
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[Message.FILE_CHUNK];
            for (int n; (n = in.readNBytes(buffer, 0, buffer.length)) > 0; ) {
                if (size + (long) n > Message.MAX_FILE) {
                    throw new IOException(
                            Texts.get("files.tooLarge", Throughput.size(Message.MAX_FILE)));
                }
                sha.update(buffer, 0, n);
                byte[] chunk = Arrays.copyOf(buffer, n);
                wire += Endpoint.pack(new Message.FileData(0, size, chunk)).wireSize();
                size += n;
            }
        }
        return new Prepared(path, path.getFileName().toString(), size, sha.digest(), wire);
    }

    /** Acima do limite, o envio só começa depois de o usuário confirmar o aviso (RF-159). */
    public boolean needsConfirmation(Prepared p) {
        return p.wire() > confirmBytes();
    }

    /** Envia o arquivo, já confirmado, se for possível agora. */
    public void send(Prepared p) {
        requested = p;
    }

    /** Cancela o envio ou o recebimento em andamento (RF-161). */
    public void cancel() {
        cancelRequested = true;
    }

    public Status status() {
        return current;
    }

    /** Pasta dos arquivos recebidos: a escolhida ou, sem escolha, a padrão (RF-160). */
    public Path folder() {
        String chosen = settings.get(SettingDefs.FILES_FOLDER);
        return chosen.isEmpty() ? defaultFolder() : Path.of(chosen).toAbsolutePath().normalize();
    }

    /** A pasta Downloads do usuário. */
    public static Path defaultFolder() {
        return Path.of(System.getProperty("user.home"), "Downloads").toAbsolutePath().normalize();
    }

    // ---------------------------------------------------------------- regras

    /**
     * O que este computador permite. O computador local escolhe os dois sentidos e informa também o
     * limite de confirmação, igual para os dois (RF-158 e RF-159). O computador remoto segue essa
     * escolha: envia o que o local recebe e recebe o que o local envia; sem ela, nada.
     */
    private Message.FileRules mode() {
        if (followsLocal) {
            Message.FileRules r = localRules;
            return r == null
                    ? new Message.FileRules(false, false)
                    : new Message.FileRules(r.receives(), r.sends());
        }
        return new Message.FileRules(
                settings.get(SettingDefs.FILES_TO_REMOTE),
                settings.get(SettingDefs.FILES_FROM_REMOTE),
                settings.get(SettingDefs.TRANSFER_CONFIRM));
    }

    private long confirmBytes() {
        Message.FileRules r = peerRules;
        int kb =
                followsLocal && r != null && r.confirmKb() > 0
                        ? r.confirmKb()
                        : settings.get(SettingDefs.TRANSFER_CONFIRM);
        return kb * 1024L;
    }

    // ---------------------------------------------------------------- execução

    /** Um passo da thread dos arquivos. */
    void step() {
        Endpoint p = peer;
        int g = generation;
        Message.FileRules mode = mode();
        if (p != null && (g != rulesSentIn || !mode.equals(sentRules)) && p.send(mode)) {
            rulesSentIn = g;
            sentRules = mode;
        }
        if (cancelRequested) {
            cancelRequested = false;
            cancelByUser(p);
        }
        Prepared r = requested;
        if (r != null) {
            requested = null;
            start(r, p, mode);
        }
        for (Incoming i; (i = inbox.poll()) != null; ) {
            if (i.from() == p) {
                handle(i, i.from(), g, mode); // o mesmo p, que aqui não é nulo
            }
        }
        // Desligar o envio ou o recebimento interrompe o que estava em andamento.
        if (sending != null && !mode.sends()) {
            abortSending(p, Texts.get("files.sendTurnedOff", sending.file.name()));
        }
        if (receiving != null && !mode.receives()) {
            abortReceiving(p, FileStatus.REFUSED, "files.receiveTurnedOff");
        }
        drive(p, g);
        current = compute();
    }

    private void start(Prepared r, @Nullable Endpoint p, Message.FileRules mode) {
        Message.FileRules rules = peerRules;
        if (sending != null || receiving != null) {
            log.warn(Texts.get("files.busy"));
        } else if (!mode.sends() || p == null || rules == null || !rules.receives()) {
            log.warn(Texts.get("files.notAllowed"));
        } else {
            sending = new Sending(r, random.nextLong());
            log.info(Texts.get("files.sending", r.name(), Throughput.size(r.size()), r.estimate()));
        }
    }

    private void handle(Incoming i, Endpoint p, int g, Message.FileRules mode) {
        switch (i.message()) {
            case Message.FileOffer o -> offer(p, o, mode);
            case Message.FileData d -> data(p, d);
            case Message.FileCancel c -> {
                if (receiving != null && receiving.id == c.id()) {
                    String name = receiving.name;
                    discard(receiving);
                    receiving = null;
                    finished.put(c.id(), FileStatus.CANCELLED);
                    last = Texts.get("files.lastCancelled", name);
                    log.info(Texts.get("files.cancelledThere", name));
                }
            }
            case Message.FileAnswer a -> {
                // Uma resposta de antes de uma queda não vale para a oferta repetida depois dela.
                if (i.generation() == g) {
                    answer(p, a);
                }
            }
            default -> {}
        }
    }

    // ---------------------------------------------------------------- envio

    private void drive(@Nullable Endpoint p, int g) {
        Sending s = sending;
        if (s == null) {
            return;
        }
        if (p == null) {
            s.phase = Phase.WAITING_CHANNEL;
            return;
        }
        if (s.offeredIn != g) {
            // Conexão nova: as partes na fila se perderam, e quem recebe informa o que já tem.
            s.queued.clear();
            s.queuedWire = 0;
            Prepared f = s.file;
            if (p.send(new Message.FileOffer(s.id, f.size(), f.sha256(), f.name()))) {
                s.offeredIn = g;
                s.phase = Phase.OFFERED;
            }
            return;
        }
        if (s.phase != Phase.SENDING) {
            return;
        }
        long confirmedWire = s.queuedWire - p.files().unconfirmed();
        while (!s.queued.isEmpty() && s.queued.peek().wire() <= confirmedWire) {
            Queued q = s.queued.poll();
            confirmedWire -= q.wire();
            s.queuedWire -= q.wire();
            s.confirmed = q.end();
        }
        while (s.next < s.file.size() && s.queued.size() < QUEUED_CHUNKS) {
            byte[] chunk;
            try {
                chunk = read(s.file, s.next);
            } catch (IOException e) {
                abortSending(p, Texts.get("files.readFailed", s.file.name(), e.getMessage()));
                return;
            }
            Endpoint.Packed packed = Endpoint.pack(new Message.FileData(s.id, s.next, chunk));
            if (!p.files().send(packed)) {
                return; // sem conexão: continua na próxima
            }
            s.next += chunk.length;
            s.queued.add(new Queued(s.next, packed.wireSize()));
            s.queuedWire += packed.wireSize();
        }
        if (s.next >= s.file.size() && s.queued.isEmpty()) {
            s.confirmed = s.file.size();
            s.phase = Phase.CHECKING;
        }
    }

    /** Parte do arquivo, lida na hora: o arquivo não fica aberto durante o envio. */
    private static byte[] read(Prepared f, int offset) throws IOException {
        int n = Math.min(Message.FILE_CHUNK, f.size() - offset);
        ByteBuffer b = ByteBuffer.allocate(n);
        try (FileChannel c = FileChannel.open(f.path(), StandardOpenOption.READ)) {
            while (b.hasRemaining()) {
                if (c.read(b, offset + b.position()) < 0) {
                    throw new IOException(Texts.get("files.changed"));
                }
            }
        }
        return b.array();
    }

    private void answer(Endpoint p, Message.FileAnswer a) {
        Sending s = sending;
        if (s == null || s.id != a.id()) {
            return;
        }
        String name = s.file.name();
        switch (a.status()) {
            case ACCEPTED -> {
                if (s.phase != Phase.OFFERED || a.offset() > s.file.size()) {
                    return;
                }
                s.next = a.offset();
                s.confirmed = a.offset();
                s.phase = Phase.SENDING;
                if (a.offset() > 0) {
                    log.info(Texts.get("files.resuming", name, percent(a.offset(), s.file.size())));
                }
            }
            case DONE -> {
                sending = null;
                last = Texts.get("files.lastSent", name);
                log.info(Texts.get("files.sent", name, Throughput.size(s.file.size())));
            }
            default -> {
                p.files().cancel();
                sending = null;
                last = Texts.get("files.lastFailed", name);
                log.warn(Texts.get("files.refused." + a.status().name(), name));
            }
        }
    }

    private void cancelByUser(@Nullable Endpoint p) {
        if (sending != null) {
            String name = sending.file.name();
            if (p != null) {
                p.files().cancel();
                p.send(new Message.FileCancel(sending.id));
            }
            sending = null;
            last = Texts.get("files.lastCancelled", name);
            log.info(Texts.get("files.cancelled", name));
        } else if (receiving != null) {
            abortReceiving(p, FileStatus.CANCELLED, "files.cancelled");
        }
    }

    /** O envio não pode continuar: o outro computador descarta o que já recebeu. */
    private void abortSending(@Nullable Endpoint p, String reason) {
        Sending s = Objects.requireNonNull(sending, "sem envio");
        if (p != null) {
            p.files().cancel();
            p.send(new Message.FileCancel(s.id));
        }
        last = Texts.get("files.lastFailed", s.file.name());
        sending = null;
        log.warn(reason);
    }

    // ---------------------------------------------------------------- recebimento

    private void offer(Endpoint p, Message.FileOffer o, Message.FileRules mode) {
        FileStatus done = finished.get(o.id());
        if (done != null) {
            p.send(new Message.FileAnswer(o.id(), done)); // a resposta se perdeu numa queda
            return;
        }
        String name = FileNames.safe(o.name());
        if (!mode.receives()) {
            p.send(new Message.FileAnswer(o.id(), FileStatus.REFUSED));
            log.info(Texts.get("files.refusedHere", name));
            return;
        }
        if (sending != null) {
            p.send(new Message.FileAnswer(o.id(), FileStatus.BUSY)); // os dois pediram juntos
            return;
        }
        if (receiving != null && receiving.id != o.id()) {
            // Quem envia tem um arquivo por vez: o anterior foi abandonado, como ao reabrir.
            log.info(Texts.get("files.abandoned", receiving.name));
            discard(receiving);
            receiving = null;
        }
        Receiving r = receiving;
        if (r == null) {
            try {
                r = open(o, name);
            } catch (IOException e) {
                p.send(new Message.FileAnswer(o.id(), FileStatus.FAILED));
                log.warn(Texts.get("files.notWritten", name, e.getMessage()));
                return;
            }
            receiving = r;
            log.info(
                    r.written > 0
                            ? Texts.get("files.receivingAgain", name, percent(r.written, r.size))
                            : Texts.get(
                                    "files.receiving", name, Throughput.size(r.size), r.folder));
        }
        p.send(new Message.FileAnswer(o.id(), FileStatus.ACCEPTED, r.written));
        if (r.written == r.size) {
            finish(p, r);
        }
    }

    /**
     * Arquivo temporário da transferência, na pasta escolhida, sem o nome final. Se já existir, de
     * uma conexão ou execução anterior, continua dele (RF-161).
     */
    private Receiving open(Message.FileOffer o, String name) throws IOException {
        Path folder = folder();
        Files.createDirectories(folder);
        Path partial = folder.resolve(partialName(o.id()));
        Receiving r = new Receiving(o, name, folder, partial);
        if (Files.isRegularFile(partial) && Files.size(partial) <= o.size()) {
            r.written = (int) Files.size(partial);
        } else {
            Files.write(partial, new byte[0]);
        }
        return r;
    }

    static String partialName(long id) {
        return PARTIAL_PREFIX + HexFormat.of().toHexDigits(id) + PARTIAL_SUFFIX;
    }

    private void data(Endpoint p, Message.FileData d) {
        Receiving r = receiving;
        if (r == null || r.id != d.id() || d.offset() > r.written) {
            return; // de uma transferência encerrada, ou fora de ordem
        }
        // Depois de uma queda, a parte pode repetir o começo do que já foi gravado.
        int skip = r.written - d.offset();
        byte[] bytes = d.data();
        if (skip >= bytes.length) {
            return;
        }
        if (r.written + (long) bytes.length - skip > r.size) {
            abortReceiving(p, FileStatus.FAILED, "files.tooMuch");
            return;
        }
        try {
            try (FileChannel c = FileChannel.open(r.partial, StandardOpenOption.WRITE)) {
                ByteBuffer b = ByteBuffer.wrap(bytes, skip, bytes.length - skip);
                long at = r.written;
                while (b.hasRemaining()) {
                    at += c.write(b, at);
                }
                c.truncate(at);
            }
        } catch (IOException e) {
            log.warn(Texts.get("files.notWritten", r.name, e.getMessage()));
            abortReceiving(p, FileStatus.FAILED, null);
            return;
        }
        r.written += bytes.length - skip;
        if (r.written == r.size) {
            finish(p, r);
        }
    }

    /** Confere o conteúdo e só então dá o nome final, sem substituir nada (RF-160 e RF-161). */
    private void finish(Endpoint p, Receiving r) {
        receiving = null;
        FileStatus result;
        try {
            if (!MessageDigest.isEqual(hash(r.partial), r.sha256)) {
                discard(r);
                result = FileStatus.FAILED;
                last = Texts.get("files.lastFailed", r.name);
                log.warn(Texts.get("files.mismatch", r.name));
            } else {
                Path target = FileNames.place(r.folder, r.name, r.partial);
                result = FileStatus.DONE;
                last = Texts.get("files.lastReceived", target.getFileName());
                log.info(
                        Texts.get(
                                "files.received",
                                target.getFileName(),
                                Throughput.size(r.size),
                                r.folder));
            }
        } catch (IOException e) {
            discard(r);
            result = FileStatus.FAILED;
            last = Texts.get("files.lastFailed", r.name);
            log.warn(Texts.get("files.notWritten", r.name, e.getMessage()));
        }
        finished.put(r.id, result);
        p.send(new Message.FileAnswer(r.id, result));
    }

    /** O recebimento não pode continuar: o arquivo temporário é apagado. */
    private void abortReceiving(@Nullable Endpoint p, FileStatus status, @Nullable String reason) {
        Receiving r = Objects.requireNonNull(receiving, "sem recebimento");
        receiving = null;
        discard(r);
        finished.put(r.id, status);
        last =
                Texts.get(
                        status == FileStatus.CANCELLED ? "files.lastCancelled" : "files.lastFailed",
                        r.name);
        if (p != null) {
            p.send(new Message.FileAnswer(r.id, status));
        }
        if (reason != null && status == FileStatus.CANCELLED) {
            log.info(Texts.get(reason, r.name));
        } else if (reason != null) {
            log.warn(Texts.get(reason, r.name));
        }
    }

    private void discard(Receiving r) {
        try {
            Files.deleteIfExists(r.partial);
        } catch (IOException e) {
            log.warn(Texts.get("files.notDeleted", r.partial, e.getMessage()));
        }
    }

    private static byte[] hash(Path file) throws IOException {
        MessageDigest sha = sha256();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[64 << 10];
            for (int n; (n = in.read(buffer)) > 0; ) {
                sha.update(buffer, 0, n);
            }
        }
        return sha.digest();
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int percent(long done, long total) {
        return total == 0 ? 100 : (int) (done * 100 / total);
    }

    // ---------------------------------------------------------------- situação

    private Status compute() {
        Message.FileRules mode = mode();
        Endpoint p = peer;
        Message.FileRules r = peerRules;
        Sending s = sending;
        Receiving in = receiving;
        if (s != null) {
            String name = s.file.name();
            int pct = percent(s.confirmed, s.file.size());
            String text =
                    switch (p == null ? Phase.WAITING_CHANNEL : s.phase) {
                        case WAITING_CHANNEL -> Texts.get("files.waitingChannel", name, pct);
                        case OFFERED -> Texts.get("files.offered", name);
                        case SENDING ->
                                Texts.get(
                                        p != null && p.files().paused()
                                                ? "files.paused"
                                                : "files.progress",
                                        name,
                                        Throughput.size(s.file.size()),
                                        pct);
                        case CHECKING -> Texts.get("files.checking", name);
                    };
            return new Status(text, pct, false, true);
        }
        if (in != null) {
            int pct = percent(in.written, in.size);
            String text =
                    p == null
                            ? Texts.get("files.waitingChannel", in.name, pct)
                            : Texts.get(
                                    "files.receivingProgress",
                                    in.name,
                                    Throughput.size(in.size),
                                    pct);
            return new Status(text, pct, false, true);
        }
        String text;
        boolean canSend = false;
        boolean off = !mode.sends() && !mode.receives();
        if (off && !followsLocal) {
            text = Texts.get("files.offHere");
        } else if (p == null) {
            text = Texts.get("files.noProgram");
        } else if (r == null) {
            text = Texts.get("files.waitingPeer");
        } else if (off) {
            text = Texts.get("files.offOnLocal");
        } else {
            boolean out = mode.sends() && r.receives();
            boolean back = mode.receives() && r.sends();
            canSend = out;
            text =
                    out && back
                            ? Texts.get("files.both")
                            : out ? Texts.get("files.sendOnly") : Texts.get("files.receiveOnly");
        }
        String l = last;
        return new Status(l == null ? text : Texts.get("files.last", text, l), -1, canSend, false);
    }
}
