package br.com.rafaelbiasi.kvm.channel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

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
 *   <li>Posições: não são reenviadas, e vale só a mais recente (RF-117). Elas e as confirmações
 *       levam marca de 4 bytes, para caber nos blocos de 16 bytes (RF-145).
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

    static final long RETRANSMIT_NANOS = 200_000_000L;
    static final int WINDOW = 4;

    /** Marcas inválidas aceitas por sessão antes de recomeçar com chaves novas (RF-145). */
    static final int FORGERY_LIMIT = 1000;

    /**
     * Reinícios por marcas inválidas que desativam o canal (RF-145): sem esse limite, cada reinício
     * daria mais {@link #FORGERY_LIMIT} tentativas de forjar uma marca curta.
     */
    static final int FORGERY_RESTARTS = 3;

    /** Marca, tipo, número e verificação. */
    private static final int DATA_OVERHEAD = Segment.OVERHEAD + 1;

    /** Número de envio e marca de cada mensagem cifrada. */
    private static final int ENVELOPE_OVERHEAD = 2 + SessionKeys.TAG;

    /** Mensagens menores não ganham com a compressão. */
    private static final int COMPRESS_FROM = 32;

    // Conteúdo das mensagens cifradas.
    private static final int FINISH = 0;
    private static final int PLAIN = 1;
    private static final int DEFLATED = 2;

    // Troca de chaves.
    private static final int COMMIT = 'C';
    private static final int KEYS = 'K';

    private record Fragment(int seq, byte[] segment) {
        int payload() {
            return segment.length - DATA_OVERHEAD;
        }
    }

    /**
     * Sequência confiável: mensagens divididas em fragmentos numerados, confirmados de forma
     * acumulada e reenviados a partir do primeiro não confirmado. Usada sob a trava da ponta.
     */
    private static final class Stream {
        private final int dataKind;
        private final int maxMessage;

        // Envio.
        private final ArrayDeque<byte[]> outgoing = new ArrayDeque<>();
        private int outgoingOffset;
        private final List<Fragment> unacked = new ArrayList<>();
        private int nextSeq;
        private int resendIndex;
        private long baseSentAt;

        /** A mensagem em andamento foi cancelada: falta avisar a outra ponta. */
        private boolean abortDue;

        // Recepção.
        private int expected;
        private final ByteArrayOutputStream assembly = new ByteArrayOutputStream();
        private boolean assemblyBroken;
        private boolean ackDue;

        Stream(int dataKind, int maxMessage) {
            this.dataKind = dataKind;
            this.maxMessage = maxMessage;
        }

        void reset() {
            outgoing.clear();
            outgoingOffset = 0;
            unacked.clear();
            nextSeq = 0;
            resendIndex = 0;
            abortDue = false;
            expected = 0;
            assembly.reset();
            assemblyBroken = false;
            ackDue = false;
        }

        boolean pending() {
            return ackDue
                    || resendIndex < unacked.size()
                    || unacked.size() < WINDOW && (!outgoing.isEmpty() || abortDue);
        }

        /** Bytes de mensagens ainda não confirmados pela outra ponta. */
        long unconfirmed() {
            long total = -outgoingOffset;
            for (byte[] m : outgoing) {
                total += m.length;
            }
            for (Fragment f : unacked) {
                total += f.payload();
            }
            return total;
        }

        /** Descarta as mensagens ainda não enviadas por inteiro. */
        void cancel() {
            abortDue |= outgoingOffset > 0;
            outgoing.clear();
            outgoingOffset = 0;
        }

        /** Número do próximo fragmento esperado, se houver confirmação a enviar; senão, -1. */
        int ack() {
            if (!ackDue) {
                return -1;
            }
            ackDue = false;
            return expected;
        }

        byte[] next(long now, int max) {
            if (!unacked.isEmpty() && resendIndex > 0 && now - baseSentAt > RETRANSMIT_NANOS) {
                resendIndex = 0; // volta ao primeiro não confirmado
            }
            if (resendIndex < unacked.size()) {
                Fragment f = unacked.get(resendIndex);
                if (f.segment().length > max) {
                    return null; // criado antes do limite atual; espera o fim do controle (RF-119)
                }
                if (resendIndex++ == 0) {
                    baseSentAt = now;
                }
                return f.segment().clone(); // o original é guardado para reenvio
            }
            if (unacked.size() >= WINDOW || max <= DATA_OVERHEAD) {
                return null;
            }
            int flags;
            byte[] body;
            if (abortDue) {
                abortDue = false;
                flags = Segment.ABORT;
                body = new byte[] {(byte) nextSeq};
            } else if (!outgoing.isEmpty()) {
                byte[] message = outgoing.peek();
                int size = Math.min(max - DATA_OVERHEAD, message.length - outgoingOffset);
                boolean last = outgoingOffset + size == message.length;
                body = new byte[size + 1];
                body[0] = (byte) nextSeq;
                System.arraycopy(message, outgoingOffset, body, 1, size);
                outgoingOffset += size;
                if (last) {
                    outgoing.remove();
                    outgoingOffset = 0;
                }
                flags = last ? Segment.LAST : 0;
            } else {
                return null;
            }
            Fragment f = new Fragment(nextSeq, new Segment(dataKind, flags, body).encode());
            nextSeq = nextSeq + 1 & 0xFF;
            unacked.add(f);
            if (resendIndex++ == 0) {
                baseSentAt = now;
            }
            return f.segment().clone();
        }

        /** Falso se o fragmento completar uma mensagem grande demais. */
        boolean receive(Segment s, List<byte[]> completed) {
            byte[] body = s.body();
            ackDue = true;
            if ((body[0] & 0xFF) != expected) {
                return true; // repetido ou fora de ordem: a confirmação informa o esperado
            }
            expected = expected + 1 & 0xFF;
            if ((s.flags() & Segment.ABORT) != 0) {
                assembly.reset();
                assemblyBroken = false;
                return true;
            }
            if (!assemblyBroken && assembly.size() + body.length - 1 <= maxMessage) {
                assembly.write(body, 1, body.length - 1);
            } else {
                assemblyBroken = true;
            }
            if ((s.flags() & Segment.LAST) != 0) {
                boolean broken = assemblyBroken;
                if (!broken) {
                    completed.add(assembly.toByteArray());
                }
                assembly.reset();
                assemblyBroken = false;
                return !broken;
            }
            return true;
        }

        void acknowledge(int next, long now) {
            if (unacked.isEmpty()) {
                return;
            }
            int count = next - unacked.getFirst().seq() & 0xFF;
            if (count == 0 || count > unacked.size()) {
                return; // confirmação antiga
            }
            unacked.subList(0, count).clear();
            resendIndex = Math.max(0, resendIndex - count);
            baseSentAt = now;
        }
    }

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

    // Troca de chaves da sessão atual.
    private KeyPair ephemeral;
    private byte[] ephemeralKey;
    private byte[] commitment;
    private byte[] peerIdentity;
    private SessionKeys keys;
    private boolean trustedHere;
    private boolean peerFinished;
    private boolean replacing;
    private int forgeries;
    private int forgeryRestarts;

    private final Stream main = new Stream(Segment.DATA, Message.MAX_SIZE + 1 + ENVELOPE_OVERHEAD);
    private final Stream bulk =
            new Stream(Segment.BULK, Message.MAX_BULK_SIZE + 1 + ENVELOPE_OVERHEAD);

    /** Intervalo mínimo entre blocos da sequência de menor prioridade. */
    private long bulkInterval;

    private long lastBulkSent = Long.MIN_VALUE / 2;

    /** Posição mais recente ainda não enviada. */
    private Message.Position position;

    public Endpoint(int role, int features, long absenceNanos, Pairing pairing, Listener listener) {
        this.role = role;
        this.features = features;
        this.absenceNanos = absenceNanos;
        this.pairing = pairing;
        this.listener = listener;
        session = newSession();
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
    public synchronized PairingRequest pairingRequest() {
        return state == State.PAIRING
                ? new PairingRequest(keys.code, replacing, trustedHere)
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
            if (state != State.PAIRING || trustedHere || !keys.code.equals(code)) {
                return;
            }
            if (!accept) {
                state = State.REJECTED;
                events.add(() -> listener.stateChanged(State.REJECTED, 0));
            }
            identity = peerIdentity.clone();
        }
        if (accept) {
            try {
                pairing.trust(identity);
            } catch (IOException e) {
                events.add(() ->
                        listener.warning(
                                "O pareamento não pôde ser gravado ("
                                        + e.getMessage()
                                        + "); ele será pedido de novo na próxima execução."));
            }
            synchronized (this) {
                if (state == State.PAIRING
                        && !trustedHere
                        && keys.code.equals(code)
                        && Arrays.equals(peerIdentity, identity)) {
                    trustedHere = true;
                    main.outgoing.add(envelope(SessionKeys.MAIN, new byte[] {FINISH}));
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
            main.outgoing.add(envelope(SessionKeys.MAIN, p.plain));
            return true;
        }
    }

    /**
     * Mensagem confiável de menor prioridade, enviada só quando as demais não têm nada a enviar.
     * Falso, e descartada, sem conexão.
     */
    public boolean sendBulk(Message m) {
        return sendBulk(pack(m));
    }

    /** Como {@link #sendBulk(Message)}, com a mensagem já comprimida. */
    public boolean sendBulk(Packed p) {
        // A cifra de um texto grande fica fora da trava da ponta, para não atrasar o mouse; a
        // trava própria mantém a ordem da numeração entre quem envia.
        synchronized (bulkLock) {
            SessionKeys k;
            long number;
            synchronized (this) {
                if (state != State.CONNECTED) {
                    return false;
                }
                k = keys;
                number = k.next(SessionKeys.BULK);
            }
            byte[] sealed = envelope(k, SessionKeys.BULK, number, p.plain);
            synchronized (this) {
                if (state != State.CONNECTED || keys != k) {
                    return false;
                }
                bulk.outgoing.add(sealed);
                return true;
            }
        }
    }

    private byte[] envelope(int sequence, byte[] plain) {
        return envelope(keys, sequence, keys.next(sequence), plain);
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
     * Cancela as mensagens de menor prioridade ainda não enviadas por inteiro. A outra ponta
     * descarta a parte que já recebeu.
     */
    public synchronized void cancelBulk() {
        bulk.cancel();
    }

    /** Bytes de mensagens de menor prioridade ainda não confirmados; zero quando tudo chegou. */
    public synchronized long bulkUnconfirmed() {
        return bulk.unconfirmed();
    }

    /**
     * Intervalo mínimo entre blocos de menor prioridade. Durante o controle, os dados também
     * atrasam o mouse (RF-120).
     */
    public synchronized void bulkInterval(long nanos) {
        bulkInterval = nanos;
    }

    /** Posição avulsa: substitui a anterior ainda não enviada. Falso sem conexão. */
    public synchronized boolean latest(Message.Position p) {
        if (state != State.CONNECTED) {
            return false;
        }
        position = p;
        return true;
    }

    /** Há algo para enviar agora. */
    public synchronized boolean pending(long now) {
        return state != State.BLOCKED && now >= nextHello
                || linked
                        && (main.pending()
                                || state == State.CONNECTED
                                        && (position != null
                                                || bulk.pending()
                                                        && now - lastBulkSent >= bulkInterval));
    }

    /**
     * Próximo bloco a enviar, com até {@code max} bytes, ou {@code null}. A ordem segue o RF-118:
     * confirmações, apresentação, posição, mensagens confiáveis e as de menor prioridade.
     */
    public byte[] next(long now, int max) {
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

    private byte[] nextSegment(long now, int max) {
        if (linked) {
            int ack = main.ack();
            if (ack >= 0) {
                return ack(Segment.ACK, Segment.SEALED_ACK, ack);
            }
            ack = bulk.ack();
            if (ack >= 0) {
                return ack(Segment.BULK_ACK, Segment.SEALED_BULK_ACK, ack);
            }
        }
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
                    sealedShort(Segment.SEALED_DATAGRAM, p.available() ? 1 : 0, encodePosition(p));
            if (segment.length <= max) {
                position = null;
                return segment;
            }
        }
        byte[] out = main.next(now, max);
        if (out == null && state == State.CONNECTED && now - lastBulkSent >= bulkInterval) {
            out = bulk.next(now, max);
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
        long number = keys.next(SessionKeys.SHORT);
        byte[] sealed = keys.sealShort(number, shortHeader(kind, flags, (byte) number), plain);
        byte[] body = new byte[sealed.length + 1];
        body[0] = (byte) number;
        System.arraycopy(sealed, 0, body, 1, sealed.length);
        return new Segment(kind, flags, body).encode();
    }

    private static byte[] shortHeader(int kind, int flags, byte number) {
        return new byte[] {Segment.MAGIC, (byte) (kind << 4 | flags & 0x0F), number};
    }

    private byte[] hello() {
        byte[] body = new byte[11];
        body[0] = VERSION;
        body[1] = (byte) role;
        putInt(body, 2, session);
        putInt(body, 6, peerSession);
        body[10] = (byte) features;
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
                boolean valid = bulk.receive(s, completed);
                for (byte[] m : completed) {
                    valid &= open(SessionKeys.BULK, m, events);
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
            case Segment.SEALED_ACK, Segment.SEALED_BULK_ACK, Segment.SEALED_DATAGRAM ->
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
            Message.Position p = decodePosition(plain, (s.flags() & 1) != 0);
            if (p != null && state == State.CONNECTED) {
                events.add(() -> listener.received(p));
            }
            return p != null;
        }
        if (plain.length != 1) {
            return false;
        }
        (s.kind() == Segment.SEALED_ACK ? main : bulk).acknowledge(plain[0] & 0xFF, now);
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
                        sequence == SessionKeys.MAIN ? Message.MAX_SIZE : Message.MAX_BULK_SIZE);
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
                            "O canal recebeu "
                                    + FORGERY_LIMIT
                                    + " blocos com marca de autenticidade inválida pela "
                                    + FORGERY_RESTARTS
                                    + "ª vez e foi desativado. Teclado e mouse continuam "
                                    + "funcionando."));
            return;
        }
        session = newSession(); // a outra ponta percebe a sessão nova e também recomeça
        nextHello = Long.MIN_VALUE;
        events.add(() ->
                listener.warning(
                        "O canal recebeu "
                                + FORGERY_LIMIT
                                + " blocos com marca de autenticidade inválida e recomeçou "
                                + "com chaves novas."));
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
        peerFeatures = body[10] & 0xFF;
        if (!linked && echoed == session) {
            link();
        }
        return true;
    }

    // ---------------------------------------------------------------- troca de chaves

    private void link() {
        linked = true;
        reset();
        ephemeral = Pairing.generate();
        ephemeralKey = Pairing.raw(ephemeral.getPublic());
        if (role == ROLE_REMOTE) {
            main.outgoing.add(prefix(COMMIT, sha256(pairing.publicKey(), ephemeralKey)));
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
        position = null;
        ephemeral = null;
        ephemeralKey = null;
        commitment = null;
        peerIdentity = null;
        keys = null;
        trustedHere = false;
        peerFinished = false;
        replacing = false;
        forgeries = 0;
    }

    /**
     * O computador local recebe o compromisso e mostra suas chaves; o remoto as recebe e mostra as
     * suas; o local confere o compromisso. Fora dessa ordem, nada é aceito.
     */
    private boolean keyExchange(byte[] m, List<Runnable> events) {
        boolean keysMessage = m.length == 1 + 2 * Pairing.KEY && m[0] == KEYS;
        if (role == ROLE_LOCAL) {
            if (m.length == 1 + 32 && m[0] == COMMIT && commitment == null) {
                commitment = Arrays.copyOfRange(m, 1, m.length);
                main.outgoing.add(keysMessage());
                return true;
            }
            if (!keysMessage || commitment == null) {
                return false;
            }
            byte[] identity = Arrays.copyOfRange(m, 1, 1 + Pairing.KEY);
            byte[] temporary = Arrays.copyOfRange(m, 1 + Pairing.KEY, m.length);
            if (!MessageDigest.isEqual(commitment, sha256(identity, temporary))) {
                return false;
            }
            return derive(identity, temporary, events);
        }
        if (!keysMessage || peerIdentity != null) {
            return false;
        }
        main.outgoing.add(keysMessage());
        return derive(
                Arrays.copyOfRange(m, 1, 1 + Pairing.KEY),
                Arrays.copyOfRange(m, 1 + Pairing.KEY, m.length),
                events);
    }

    private byte[] keysMessage() {
        byte[] out = new byte[1 + 2 * Pairing.KEY];
        out[0] = KEYS;
        System.arraycopy(pairing.publicKey(), 0, out, 1, Pairing.KEY);
        System.arraycopy(ephemeralKey, 0, out, 1 + Pairing.KEY, Pairing.KEY);
        return out;
    }

    /**
     * Chaves da sessão a partir dos acordos entre as temporárias e entre cada temporária e a
     * identidade do outro lado: só quem tem a identidade apresentada chega às mesmas chaves.
     */
    private boolean derive(byte[] identity, byte[] temporary, List<Runnable> events) {
        boolean local = role == ROLE_LOCAL;
        byte[] own = pairing.publicKey();
        byte[][] dh;
        try {
            byte[] shared = Pairing.agree(ephemeral.getPrivate(), temporary);
            byte[] withPeerIdentity = Pairing.agree(ephemeral.getPrivate(), identity);
            byte[] withOwnIdentity = pairing.agree(temporary);
            dh =
                    local
                            ? new byte[][] {shared, withOwnIdentity, withPeerIdentity}
                            : new byte[][] {shared, withPeerIdentity, withOwnIdentity};
        } catch (GeneralSecurityException e) {
            return false;
        }
        ByteBuffer transcript = ByteBuffer.allocate(8 + 4 * Pairing.KEY);
        transcript.putInt(local ? session : peerSession).putInt(local ? peerSession : session);
        transcript.put(local ? own : identity).put(local ? ephemeralKey : temporary);
        transcript.put(local ? identity : own).put(local ? temporary : ephemeralKey);
        keys = SessionKeys.derive(role, transcript.array(), dh);
        ephemeral = null;
        peerIdentity = identity;
        trustedHere = pairing.trusts(identity);
        if (trustedHere) {
            main.outgoing.add(envelope(SessionKeys.MAIN, new byte[] {FINISH}));
        } else {
            replacing = pairing.paired();
            state = State.PAIRING;
            events.add(() -> listener.stateChanged(State.PAIRING, 0));
        }
        return true;
    }

    private void connectIfReady(List<Runnable> events) {
        if (trustedHere && peerFinished && state != State.CONNECTED) {
            state = State.CONNECTED;
            int both = features & peerFeatures;
            events.add(() -> listener.stateChanged(State.CONNECTED, both));
        }
    }

    private static byte[] sha256(byte[]... parts) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            for (byte[] p : parts) {
                d.update(p);
            }
            return d.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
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
    static Message unpack(byte[] plain, int max) {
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

    private static byte[] inflate(byte[] plain, int max) {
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

    static Message.Position decodePosition(byte[] b, boolean available) {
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
