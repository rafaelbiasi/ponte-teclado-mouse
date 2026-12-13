package br.com.rafaelbiasi.kvm.channel;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Sequência confiável do canal (RF-116): mensagens divididas em fragmentos numerados, confirmados
 * de forma acumulada e reenviados a partir do primeiro não confirmado. Repetidos são ignorados, e
 * cada mensagem chega inteira e em ordem. Não usa threads nem travas; o {@link Endpoint} a usa sob
 * a trava dele, uma para os dados e outra para os de menor prioridade (RF-118).
 */
final class ReliableStream {
    static final long RETRANSMIT_NANOS = 200_000_000L;

    /**
     * Prazo de reenvio durante o controle do computador remoto: com os dois sentidos em uso, o
     * adaptador perde blocos (Anexo A.9), e o posicionamento na chegada tem 300 ms (RF-130).
     */
    static final long CONTROL_RETRANSMIT_NANOS = 40_000_000L;

    /**
     * Fragmentos enviados e ainda não confirmados, no máximo. A 115200, oito blocos de 63 bytes
     * levam cerca de 50 ms no fio, mais que a ida e volta de uma confirmação: a janela não para o
     * envio enquanto as confirmações chegam. A numeração tem 8 bits, e a confirmação é acumulada.
     */
    static final int WINDOW = 8;

    /**
     * Com as confirmações acumuladas, uma a cada tantos fragmentos recebidos em ordem, ou no fim da
     * mensagem, ou no prazo. Cada confirmação ocupa o outro sentido do adaptador, que perde blocos
     * com os dois sentidos em uso (Anexo A.9).
     */
    static final int ACK_EVERY = 4;

    /** Prazo das confirmações acumuladas, bem abaixo do reenvio fora do controle. */
    static final long ACK_DELAY_NANOS = 30_000_000L;

    /** Marca, tipo, número e verificação. */
    static final int OVERHEAD = Segment.OVERHEAD + 1;

    private record Fragment(int seq, byte[] segment) {
        int payload() {
            return segment.length - OVERHEAD;
        }
    }

    private final int dataKind;
    private final int maxMessage;

    // Envio.
    private final ArrayDeque<byte[]> outgoing = new ArrayDeque<>();
    private int outgoingOffset;
    private final List<Fragment> unacked = new ArrayList<>();
    private int nextSeq;
    private int resendIndex;
    private long baseSentAt;
    private long retransmitNanos = RETRANSMIT_NANOS;

    /** A mensagem em andamento foi cancelada: falta avisar a outra ponta. */
    private boolean abortDue;

    // Recepção.
    private int expected;
    private final ByteArrayOutputStream assembly = new ByteArrayOutputStream();
    private boolean assemblyBroken;
    private boolean ackDue;

    // Confirmações acumuladas: prazo (0, imediatas), recebidos desde a última e desde quando.
    private long ackDelay;
    private int sinceAck;
    private boolean ackNow;
    private long ackFrom;

    ReliableStream(int dataKind, int maxMessage) {
        this.dataKind = dataKind;
        this.maxMessage = maxMessage;
    }

    /** Mensagem a enviar, já cifrada ou da troca de chaves. */
    void add(byte[] message) {
        outgoing.add(message);
    }

    /** Prazo sem confirmação para recomeçar do primeiro fragmento não confirmado. */
    void retransmitAfter(long nanos) {
        retransmitNanos = nanos;
    }

    /** Confirmações acumuladas, com o prazo; 0 as faz imediatas. */
    void delayAcks(long nanos) {
        ackDelay = nanos;
    }

    /** Volta ao início, numa sessão nova. */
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
        sinceAck = 0;
        ackNow = false;
    }

    boolean pending() {
        return pending(ackFrom + ackDelay);
    }

    boolean pending(long now) {
        return ackDue(now)
                || resendIndex < unacked.size()
                || unacked.size() < WINDOW && (!outgoing.isEmpty() || abortDue);
    }

    /** Nada a enviar nem a confirmar pela outra ponta: a sequência não está em uso. */
    boolean idle() {
        return outgoing.isEmpty() && unacked.isEmpty() && !abortDue;
    }

    /** Há confirmação a enviar, já ou no prazo das acumuladas. */
    boolean ackDue() {
        return ackDue;
    }

    /** Há confirmação a enviar agora. */
    boolean ackDue(long now) {
        return ackDue && (ackDelay == 0 || ackNow || now - ackFrom >= ackDelay);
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
        return ack(ackFrom + ackDelay);
    }

    /** Como {@link #ack()}, respeitando as confirmações acumuladas. */
    int ack(long now) {
        if (!ackDue(now)) {
            return -1;
        }
        ackDue = false;
        sinceAck = 0;
        ackNow = false;
        return expected;
    }

    byte @Nullable [] next(long now, int max) {
        if (!unacked.isEmpty() && resendIndex > 0 && now - baseSentAt > retransmitNanos) {
            resendIndex = 0; // volta ao primeiro não confirmado
        }
        if (resendIndex < unacked.size()) {
            // Um fragmento criado antes do limite atual volta como está: esperar o fim do controle
            // pararia tudo o que vem depois dele, como o posicionamento na chegada (RF-119).
            Fragment f = unacked.get(resendIndex);
            if (resendIndex++ == 0) {
                baseSentAt = now;
            }
            return f.segment().clone(); // o original é guardado para reenvio
        }
        if (unacked.size() >= WINDOW || max <= OVERHEAD) {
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
            int size = Math.min(max - OVERHEAD, message.length - outgoingOffset);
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
        return receive(s, completed, ackFrom);
    }

    boolean receive(Segment s, List<byte[]> completed, long now) {
        byte[] body = s.body();
        if (!ackDue) {
            ackFrom = now;
        }
        ackDue = true;
        if ((body[0] & 0xFF) != expected) {
            return true; // repetido ou fora de ordem: a confirmação informa o esperado
        }
        expected = expected + 1 & 0xFF;
        ackNow |= ++sinceAck >= ACK_EVERY || (s.flags() & (Segment.LAST | Segment.ABORT)) != 0;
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
