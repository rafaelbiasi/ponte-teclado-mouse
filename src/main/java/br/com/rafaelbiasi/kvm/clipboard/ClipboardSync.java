package br.com.rafaelbiasi.kvm.clipboard;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.channel.Throughput;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.jspecify.annotations.Nullable;

/**
 * Copiar e colar texto entre os dois computadores (RF-134 a RF-138), igual nos dois papéis. Os
 * sentidos permitidos são definidos no computador local, que os informa; o computador remoto os
 * segue (RF-154). Só o que for copiado depois disso é enviado.
 *
 * <p>A área de transferência é lida e gravada só pela thread {@code area-transferencia}: a do
 * adaptador entrega o que chega e nunca espera por ela. A interface consulta {@link #status} e pede
 * o envio ou o cancelamento, sem esperar.
 */
public final class ClipboardSync {
    /** A área de transferência do sistema. */
    public interface SystemClipboard {
        /** Muda a cada alteração da área de transferência. */
        long sequence();

        /** Conteúdo atual; nulo se não for possível lê-lo agora. */
        Content read();

        /** Falso se não foi possível gravar. */
        boolean write(String text);
    }

    /**
     * {@code text} nulo se não houver texto. {@code confidential}: o programa de origem pediu que o
     * conteúdo não fosse compartilhado, como um gerenciador de senhas (RF-137).
     */
    public record Content(String text, boolean confidential) {}

    /**
     * Situação para a interface: texto, se há envio a pedir e se há algo a cancelar. {@code
     * percent}: progresso do envio, de 0 a 100, ou -1 sem envio (RF-163). {@code waiting}: tamanho
     * e tempo estimado do texto que espera a confirmação, para a pergunta; nulo sem ele (RF-159).
     */
    public record Status(
            String text,
            boolean canSend,
            boolean canCancel,
            int percent,
            @Nullable String waiting) {}

    private static final long POLL_MILLIS = 250;

    private record Incoming(Endpoint from, String text) {}

    private static final Message.ClipboardRules OFF = new Message.ClipboardRules(false, false);

    private final Settings settings;
    private final EventLog log;
    private final SystemClipboard clipboard;

    /** No papel de computador remoto: os sentidos são os informados pelo computador local. */
    private final boolean followsLocal;

    private final ConcurrentLinkedQueue<Incoming> inbox = new ConcurrentLinkedQueue<>();

    /** Outra ponta, se as duas suportarem a área de transferência. */
    private volatile @Nullable Endpoint peer;

    /** O que a outra ponta permite; no computador remoto, o que o computador local permite. */
    private volatile Message.@Nullable ClipboardRules peerRules;

    /** As duas pontas suportam o limite informado pelo computador local (RF-154). */
    private volatile boolean sharedLimit;

    private volatile boolean rulesDue;
    private volatile boolean sendRequested;
    private volatile boolean cancelRequested;
    private volatile boolean stopped;

    // Situação mostrada na interface.
    private volatile @Nullable String waiting;
    private volatile Endpoint.@Nullable Packed waitingPacked;
    private volatile long waitingBytes;
    private volatile long sendingTotal;
    private volatile long sendingLeft;
    private volatile long sendingBytes;

    // Usados só pela thread da área de transferência.
    private Message.@Nullable ClipboardRules sentMode;
    private long lastSequence;
    private boolean started;
    private @Nullable Endpoint sendingTo;

    /** Último texto igual nos dois computadores, enviado ou recebido; não volta a ser enviado. */
    private @Nullable String synced;

    /** {@code followsLocal}: no papel de computador remoto (RF-154). */
    public ClipboardSync(
            Settings settings, EventLog log, SystemClipboard clipboard, boolean followsLocal) {
        this.settings = settings;
        this.log = log;
        this.clipboard = clipboard;
        this.followsLocal = followsLocal;
    }

    /**
     * O que este computador permite. No computador remoto, o espelho do que o computador local
     * permite: envia o que ele recebe e recebe o que ele envia; nada, antes de ele informar.
     */
    private Message.ClipboardRules mode() {
        if (!followsLocal) {
            return new Message.ClipboardRules(
                    settings.get(SettingDefs.CLIPBOARD_TO_REMOTE),
                    settings.get(SettingDefs.CLIPBOARD_FROM_REMOTE),
                    sharedLimit ? settings.get(SettingDefs.TRANSFER_CONFIRM) : 0);
        }
        Message.ClipboardRules r = peerRules;
        return r == null ? OFF : new Message.ClipboardRules(r.receives(), r.sends());
    }

    /**
     * Acima disso, depois da compressão, o envio espera a confirmação (RF-136 e RF-159). No
     * computador remoto, o limite do computador local; o próprio, com um programa do computador
     * local anterior.
     */
    private long confirmBytes() {
        Message.ClipboardRules r = peerRules;
        int kb =
                followsLocal && r != null && r.confirmKb() > 0
                        ? r.confirmKb()
                        : settings.get(SettingDefs.TRANSFER_CONFIRM);
        return kb * 1024L;
    }

    public ClipboardSync start() {
        Thread.ofPlatform()
                .daemon()
                .name("area-transferencia")
                .start(() -> {
                    while (!stopped) {
                        try {
                            step();
                        } catch (RuntimeException e) {
                            log.warn(Texts.get("clipboard.error", e));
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
        if ((features & Endpoint.FEATURE_CLIPBOARD) == 0) {
            disconnected(peer);
            return;
        }
        inbox.clear();
        peerRules = null;
        sharedLimit = (features & Endpoint.FEATURE_CLIPBOARD_LIMIT) != 0;
        rulesDue = true;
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
        switch (m) {
            case Message.ClipboardRules r -> peerRules = r;
            case Message.ClipboardText t -> inbox.add(new Incoming(e, t.text()));
            default -> {}
        }
    }

    // ---------------------------------------------------------------- interface (qualquer thread)

    /** Envia o texto que esperava o pedido do usuário (RF-136). */
    public void sendWaiting() {
        sendRequested = true;
    }

    /** Cancela o envio em andamento ou o que esperava o pedido (RF-136). */
    public void cancel() {
        cancelRequested = true;
    }

    public Status status() {
        Message.ClipboardRules mode = mode();
        Message.ClipboardRules r = peerRules;
        long total = sendingTotal;
        String w = waiting;
        Endpoint.Packed packed = waitingPacked; // gravado antes de waiting
        String details = null;
        int percent = -1;
        String text;
        if (!followsLocal && mode.off()) {
            text = Texts.get("clipboard.offHere");
        } else if (peer == null) {
            text = Texts.get("clipboard.noProgram");
        } else if (r == null) {
            text = Texts.get("clipboard.waitingPeer");
        } else if (mode.off()) {
            text = Texts.get("clipboard.offOnLocal");
        } else if (total > 0) {
            long done = Math.clamp(total - sendingLeft, 0, total);
            percent = (int) (done * 100 / total);
            text = Texts.get("clipboard.sending", size(sendingBytes), percent);
        } else if (w != null && packed != null) {
            details = Texts.get("clipboard.details", size(waitingBytes), estimate(packed));
            text = Texts.get("clipboard.waiting", size(waitingBytes), estimate(packed));
        } else {
            boolean out = mode.sends() && r.receives();
            boolean in = mode.receives() && r.sends();
            text =
                    out && in
                            ? Texts.get("clipboard.both")
                            : out
                                    ? Texts.get("clipboard.sendOnly")
                                    : in
                                            ? Texts.get("clipboard.receiveOnly")
                                            : r.sends() || r.receives()
                                                    ? Texts.get("clipboard.mismatch")
                                                    : Texts.get("clipboard.offThere");
        }
        return new Status(text, w != null, w != null || total > 0, percent, details);
    }

    // ---------------------------------------------------------------- execução

    /** Um passo da thread da área de transferência. */
    void step() {
        if (!started) {
            started = true;
            lastSequence = clipboard.sequence(); // o que já estava copiado não é enviado
        }
        Message.ClipboardRules mode = mode();
        Endpoint p = peer;
        // O computador remoto só informa depois de saber o que o computador local permite.
        if (p != null
                && (rulesDue || !mode.equals(sentMode))
                && (!followsLocal || peerRules != null)) {
            rulesDue = false;
            if (p.send(mode)) {
                sentMode = mode;
            }
        }
        if (cancelRequested) {
            cancelRequested = false;
            if (sendingTotal > 0 || waiting != null) {
                stopSending();
                log.info(Texts.get("clipboard.cancelled"));
            }
        }
        if (sendRequested) {
            sendRequested = false;
            String text = waiting;
            Endpoint.Packed packed = waitingPacked;
            waiting = null;
            waitingPacked = null;
            if (text != null && packed != null && allowedToSend(mode)) {
                transmit(text, packed);
            }
        }
        for (Incoming i; (i = inbox.poll()) != null; ) {
            receive(i, mode);
        }
        poll(mode);
        progress();
    }

    private boolean allowedToSend(Message.ClipboardRules mode) {
        Message.ClipboardRules r = peerRules;
        return mode.sends() && peer != null && r != null && r.receives();
    }

    private void receive(Incoming i, Message.ClipboardRules mode) {
        if (i.from() != peer || !mode.receives()) {
            return;
        }
        if (sendingTotal > 0 || waiting != null) {
            stopSending(); // vale o mais recente, copiado no outro computador
        }
        long bytes = i.text().getBytes(StandardCharsets.UTF_8).length;
        if (clipboard.write(i.text())) {
            synced = i.text();
            log.info(Texts.get("clipboard.received", size(bytes)));
        } else {
            log.warn(Texts.get("clipboard.notWritten"));
        }
    }

    private void poll(Message.ClipboardRules mode) {
        long seq = clipboard.sequence();
        if (seq == lastSequence) {
            return;
        }
        // Só lê o conteúdo quando ele poderia ser enviado.
        if (!allowedToSend(mode)) {
            lastSequence = seq;
            return;
        }
        Content c = clipboard.read();
        if (c == null) {
            return; // em uso por outro programa: tenta de novo no próximo passo
        }
        lastSequence = seq;
        if (sendingTotal > 0 || waiting != null) {
            stopSending(); // o conteúdo mudou: o anterior deixa de valer
        }
        if (c.confidential()) {
            log.info(Texts.get("clipboard.confidential"));
            return;
        }
        String text = c.text();
        if (text == null || text.isEmpty() || text.equals(synced)) {
            return; // sem texto, ou recém-recebido do outro computador (RF-138)
        }
        long bytes = text.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > Message.MAX_CLIPBOARD) {
            log.warn(Texts.get("clipboard.tooLarge", size(Message.MAX_CLIPBOARD)));
        } else {
            // O limite vale pelo que passa no canal, depois da compressão (RF-136 e RF-144).
            Endpoint.Packed packed = Endpoint.pack(new Message.ClipboardText(text));
            if (packed.wireSize() > confirmBytes()) {
                waitingBytes = bytes;
                waitingPacked = packed;
                waiting = text;
                log.info(
                        Texts.get(
                                "clipboard.copiedLarge",
                                size(bytes),
                                estimate(packed),
                                Throughput.slowWarning()));
            } else {
                transmit(text, packed);
            }
        }
    }

    private void transmit(String text, Endpoint.Packed packed) {
        Endpoint p = peer;
        if (p == null) {
            return;
        }
        if (sendingTo == p && sendingTotal > 0) {
            p.bulk().cancel();
        }
        if (p.bulk().send(packed)) {
            synced = text;
            sendingTo = p;
            sendingBytes = text.getBytes(StandardCharsets.UTF_8).length;
            sendingLeft = packed.wireSize();
            sendingTotal = packed.wireSize();
        }
    }

    /** Tamanho comprimido e tempo estimado, com o mouse parado e em uso (RF-136 e RF-159). */
    static String estimate(Endpoint.Packed packed) {
        return Throughput.estimate(packed.wireSize());
    }

    private void progress() {
        long total = sendingTotal;
        if (total == 0) {
            return;
        }
        Endpoint to = sendingTo;
        if (to == null || to != peer) {
            log.warn(Texts.get("clipboard.interrupted"));
            sendingTotal = 0;
            synced = null;
            return;
        }
        long left = to.bulk().unconfirmed();
        sendingLeft = left;
        if (left == 0) {
            sendingTotal = 0;
            log.info(Texts.get("clipboard.sent", size(sendingBytes), size(total)));
        }
    }

    private void stopSending() {
        if (sendingTotal > 0 && sendingTo == peer && sendingTo != null) {
            sendingTo.bulk().cancel();
            synced = null; // a outra ponta não recebeu
        }
        sendingTotal = 0;
        waiting = null;
        waitingPacked = null;
    }

    /** Tamanho para o registro e a interface; o conteúdo nunca é mostrado (RF-138). */
    static String size(long bytes) {
        return Throughput.size(bytes);
    }
}
