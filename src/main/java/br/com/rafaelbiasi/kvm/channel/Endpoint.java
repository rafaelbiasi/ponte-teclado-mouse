package br.com.rafaelbiasi.kvm.channel;

import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Uma das pontas do canal, igual nos dois computadores (EV-03 e EV-07 a EV-12). Não usa threads nem
 * relógio próprios: quem a usa entrega o que chega em {@link #receive} e pede o que enviar em
 * {@link #next}, que também percebe a ausência da outra ponta. Os métodos podem ser chamados de
 * qualquer thread e não esperam por nada; o ouvinte é chamado fora da trava interna.
 *
 * <ul>
 *   <li>Apresentação a cada meio segundo, que também serve de sinal de presença. Uma ponta só se
 *       considera conectada quando a outra devolve o número da sua sessão, o que funciona em
 *       qualquer ordem de início.
 *   <li>Mensagens confiáveis: divididas em fragmentos numerados, confirmados de forma acumulada e
 *       reenviados a partir do primeiro não confirmado. Repetidos são ignorados.
 *   <li>Mensagens de menor prioridade, como a área de transferência: confiáveis, em uma sequência
 *       própria, que só usa o canal quando a principal não tem nada a enviar. Assim, um texto
 *       grande não atrasa o posicionamento do ponteiro (RF-118).
 *   <li>Mensagens avulsas, como a posição: não são reenviadas, e vale só a mais recente de cada
 *       tipo (EV-08).
 * </ul>
 */
public final class Endpoint {
    public enum State {
        ABSENT,
        CONNECTED,
        INCOMPATIBLE
    }

    public interface Listener {
        /** {@code features}: recursos que as duas pontas suportam, se conectado. */
        void stateChanged(State state, int features);

        void received(Message message);
    }

    /** Muda quando o formato deixa de ser compatível com o anterior (EV-04). */
    public static final int VERSION = 1;

    public static final int ROLE_LOCAL = 1;
    public static final int ROLE_REMOTE = 2;
    public static final int FEATURE_SCREENS = 1;
    public static final int FEATURE_POSITION = 2;
    public static final int FEATURE_CLIPBOARD = 4;

    /**
     * Meio segundo: com a ausência de 3 s, tolera cerca de cinco apresentações perdidas seguidas
     * (EV-05).
     */
    static final long HELLO_NANOS = 500_000_000L;

    /**
     * Intervalo entre blocos de menor prioridade durante o controle do computador remoto, para não
     * atrasar o mouse (EV-11).
     */
    public static final long CONTROL_BULK_NANOS = 20_000_000L;

    static final long RETRANSMIT_NANOS = 200_000_000L;
    static final int WINDOW = 4;

    /** Marca, tipo, número e verificação. */
    private static final int DATA_OVERHEAD = Segment.OVERHEAD + 1;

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
        private final int ackKind;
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

        Stream(int dataKind, int ackKind, int maxMessage) {
            this.dataKind = dataKind;
            this.ackKind = ackKind;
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

        byte[] ack() {
            if (!ackDue) {
                return null;
            }
            ackDue = false;
            return new Segment(ackKind, 0, new byte[] {(byte) expected}).encode();
        }

        byte[] next(long now, int max) {
            if (!unacked.isEmpty() && resendIndex > 0 && now - baseSentAt > RETRANSMIT_NANOS) {
                resendIndex = 0; // volta ao primeiro não confirmado
            }
            if (resendIndex < unacked.size()) {
                Fragment f = unacked.get(resendIndex);
                if (f.segment().length > max) {
                    return null; // criado antes do limite atual; espera o fim do controle (EV-10)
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

        /** Falso se o fragmento formar uma mensagem inválida. */
        boolean receive(Segment s, List<Message> received) {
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
                Message m = assemblyBroken ? null : decode(assembly.toByteArray(), maxMessage);
                assembly.reset();
                assemblyBroken = false;
                if (m == null) {
                    return false;
                }
                received.add(m);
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
    private final int session;

    private State state = State.ABSENT;
    private int peerSession;
    private int peerFeatures;
    private long lastHeard;
    private long nextHello = Long.MIN_VALUE;
    private long invalid;

    private final Stream main = new Stream(Segment.DATA, Segment.ACK, Message.MAX_SIZE);
    private final Stream bulk = new Stream(Segment.BULK, Segment.BULK_ACK, Message.MAX_BULK_SIZE);

    /** Intervalo mínimo entre blocos da sequência de menor prioridade. */
    private long bulkInterval;

    private long lastBulkSent = Long.MIN_VALUE / 2;

    // Mensagens avulsas, a mais recente de cada tipo.
    private final Map<Integer, Message> latest = new LinkedHashMap<>();

    public Endpoint(int role, int features, long absenceNanos, Listener listener) {
        this.role = role;
        this.features = features;
        this.absenceNanos = absenceNanos;
        this.listener = listener;
        int s;
        do {
            s = new SecureRandom().nextInt();
        } while (s == 0);
        session = s;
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

    // ---------------------------------------------------------------- envio

    /** Mensagem confiável; falso, e descartada, sem conexão. */
    public boolean send(Message m) {
        return enqueue(main, Message.encode(m));
    }

    /**
     * Mensagem confiável de menor prioridade, enviada só quando as demais não têm nada a enviar.
     * Falso, e descartada, sem conexão.
     */
    public boolean sendBulk(Message m) {
        return enqueue(bulk, Message.encode(m));
    }

    private boolean enqueue(Stream stream, byte[] bytes) {
        synchronized (this) {
            if (state != State.CONNECTED) {
                return false;
            }
            stream.outgoing.add(bytes);
            return true;
        }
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
     * atrasam o mouse (EV-11).
     */
    public synchronized void bulkInterval(long nanos) {
        bulkInterval = nanos;
    }

    /** Mensagem avulsa: substitui a anterior do mesmo tipo ainda não enviada. Falso sem conexão. */
    public synchronized boolean latest(Message m) {
        if (state != State.CONNECTED) {
            return false;
        }
        latest.remove(m.type());
        latest.put(m.type(), m);
        return true;
    }

    /** Há algo para enviar agora. */
    public synchronized boolean pending(long now) {
        return now >= nextHello
                || state == State.CONNECTED
                        && (!latest.isEmpty()
                                || main.pending()
                                || bulk.pending() && now - lastBulkSent >= bulkInterval);
    }

    /**
     * Próximo bloco a enviar, com até {@code max} bytes, ou {@code null}. A ordem segue o EV-09:
     * confirmações, apresentação, mensagens avulsas, mensagens confiáveis e as de menor prioridade.
     */
    public byte[] next(long now, int max) {
        boolean lost;
        byte[] out;
        synchronized (this) {
            lost = state != State.ABSENT && now - lastHeard > absenceNanos;
            if (lost) {
                state = State.ABSENT;
                peerSession = 0;
                reset();
            }
            out = nextSegment(now, max);
        }
        if (lost) {
            listener.stateChanged(State.ABSENT, 0);
        }
        return out;
    }

    private byte[] nextSegment(long now, int max) {
        if (state == State.CONNECTED) {
            byte[] ack = main.ack();
            if (ack == null) {
                ack = bulk.ack();
            }
            if (ack != null) {
                return ack;
            }
        }
        if (now >= nextHello) {
            nextHello = now + HELLO_NANOS;
            return hello();
        }
        if (state != State.CONNECTED) {
            return null;
        }
        for (Iterator<Message> i = latest.values().iterator(); i.hasNext(); ) {
            byte[] segment = new Segment(Segment.DATAGRAM, 0, Message.encode(i.next())).encode();
            if (segment.length <= max) {
                i.remove();
                return segment;
            }
        }
        byte[] out = main.next(now, max);
        if (out == null && now - lastBulkSent >= bulkInterval) {
            out = bulk.next(now, max);
            if (out != null) {
                lastBulkSent = now;
            }
        }
        return out;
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

    /** Bloco recebido da outra ponta. Dados corrompidos ou inesperados são descartados (EV-12). */
    public void receive(byte[] data, long now) {
        List<Runnable> events = new ArrayList<>();
        synchronized (this) {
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
        if (state != State.CONNECTED || body.length == 0) {
            return state != State.CONNECTED;
        }
        lastHeard = now;
        List<Message> received = new ArrayList<>();
        boolean valid =
                switch (s.kind()) {
                    case Segment.DATAGRAM -> {
                        Message m = decode(body, Message.MAX_SIZE);
                        if (m != null) {
                            received.add(m);
                        }
                        yield m != null;
                    }
                    case Segment.DATA -> main.receive(s, received);
                    case Segment.BULK -> bulk.receive(s, received);
                    case Segment.ACK -> {
                        main.acknowledge(body[0] & 0xFF, now);
                        yield true;
                    }
                    case Segment.BULK_ACK -> {
                        bulk.acknowledge(body[0] & 0xFF, now);
                        yield true;
                    }
                    default -> false;
                };
        received.forEach(m -> events.add(() -> listener.received(m)));
        return valid;
    }

    private boolean hello(byte[] body, long now, List<Runnable> events) {
        if (body.length < 1) {
            return false;
        }
        if (body[0] != VERSION) {
            lastHeard = now;
            if (state != State.INCOMPATIBLE) {
                state = State.INCOMPATIBLE;
                peerSession = 0;
                reset();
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
            if (state != State.ABSENT) {
                state = State.ABSENT;
                reset();
                events.add(() -> listener.stateChanged(State.ABSENT, 0));
            }
        }
        peerFeatures = body[10] & 0xFF;
        if (state != State.CONNECTED && echoed == session) {
            state = State.CONNECTED;
            reset();
            int both = features & peerFeatures;
            events.add(() -> listener.stateChanged(State.CONNECTED, both));
        }
        return true;
    }

    private static Message decode(byte[] bytes, int maxSize) {
        try {
            return Message.decode(bytes, maxSize);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void reset() {
        main.reset();
        bulk.reset();
        latest.clear();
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
