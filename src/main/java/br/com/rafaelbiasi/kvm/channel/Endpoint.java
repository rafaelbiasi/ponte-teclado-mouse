package br.com.rafaelbiasi.kvm.channel;

import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import org.jspecify.annotations.Nullable;

/**
 * Uma das pontas do canal, igual nos dois computadores (RF-112 e RF-116 a RF-121). Não usa threads
 * nem relógio próprios: quem a usa entrega o que chega em {@link #receive} e pede o que enviar em
 * {@link #next}, que também percebe a ausência da outra ponta. Os métodos podem ser chamados de
 * qualquer thread e não esperam por nada; o ouvinte é chamado fora da trava interna.
 *
 * <ul>
 *   <li>Apresentação a cada meio segundo, que também serve de sinal de presença. As pontas se
 *       reconhecem quando cada uma devolve o número da sessão da outra, o que funciona em qualquer
 *       ordem de início.
 *   <li>Em seguida, a troca de chaves (RF-141): cada ponta mostra sua identidade e uma chave
 *       temporária, e o computador remoto se compromete com as suas antes de ver as do computador
 *       local, para que ninguém no meio escolha chaves que repitam o código (RF-142). A conexão só
 *       é usada quando cada ponta confia na identidade da outra, pareada antes ou confirmada pelo
 *       código, e recebe dela a confirmação cifrada com as chaves novas.
 *   <li>Mensagens confiáveis: comprimidas quando isso as reduz (RF-144), cifradas com marca de 16
 *       bytes, divididas em fragmentos numerados, confirmados de forma acumulada e reenviados a
 *       partir do primeiro não confirmado. Repetidos são ignorados.
 *   <li>Mensagens de menor prioridade, como a área de transferência: iguais, em uma sequência
 *       própria, que só usa o canal quando a principal não tem nada a enviar (RF-118).
 *   <li>Arquivos: iguais, em outra sequência, que só usa o canal quando a da área de transferência
 *       não está em uso. Assim, um texto copiado pausa o arquivo, que continua sozinho depois dele
 *       (RF-162).
 *   <li>Posições e o brilho na borda: não são reenviados, e vale só o mais recente (RF-117 e
 *       RF-150). Eles e as confirmações levam marca de 4 bytes, para caber nos blocos de 16 bytes
 *       (RF-145).
 * </ul>
 */
public final class Endpoint {
    public enum State {
        ABSENT,
        /** Aguardando a confirmação do código (RF-142). */
        PAIRING,
        /** O usuário recusou o código; vale até uma nova sessão. */
        REJECTED,
        CONNECTED,
        INCOMPATIBLE,
        /**
         * Desativado por marcas de autenticidade inválidas demais (RF-145); vale até o fim desta
         * ponta.
         */
        BLOCKED
    }

    public interface Listener {
        /** {@code features}: recursos que as duas pontas suportam, se conectado. */
        void stateChanged(State state, int features);

        void received(Message message);

        /** Aviso para o registro. */
        default void warning(String text) {}
    }

    /**
     * Pareamento pedido: o código, se a outra ponta substitui um computador já pareado e se este
     * lado já confirmou, aguardando o outro.
     */
    public record PairingRequest(String code, boolean replacing, boolean confirmedHere) {}

    /** Mensagem já comprimida, pronta para o envio (RF-144). */
    public static final class Packed {
        private final byte[] plain;
        private final int original;

        private Packed(byte[] plain, int original) {
            this.plain = plain;
            this.original = original;
        }

        /** Bytes da mensagem antes da compressão. */
        public int original() {
            return original;
        }

        /** Bytes que passam pelo canal, já com a cifra. */
        public int wireSize() {
            return plain.length + ENVELOPE_OVERHEAD;
        }
    }

    /** Muda quando o formato deixa de ser compatível com o anterior (RF-113). */
    public static final int VERSION = 2;

    public static final int ROLE_LOCAL = 1;
    public static final int ROLE_REMOTE = 2;
    public static final int FEATURE_SCREENS = 1;
    public static final int FEATURE_POSITION = 2;
    public static final int FEATURE_CLIPBOARD = 4;
    public static final int FEATURE_GLOW = 8;

    /** O computador remoto acende o próprio brilho da borda de retorno (RF-152). */
    public static final int FEATURE_RETURN_GLOW = 16;

    /**
     * O computador remoto usa o limite do computador local para enviar o texto copiado sem
     * confirmação (RF-136 e RF-154).
     */
    public static final int FEATURE_CLIPBOARD_LIMIT = 32;

    /** O brilho no computador remoto acende só nas telas de chegada (RF-155). */
    public static final int FEATURE_ENTRY_SCREENS = 64;

    /** Envio de arquivos, pela sequência própria (RF-158). */
    public static final int FEATURE_FILES = 128;

    /**
     * Chegada destacada no computador remoto; ver PortalStreak. Vai no segundo byte de recursos da
     * apresentação, que as versões anteriores ignoram. Fora da especificação de propósito.
     */
    public static final int FEATURE_ARRIVAL = 256;

    /** Indicação do bloco avulso: posição disponível. */
    static final int POSITION_AVAILABLE = 1;

    /** Indicação do bloco avulso: brilho na borda, no lugar da posição (RF-150). */
    static final int GLOW_DATAGRAM = 2;

    /**
     * Meio segundo: com a ausência de 3 s, tolera cerca de cinco apresentações perdidas seguidas
     * (RF-114).
     */
    static final long HELLO_NANOS = 500_000_000L;

    /**
     * Intervalo entre blocos de menor prioridade durante o controle do computador remoto, para não
     * atrasar o mouse (RF-120).
     */
    public static final long CONTROL_BULK_NANOS = 20_000_000L;

    /** Marcas inválidas aceitas por sessão antes de recomeçar com chaves novas (RF-145). */
    static final int FORGERY_LIMIT = 1000;

    /**
     * Reinícios por marcas inválidas que desativam o canal (RF-145): sem esse limite, cada reinício
     * daria mais {@link #FORGERY_LIMIT} tentativas de forjar uma marca curta.
     */
    static final int FORGERY_RESTARTS = 3;

    /** Número de envio e marca de cada mensagem cifrada. */
    private static final int ENVELOPE_OVERHEAD = 2 + SessionKeys.TAG;

    /** Mensagens menores não ganham com a compressão. */
    private static final int COMPRESS_FROM = 32;

    // Conteúdo das mensagens cifradas.
    private static final int FINISH = 0;
    private static final int PLAIN = 1;
    private static final int DEFLATED = 2;

    private final int role;
    private final int features;
    private final long absenceNanos;
    private final Listener listener;
    private final Pairing pairing;
    private final Object bulkLock = new Object();

    private int session;
    private State state = State.ABSENT;
    private int peerSession;
    private int peerFeatures;
    private long lastHeard;
    private long nextHello = Long.MIN_VALUE;
    private long invalid;
    private long forged;

    /** As sessões se reconheceram: troca de chaves em andamento ou concluída. */
    private boolean linked;

    /** Troca de chaves da sessão atual; nula antes de as sessões se reconhecerem. */
    private @Nullable Handshake handshake;

    /** Chaves da sessão atual, ao fim da troca. */
    private @Nullable SessionKeys keys;

    /** A outra ponta confirmou, cifrada, que confia nesta. */
    private boolean peerFinished;

    private int forgeries;
    private int forgeryRestarts;

    private final ReliableStream main =
            new ReliableStream(Segment.DATA, Message.MAX_SIZE + 1 + ENVELOPE_OVERHEAD);
    private final ReliableStream bulk =
            new ReliableStream(Segment.BULK, Message.MAX_BULK_SIZE + 1 + ENVELOPE_OVERHEAD);
    private final ReliableStream file =
            new ReliableStream(Segment.FILE, Message.MAX_FILE_MESSAGE + 1 + ENVELOPE_OVERHEAD);

    {
        bulk.delayAcks(ReliableStream.ACK_DELAY_NANOS); // até o controle começar (control)
        file.delayAcks(ReliableStream.ACK_DELAY_NANOS);
    }

    /** Intervalo mínimo entre blocos da sequência de menor prioridade. */
    private long bulkInterval;

    private long lastBulkSent = Long.MIN_VALUE / 2;

    /** Posição mais recente ainda não enviada. */
    private Message.@Nullable Position position;

    /** Brilho mais recente ainda não enviado. */
    private Message.@Nullable GlowSpot glow;

    /**
     * O último bloco foi a confirmação de dados de menor prioridade ou de arquivo. Com dados
     * chegando sem parar, cada vaga teria uma confirmação a enviar, e as mensagens confiáveis desta
     * ponta, como a resposta a um arquivo, nunca sairiam (RF-162).
     */
    private boolean lowAckSent;

    public Endpoint(int role, int features, long absenceNanos, Pairing pairing, Listener listener) {
        this.role = role;
        this.features = features;
        this.absenceNanos = absenceNanos;
        this.pairing = pairing;
        this.listener = listener;
        session = newSession();
    }

    /** As chaves: existem do pareamento em diante, e quem as usa já conferiu o estado. */
    private SessionKeys keys() {
        return Objects.requireNonNull(keys, "sem chaves");
    }

    /** A troca de chaves: existe desde que as sessões se reconheceram ({@code linked}). */
    private Handshake handshake() {
        return Objects.requireNonNull(handshake, "sem troca de chaves");
    }

    private static int newSession() {
        int s;
        do {
            s = new SecureRandom().nextInt();
        } while (s == 0);
        return s;
    }

    public synchronized State state() {
        return state;
    }

    /** Recursos suportados pelas duas pontas; zero sem conexão. */
    public synchronized int features() {
        return state == State.CONNECTED ? features & peerFeatures : 0;
    }

    /** Blocos recebidos e descartados por não serem válidos. */
    public synchronized long invalid() {
        return invalid;
    }

    /** Blocos com marca de autenticidade inválida: alterados, forjados ou de outra conexão. */
    public synchronized long forged() {
        return forged;
    }

    // ---------------------------------------------------------------- pareamento

    /** Pareamento em andamento, ou nulo. */
    public synchronized @Nullable PairingRequest pairingRequest() {
        return state == State.PAIRING
                ? new PairingRequest(keys().code, handshake().replacing(), handshake().trusted())
                : null;
    }

    /**
     * Resposta do usuário ao código {@code code}. Ignorada se ele já não for o da conexão em
     * andamento. Ao aceitar, a identidade da outra ponta passa a ser a pareada (RF-142).
     */
    public void confirmPairing(String code, boolean accept) {
        List<Runnable> events = new ArrayList<>();
        byte[] identity;
        synchronized (this) {
            if (state != State.PAIRING || handshake().trusted() || !keys().code.equals(code)) {
                return;
            }
            if (!accept) {
                state = State.REJECTED;
                events.add(() -> listener.stateChanged(State.REJECTED, 0));
            }
            identity = handshake().peerIdentity();
        }
        if (accept) {
            try {
                pairing.trust(identity);
            } catch (IOException e) {
                events.add(() ->
                        listener.warning(Texts.get("endpoint.pairingNotSaved", e.getMessage())));
            }
            synchronized (this) {
                if (state == State.PAIRING
                        && !handshake().trusted()
                        && keys().code.equals(code)
                        && Arrays.equals(handshake().peerIdentity(), identity)) {
                    handshake().trust();
                    main.add(envelope(SessionKeys.MAIN, new byte[] {FINISH}));
                    connectIfReady(events);
                }
            }
        }
        events.forEach(Runnable::run);
    }

    // ---------------------------------------------------------------- envio

    /** Comprime a mensagem, se isso a reduzir (RF-144). Pode ser chamado de qualquer thread. */
    public static Packed pack(Message m) {
        byte[] encoded = Message.encode(m);
        if (encoded.length >= COMPRESS_FROM) {
            byte[] deflated = deflate(encoded);
            if (deflated.length < encoded.length) {
                return new Packed(prefix(DEFLATED, deflated), encoded.length);
            }
        }
        return new Packed(prefix(PLAIN, encoded), encoded.length);
    }

    private static byte[] prefix(int kind, byte[] body) {
        byte[] out = new byte[body.length + 1];
        out[0] = (byte) kind;
        System.arraycopy(body, 0, out, 1, body.length);
        return out;
    }

    /** Mensagem confiável; falso, e descartada, sem conexão. */
    public boolean send(Message m) {
        Packed p = pack(m);
        synchronized (this) {
            if (state != State.CONNECTED) {
                return false;
            }
            main.add(envelope(SessionKeys.MAIN, p.plain));
            return true;
        }
    }

    /**
     * Uma sequência confiável de menor prioridade, que só usa o canal quando as demais não têm nada
     * a enviar: a da área de transferência ({@link #bulk()}) ou a dos arquivos ({@link #files()}),
     * que ainda espera a primeira (RF-135 e RF-162).
     */
    public final class Lane {
        private final int sequence;
        private final ReliableStream stream;

        /** A sequência que passa à frente desta; nula na de maior prioridade. */
        private final @Nullable Lane before;

        private Lane(int sequence, ReliableStream stream, @Nullable Lane before) {
            this.sequence = sequence;
            this.stream = stream;
            this.before = before;
        }

        /** Mensagem confiável nesta sequência; falso, e descartada, sem conexão. */
        public boolean send(Message m) {
            return send(pack(m));
        }

        /** Como {@link #send(Message)}, com a mensagem já comprimida. */
        public boolean send(Packed p) {
            return sendLow(sequence, stream, p);
        }

        /**
         * Cancela as mensagens ainda não enviadas por inteiro. A outra ponta descarta a parte que
         * já recebeu.
         */
        public void cancel() {
            synchronized (Endpoint.this) {
                stream.cancel();
            }
        }

        /** Bytes ainda não confirmados; zero quando tudo chegou. */
        public long unconfirmed() {
            synchronized (Endpoint.this) {
                return stream.unconfirmed();
            }
        }

        /** Há o que enviar, mas a sequência de maior prioridade está em uso (RF-162). */
        public boolean paused() {
            synchronized (Endpoint.this) {
                return before != null && !before.stream.idle() && !stream.idle();
            }
        }
    }

    private final Lane bulkLane = new Lane(SessionKeys.BULK, bulk, null);
    private final Lane fileLane = new Lane(SessionKeys.FILE, file, bulkLane);

    /** A sequência da área de transferência e de outras mensagens grandes (RF-135). */
    public Lane bulk() {
        return bulkLane;
    }

    /** A sequência dos arquivos, que espera a da área de transferência (RF-162). */
    public Lane files() {
        return fileLane;
    }

    private boolean sendLow(int sequence, ReliableStream stream, Packed p) {
        // A cifra de um texto grande fica fora da trava da ponta, para não atrasar o mouse; a
        // trava própria mantém a ordem da numeração entre quem envia.
        synchronized (bulkLock) {
            SessionKeys k;
            long number;
            synchronized (this) {
                if (state != State.CONNECTED) {
                    return false;
                }
                k = keys();
                number = k.next(sequence);
            }
            byte[] sealed = envelope(k, sequence, number, p.plain);
            synchronized (this) {
                if (state != State.CONNECTED || keys != k) {
                    return false;
                }
                stream.add(sealed);
                return true;
            }
        }
    }

    private byte[] envelope(int sequence, byte[] plain) {
        SessionKeys k = keys();
        return envelope(k, sequence, k.next(sequence), plain);
    }

    private static byte[] envelope(SessionKeys k, int sequence, long number, byte[] plain) {
        byte[] sealed = k.seal(sequence, number, plain);
        byte[] out = new byte[sealed.length + 2];
        out[0] = (byte) (number >> 8);
        out[1] = (byte) number;
        System.arraycopy(sealed, 0, out, 2, sealed.length);
        return out;
    }

    /**
     * Há controle do computador remoto em uso. Os blocos de menor prioridade ganham um intervalo
     * mínimo, pois os dados também atrasam o mouse (RF-120), e o reenvio fica mais rápido, pois com
     * os dois sentidos em uso o adaptador perde blocos (RF-116 e Anexo A.9).
     */
    public synchronized void control(boolean active) {
        bulkInterval = active ? CONTROL_BULK_NANOS : 0;
        long retransmit =
                active ? ReliableStream.CONTROL_RETRANSMIT_NANOS : ReliableStream.RETRANSMIT_NANOS;
        main.retransmitAfter(retransmit);
        bulk.retransmitAfter(retransmit);
        file.retransmitAfter(retransmit);
        // Fora do controle, as confirmações dos dados de menor prioridade são acumuladas: cada uma
        // ocupa o outro sentido do adaptador. Durante ele, o reenvio é rápido demais para isso.
        long ackDelay = active ? 0 : ReliableStream.ACK_DELAY_NANOS;
        bulk.delayAcks(ackDelay);
        file.delayAcks(ackDelay);
    }

    /** Posição avulsa: substitui a anterior ainda não enviada. Falso sem conexão. */
    public synchronized boolean latest(Message.Position p) {
        if (state != State.CONNECTED) {
            return false;
        }
        position = p;
        return true;
    }

    /** Brilho avulso: substitui o anterior ainda não enviado. Falso sem conexão. */
    public synchronized boolean latest(Message.GlowSpot g) {
        if (state != State.CONNECTED) {
            return false;
        }
        glow = g;
        return true;
    }

    /** Há algo para enviar agora. */
    public synchronized boolean pending(long now) {
        return state != State.BLOCKED && now >= nextHello
                || linked
                        && (main.pending()
                                || bulk.ackDue(now)
                                || file.ackDue(now)
                                || state == State.CONNECTED
                                        && (position != null
                                                || glow != null
                                                || (bulk.pending(now)
                                                                || file.pending(now) && bulk.idle())
                                                        && now - lastBulkSent >= bulkInterval));
    }

    /**
     * Próximo bloco a enviar, com até {@code max} bytes, ou {@code null}. A ordem segue o RF-118:
     * confirmações, apresentação, posição, mensagens confiáveis, brilho, as de menor prioridade e,
     * por último, os arquivos, só com a área de transferência sem uso (RF-162). O brilho muda a
     * cada movimento do mouse: antes das confiáveis, não as deixaria passar, como a aparência dele
     * e o posicionamento do ponteiro.
     */
    public byte @Nullable [] next(long now, int max) {
        List<Runnable> events = new ArrayList<>();
        byte[] out;
        synchronized (this) {
            if (state == State.BLOCKED) {
                return null;
            }
            if ((linked || state != State.ABSENT) && now - lastHeard > absenceNanos) {
                peerSession = 0;
                unlink(events);
            }
            out = nextSegment(now, max);
        }
        events.forEach(Runnable::run);
        return out;
    }

    private byte @Nullable [] nextSegment(long now, int max) {
        if (linked) {
            int ack = main.ack();
            if (ack >= 0) {
                return ack(Segment.ACK, Segment.SEALED_ACK, ack);
            }
            boolean other =
                    now >= nextHello
                            || state == State.CONNECTED && position != null
                            || main.pending();
            if (!lowAckSent || !other) {
                ack = bulk.ack(now);
                if (ack >= 0) {
                    lowAckSent = true;
                    return ack(Segment.BULK_ACK, Segment.SEALED_BULK_ACK, ack);
                }
                ack = keys == null ? -1 : file.ack(now);
                if (ack >= 0) {
                    lowAckSent = true;
                    return sealedShort(Segment.SEALED_FILE_ACK, 0, new byte[] {(byte) ack});
                }
            }
        }
        lowAckSent = false;
        if (now >= nextHello) {
            nextHello = now + HELLO_NANOS;
            return hello();
        }
        if (!linked) {
            return null;
        }
        if (state == State.CONNECTED && position != null) {
            Message.Position p = position;
            byte[] segment =
                    sealedShort(
                            Segment.SEALED_DATAGRAM,
                            p.available() ? POSITION_AVAILABLE : 0,
                            encodePosition(p));
            if (segment.length <= max) {
                position = null;
                return segment;
            }
        }
        byte[] out = main.next(now, max);
        if (out == null && state == State.CONNECTED && glow != null) {
            byte[] segment = sealedShort(Segment.SEALED_DATAGRAM, GLOW_DATAGRAM, encodeGlow(glow));
            if (segment.length <= max) {
                glow = null;
                return segment;
            }
        }
        if (out == null && state == State.CONNECTED && now - lastBulkSent >= bulkInterval) {
            out = bulk.next(now, max);
            // Uma só transmissão de dados por vez: o arquivo espera a área de transferência
            // terminar, inclusive as confirmações dela (RF-162).
            if (out == null && bulk.idle()) {
                out = file.next(now, max);
            }
            if (out != null) {
                lastBulkSent = now;
            }
        }
        return out;
    }

    /** Aberta só durante a troca de chaves; depois, com marca (RF-145). */
    private byte[] ack(int open, int sealed, int next) {
        byte[] body = {(byte) next};
        return keys == null ? new Segment(open, 0, body).encode() : sealedShort(sealed, 0, body);
    }

    private byte[] sealedShort(int kind, int flags, byte[] plain) {
        SessionKeys k = keys();
        long number = k.next(SessionKeys.SHORT);
        byte[] sealed = k.sealShort(number, shortHeader(kind, flags, (byte) number), plain);
        byte[] body = new byte[sealed.length + 1];
        body[0] = (byte) number;
        System.arraycopy(sealed, 0, body, 1, sealed.length);
        return new Segment(kind, flags, body).encode();
    }

    private static byte[] shortHeader(int kind, int flags, byte number) {
        return new byte[] {Segment.MAGIC, (byte) (kind << 4 | flags & 0x0F), number};
    }

    private byte[] hello() {
        byte[] body = new byte[12];
        body[0] = VERSION;
        body[1] = (byte) role;
        putInt(body, 2, session);
        putInt(body, 6, peerSession);
        body[10] = (byte) features;
        body[11] = (byte) (features >> 8);
        return new Segment(Segment.HELLO, 0, body).encode();
    }

    // ---------------------------------------------------------------- recepção

    /** Bloco recebido da outra ponta. Dados corrompidos ou inesperados são descartados (RF-121). */
    public void receive(byte[] data, long now) {
        List<Runnable> events = new ArrayList<>();
        synchronized (this) {
            if (state == State.BLOCKED) {
                return;
            }
            Segment s = Segment.decode(data);
            if (s == null || !handle(s, now, events)) {
                invalid++;
            }
        }
        events.forEach(Runnable::run);
    }

    private boolean handle(Segment s, long now, List<Runnable> events) {
        byte[] body = s.body();
        if (s.kind() == Segment.HELLO) {
            return hello(body, now, events);
        }
        if (!linked || body.length == 0) {
            return !linked;
        }
        lastHeard = now;
        List<byte[]> completed = new ArrayList<>();
        return switch (s.kind()) {
            case Segment.DATA -> {
                boolean valid = main.receive(s, completed);
                for (byte[] m : completed) {
                    valid &=
                            keys == null
                                    ? keyExchange(m, events)
                                    : open(SessionKeys.MAIN, m, events);
                }
                yield valid;
            }
            case Segment.BULK -> {
                boolean valid = bulk.receive(s, completed, now);
                for (byte[] m : completed) {
                    valid &= open(SessionKeys.BULK, m, events);
                }
                yield valid;
            }
            case Segment.FILE -> {
                if (keys == null) {
                    yield true; // como os blocos com marca, antes das chaves
                }
                boolean valid = file.receive(s, completed, now);
                for (byte[] m : completed) {
                    valid &= open(SessionKeys.FILE, m, events);
                }
                yield valid;
            }
            case Segment.ACK, Segment.BULK_ACK -> {
                // Abertas só antes da conexão: depois, uma confirmação forjada faria uma
                // mensagem se perder.
                if (state == State.CONNECTED) {
                    yield false;
                }
                (s.kind() == Segment.ACK ? main : bulk).acknowledge(body[0] & 0xFF, now);
                yield true;
            }
            case Segment.SEALED_ACK,
                    Segment.SEALED_BULK_ACK,
                    Segment.SEALED_FILE_ACK,
                    Segment.SEALED_DATAGRAM ->
                    sealedShort(s, now, events);
            default -> false;
        };
    }

    private boolean sealedShort(Segment s, long now, List<Runnable> events) {
        byte[] body = s.body();
        if (keys == null) {
            // A outra ponta já tem as chaves, e esta ainda não: esperado durante a troca, e a
            // confirmação volta depois.
            return true;
        }
        if (body.length < 1 + SessionKeys.SHORT_TAG) {
            return false;
        }
        long number = keys.widen(SessionKeys.SHORT, body[0] & 0xFF, 8);
        byte[] plain =
                number < 0
                        ? null
                        : keys.openShort(
                                number,
                                shortHeader(s.kind(), s.flags(), body[0]),
                                Arrays.copyOfRange(body, 1, body.length));
        if (plain == null) {
            forgery(events);
            return false;
        }
        keys.accept(SessionKeys.SHORT, number);
        if (s.kind() == Segment.SEALED_DATAGRAM) {
            Message m =
                    (s.flags() & GLOW_DATAGRAM) != 0
                            ? decodeGlow(plain)
                            : decodePosition(plain, (s.flags() & POSITION_AVAILABLE) != 0);
            if (m != null && state == State.CONNECTED) {
                events.add(() -> listener.received(m));
            }
            return m != null;
        }
        if (plain.length != 1) {
            return false;
        }
        (switch (s.kind()) {
                    case Segment.SEALED_ACK -> main;
                    case Segment.SEALED_BULK_ACK -> bulk;
                    default -> file;
                })
                .acknowledge(plain[0] & 0xFF, now);
        return true;
    }

    /** Mensagem cifrada completa. */
    private boolean open(int sequence, byte[] m, List<Runnable> events) {
        if (keys == null || m.length < ENVELOPE_OVERHEAD + 1) {
            return false;
        }
        long number = keys.widen(sequence, (m[0] & 0xFF) << 8 | m[1] & 0xFF, 16);
        byte[] plain = number < 0 ? null : keys.open(sequence, number, m, 2, m.length - 2);
        if (plain == null) {
            forgery(events);
            return false;
        }
        keys.accept(sequence, number);
        if (plain.length == 1 && plain[0] == FINISH && sequence == SessionKeys.MAIN) {
            peerFinished = true;
            connectIfReady(events);
            return true;
        }
        Message message =
                unpack(
                        plain,
                        switch (sequence) {
                            case SessionKeys.MAIN -> Message.MAX_SIZE;
                            case SessionKeys.BULK -> Message.MAX_BULK_SIZE;
                            default -> Message.MAX_FILE_MESSAGE;
                        });
        if (message == null) {
            return false;
        }
        if (state == State.CONNECTED) {
            events.add(() -> listener.received(message));
        }
        return true;
    }

    /** Marca inválida: depois de muitas, recomeça com chaves novas (RF-145). */
    private void forgery(List<Runnable> events) {
        forged++;
        if (++forgeries < FORGERY_LIMIT) {
            return;
        }
        unlink(events);
        if (++forgeryRestarts >= FORGERY_RESTARTS) {
            // A outra ponta deixa de ouvir esta e passa a ausente.
            state = State.BLOCKED;
            events.add(() -> listener.stateChanged(State.BLOCKED, 0));
            events.add(() ->
                    listener.warning(
                            Texts.get("endpoint.forgeryBlocked", FORGERY_LIMIT, FORGERY_RESTARTS)));
            return;
        }
        session = newSession(); // a outra ponta percebe a sessão nova e também recomeça
        nextHello = Long.MIN_VALUE;
        events.add(() -> listener.warning(Texts.get("endpoint.forgeryRestart", FORGERY_LIMIT)));
    }

    private boolean hello(byte[] body, long now, List<Runnable> events) {
        if (body.length < 1) {
            return false;
        }
        if (body[0] != VERSION) {
            lastHeard = now;
            if (state != State.INCOMPATIBLE) {
                linked = false;
                reset();
                state = State.INCOMPATIBLE;
                peerSession = 0;
                events.add(() -> listener.stateChanged(State.INCOMPATIBLE, 0));
            }
            return true;
        }
        if (body.length < 11 || body[1] == role) {
            return false;
        }
        int peer = getInt(body, 2);
        int echoed = getInt(body, 6);
        lastHeard = now;
        if (peer != peerSession) {
            // Outra sessão da outra ponta: ela reiniciou. Começa de novo, e a apresentação vai já.
            peerSession = peer;
            nextHello = now;
            unlink(events);
        } else if (linked && echoed != session) {
            unlink(events); // a outra ponta recomeçou a apresentação
        }
        peerFeatures = body[10] & 0xFF | (body.length > 11 ? (body[11] & 0xFF) << 8 : 0);
        if (!linked && echoed == session) {
            link();
        }
        return true;
    }

    // ---------------------------------------------------------------- troca de chaves

    private void link() {
        linked = true;
        reset();
        handshake = new Handshake(role, pairing, session, peerSession);
        byte[] first = handshake.start();
        if (first != null) {
            main.add(first);
        }
    }

    /** Volta ao início da apresentação, avisando o ouvinte se havia algo em andamento. */
    private void unlink(List<Runnable> events) {
        linked = false;
        reset();
        if (state != State.ABSENT) {
            state = State.ABSENT;
            events.add(() -> listener.stateChanged(State.ABSENT, 0));
        }
    }

    private void reset() {
        main.reset();
        bulk.reset();
        file.reset();
        position = null;
        glow = null;
        handshake = null;
        keys = null;
        peerFinished = false;
        forgeries = 0;
    }

    /** Mensagem da troca de chaves (Anexo B.3). Ao fim, envia a confirmação ou pede o código. */
    private boolean keyExchange(byte[] m, List<Runnable> events) {
        List<byte[]> replies = new ArrayList<>();
        Handshake h = handshake();
        if (!h.receive(m, replies)) {
            return false;
        }
        replies.forEach(main::add);
        keys = h.keys();
        if (keys == null) {
            return true;
        }
        if (h.trusted()) {
            main.add(envelope(SessionKeys.MAIN, new byte[] {FINISH}));
        } else {
            state = State.PAIRING;
            events.add(() -> listener.stateChanged(State.PAIRING, 0));
        }
        return true;
    }

    private void connectIfReady(List<Runnable> events) {
        if (handshake().trusted() && peerFinished && state != State.CONNECTED) {
            state = State.CONNECTED;
            int both = features & peerFeatures;
            events.add(() -> listener.stateChanged(State.CONNECTED, both));
        }
    }

    // ---------------------------------------------------------------- conteúdo

    private static byte[] deflate(byte[] data) {
        Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
        try {
            d.setInput(data);
            d.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            while (!d.finished()) {
                out.write(buffer, 0, d.deflate(buffer));
            }
            return out.toByteArray();
        } finally {
            d.end();
        }
    }

    /**
     * {@code null} se o conteúdo não formar uma mensagem válida. A descompressão para no limite,
     * para que dados preparados não ocupem a memória.
     */
    static @Nullable Message unpack(byte[] plain, int max) {
        byte[] encoded;
        if (plain[0] == PLAIN) {
            encoded = Arrays.copyOfRange(plain, 1, plain.length);
        } else if (plain[0] == DEFLATED) {
            encoded = inflate(plain, max);
            if (encoded == null) {
                return null;
            }
        } else {
            return null;
        }
        try {
            return Message.decode(encoded, max);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static byte @Nullable [] inflate(byte[] plain, int max) {
        Inflater i = new Inflater();
        try {
            i.setInput(plain, 1, plain.length - 1);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            while (!i.finished()) {
                int n = i.inflate(buffer);
                if (n == 0 && (i.needsInput() || i.needsDictionary())) {
                    return null;
                }
                out.write(buffer, 0, n);
                if (out.size() > max) {
                    return null;
                }
            }
            return i.getRemaining() == 0 ? out.toByteArray() : null;
        } catch (DataFormatException e) {
            return null;
        } finally {
            i.end();
        }
    }

    /**
     * Posição em 7 bytes: x e y com 3 bytes cada e o número do pedido. A indicação de
     * disponibilidade vai no bloco, coberta pela marca (RF-145).
     */
    static byte[] encodePosition(Message.Position p) {
        return new byte[] {
            (byte) (p.x() >> 16),
            (byte) (p.x() >> 8),
            (byte) p.x(),
            (byte) (p.y() >> 16),
            (byte) (p.y() >> 8),
            (byte) p.y(),
            (byte) p.placeId()
        };
    }

    static Message.@Nullable Position decodePosition(byte[] b, boolean available) {
        if (b.length != 7) {
            return null;
        }
        int x = (b[0] << 16 | (b[1] & 0xFF) << 8 | b[2] & 0xFF) << 8 >> 8;
        int y = (b[3] << 16 | (b[4] & 0xFF) << 8 | b[5] & 0xFF) << 8 >> 8;
        if (Math.abs(x) > 1_000_000 || Math.abs(y) > 1_000_000) {
            return null;
        }
        return new Message.Position(x, y, b[6] & 0xFF, available);
    }

    /** Brilho em 7 bytes, como a posição: x e y com 3 bytes cada e a intensidade (RF-150). */
    static byte[] encodeGlow(Message.GlowSpot g) {
        return encodePosition(new Message.Position(g.x(), g.y(), g.level(), true));
    }

    static Message.@Nullable GlowSpot decodeGlow(byte[] b) {
        Message.Position p = decodePosition(b, true);
        return p == null ? null : new Message.GlowSpot(p.x(), p.y(), p.placeId());
    }

    private static void putInt(byte[] b, int at, int v) {
        for (int i = 0; i < 4; i++) {
            b[at + i] = (byte) (v >> 24 - 8 * i);
        }
    }

    private static int getInt(byte[] b, int at) {
        int v = 0;
        for (int i = 0; i < 4; i++) {
            v = v << 8 | b[at + i] & 0xFF;
        }
        return v;
    }

    @Override
    public String toString() {
        return "Endpoint[" + state + ", sessão " + Integer.toHexString(session) + "]";
    }
}
