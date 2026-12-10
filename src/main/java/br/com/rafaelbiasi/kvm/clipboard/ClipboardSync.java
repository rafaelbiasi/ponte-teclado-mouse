package br.com.rafaelbiasi.kvm.clipboard;

import br.com.rafaelbiasi.kvm.EventLog;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.config.Settings;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Copiar e colar texto entre os dois computadores (RF-134 a RF-138), igual nos dois papéis. Só
 * funciona se cada computador permitir o seu sentido, e só o que for copiado depois disso é
 * enviado.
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

    /** Situação para a interface: texto, se há envio a pedir e se há algo a cancelar. */
    public record Status(String text, boolean canSend, boolean canCancel) {}

    private static final long POLL_MILLIS = 250;

    /** Vazão do canal com o mouse parado, para a estimativa de tempo (Anexo A.3 da evolução). */
    static final int CHANNEL_BYTES_PER_SECOND = 6_000;

    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");

    private record Incoming(Endpoint from, String text) {}

    private final Settings settings;
    private final EventLog log;
    private final SystemClipboard clipboard;
    private final ConcurrentLinkedQueue<Incoming> inbox = new ConcurrentLinkedQueue<>();

    /** Outra ponta, se as duas suportarem a área de transferência. */
    private volatile Endpoint peer;

    private volatile Message.ClipboardRules peerRules;
    private volatile boolean rulesDue;
    private volatile boolean sendRequested;
    private volatile boolean cancelRequested;
    private volatile boolean stopped;

    // Situação mostrada na interface.
    private volatile String waiting;
    private volatile Endpoint.Packed waitingPacked;
    private volatile long waitingBytes;
    private volatile long sendingTotal;
    private volatile long sendingLeft;
    private volatile long sendingBytes;

    // Usados só pela thread da área de transferência.
    private Settings.ClipboardMode sentMode;
    private long lastSequence;
    private boolean started;
    private Endpoint sendingTo;

    /** Último texto igual nos dois computadores, enviado ou recebido; não volta a ser enviado. */
    private String synced;

    public ClipboardSync(Settings settings, EventLog log, SystemClipboard clipboard) {
        this.settings = settings;
        this.log = log;
        this.clipboard = clipboard;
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
                            log.warn("Erro na área de transferência: " + e);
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
        rulesDue = true;
        peer = e;
    }

    public void disconnected(Endpoint e) {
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
        Settings.ClipboardMode mode = settings.get(Settings.CLIPBOARD);
        Message.ClipboardRules r = peerRules;
        long total = sendingTotal;
        String w = waiting;
        String text;
        if (mode == Settings.ClipboardMode.OFF) {
            text = "Desligada neste computador";
        } else if (peer == null) {
            text = "Sem o programa do outro computador";
        } else if (r == null) {
            text = "Aguardando o outro computador";
        } else if (total > 0) {
            long done = Math.clamp(total - sendingLeft, 0, total);
            text = "Enviando " + size(sendingBytes) + ": " + done * 100 / total + "%";
        } else if (w != null) {
            Endpoint.Packed packed = waitingPacked;
            text =
                    "Texto de "
                            + size(waitingBytes)
                            + " copiado ("
                            + estimate(packed)
                            + "); o envio aguarda o seu pedido";
        } else {
            boolean out = mode.sends() && r.receives();
            boolean in = mode.receives() && r.sends();
            text =
                    out && in
                            ? "Ativa: envia e recebe"
                            : out
                                    ? "Ativa: só envia"
                                    : in
                                            ? "Ativa: só recebe"
                                            : r.sends() || r.receives()
                                                    ? "Os sentidos permitidos nos dois computadores não combinam"
                                                    : "Desligada no outro computador";
        }
        return new Status(text, w != null, w != null || total > 0);
    }

    // ---------------------------------------------------------------- execução

    /** Um passo da thread da área de transferência. */
    void step() {
        if (!started) {
            started = true;
            lastSequence = clipboard.sequence(); // o que já estava copiado não é enviado
        }
        Settings.ClipboardMode mode = settings.get(Settings.CLIPBOARD);
        Endpoint p = peer;
        if (p != null && (rulesDue || mode != sentMode)) {
            rulesDue = false;
            if (p.send(new Message.ClipboardRules(mode.sends(), mode.receives()))) {
                sentMode = mode;
            }
        }
        if (cancelRequested) {
            cancelRequested = false;
            if (sendingTotal > 0 || waiting != null) {
                stopSending();
                log.info("Envio da área de transferência cancelado.");
            }
        }
        if (sendRequested) {
            sendRequested = false;
            String text = waiting;
            Endpoint.Packed packed = waitingPacked;
            waiting = null;
            waitingPacked = null;
            if (text != null && allowedToSend(mode)) {
                transmit(text, packed);
            }
        }
        for (Incoming i; (i = inbox.poll()) != null; ) {
            receive(i, mode);
        }
        poll(mode);
        progress();
    }

    private boolean allowedToSend(Settings.ClipboardMode mode) {
        Message.ClipboardRules r = peerRules;
        return mode.sends() && peer != null && r != null && r.receives();
    }

    private void receive(Incoming i, Settings.ClipboardMode mode) {
        if (i.from() != peer || !mode.receives()) {
            return;
        }
        if (sendingTotal > 0 || waiting != null) {
            stopSending(); // vale o mais recente, copiado no outro computador
        }
        long bytes = i.text().getBytes(StandardCharsets.UTF_8).length;
        if (clipboard.write(i.text())) {
            synced = i.text();
            log.info("Área de transferência recebida do outro computador: " + size(bytes) + ".");
        } else {
            log.warn("Não foi possível gravar na área de transferência o texto recebido.");
        }
    }

    private void poll(Settings.ClipboardMode mode) {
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
            log.info("O conteúdo copiado foi marcado como confidencial e não foi enviado.");
            return;
        }
        String text = c.text();
        if (text == null || text.isEmpty() || text.equals(synced)) {
            return; // sem texto, ou recém-recebido do outro computador (RF-138)
        }
        long bytes = text.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > Message.MAX_CLIPBOARD) {
            log.warn(
                    "O texto copiado passa de "
                            + size(Message.MAX_CLIPBOARD)
                            + " e não é enviado ao outro computador.");
        } else {
            // O limite vale pelo que passa no canal, depois da compressão (RF-136 e RF-144).
            Endpoint.Packed packed = Endpoint.pack(new Message.ClipboardText(text));
            if (packed.wireSize() > settings.get(Settings.CLIPBOARD_CONFIRM) * 1024L) {
                waitingBytes = bytes;
                waitingPacked = packed;
                waiting = text;
                log.info(
                        "Texto de "
                                + size(bytes)
                                + " copiado ("
                                + estimate(packed)
                                + "). Para enviá-lo ao outro computador, use Enviar cópia.");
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
            p.cancelBulk();
        }
        if (p.sendBulk(packed)) {
            synced = text;
            sendingTo = p;
            sendingBytes = text.getBytes(StandardCharsets.UTF_8).length;
            sendingLeft = packed.wireSize();
            sendingTotal = packed.wireSize();
        }
    }

    /** Tamanho comprimido e tempo estimado com o mouse parado (RF-136). */
    static String estimate(Endpoint.Packed packed) {
        long wire = packed.wireSize();
        long seconds =
                Math.max(1, (wire + CHANNEL_BYTES_PER_SECOND - 1) / CHANNEL_BYTES_PER_SECOND);
        return size(wire)
                + " comprimido, cerca de "
                + (seconds < 60 ? seconds + " s" : (seconds + 59) / 60 + " min")
                + " com o mouse parado";
    }

    private void progress() {
        long total = sendingTotal;
        if (total == 0) {
            return;
        }
        if (sendingTo != peer) {
            log.warn(
                    "O envio da área de transferência foi interrompido: o outro computador deixou de responder.");
            sendingTotal = 0;
            synced = null;
            return;
        }
        long left = sendingTo.bulkUnconfirmed();
        sendingLeft = left;
        if (left == 0) {
            sendingTotal = 0;
            log.info(
                    "Área de transferência enviada ao outro computador: "
                            + size(sendingBytes)
                            + " ("
                            + size(total)
                            + " pelo canal).");
        }
    }

    private void stopSending() {
        if (sendingTotal > 0 && sendingTo == peer && sendingTo != null) {
            sendingTo.cancelBulk();
            synced = null; // a outra ponta não recebeu
        }
        sendingTotal = 0;
        waiting = null;
        waitingPacked = null;
    }

    /** Tamanho para o registro e a interface; o conteúdo nunca é mostrado (RF-138). */
    static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + (bytes == 1 ? " byte" : " bytes");
        }
        if (bytes < 1024 * 1024) {
            return String.format(PT_BR, "%.1f KB", bytes / 1024.0);
        }
        return String.format(PT_BR, "%.1f MB", bytes / (1024.0 * 1024));
    }
}
