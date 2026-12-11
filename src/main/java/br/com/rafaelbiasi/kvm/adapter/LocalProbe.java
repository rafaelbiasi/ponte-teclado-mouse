package br.com.rafaelbiasi.kvm.adapter;

import br.com.rafaelbiasi.kvm.channel.Probe;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.io.PrintStream;

/**
 * Teste do canal no computador local (RF-132). Usa só a consulta de situação e o envio de dados:
 * nenhuma tecla, nenhum movimento e nenhuma gravação no adaptador.
 */
public final class LocalProbe {
    private static final long MILLI = 1_000_000L;

    private LocalProbe() {}

    /** Verdadeiro se houve troca de dados nos dois sentidos. */
    public static boolean run(
            String portName, int baud, int address, int seconds, PrintStream out) {
        out.println(Texts.get("probe.local.start", portName, baud, seconds));
        return run(new SerialTransport(portName, baud), address, seconds, out);
    }

    /** O mesmo teste, por um transporte qualquer. */
    static boolean run(Transport transport, int address, int seconds, PrintStream out) {
        Probe.Tally fromRemote = new Probe.Tally();
        Probe.Tally echoes = new Probe.Tally();
        int[] invalid = {0};
        try {
            transport.open();
        } catch (IOException e) {
            out.println(Texts.get("probe.local.closeFirst", e.getMessage()));
            return false;
        }
        try (transport) {
            transport.discardInput();
            Exchange x =
                    new Exchange(
                            transport,
                            address,
                            500,
                            info -> {},
                            data -> {
                                int origin = Probe.origin(data);
                                int seq =
                                        origin == Probe.REMOTE || origin == Probe.ECHO
                                                ? Probe.check(data, origin)
                                                : -1;
                                if (seq < 0) {
                                    invalid[0]++;
                                } else {
                                    (origin == Probe.REMOTE ? fromRemote : echoes).add(seq);
                                }
                            });
            byte[] info = x.call(Ch9329.GET_INFO);
            if (info[1] != 1) {
                out.println(Texts.get("probe.local.noUsb"));
                return false;
            }
            out.println(Texts.get("probe.local.found"));
            int sent = 0;
            long start = System.nanoTime();
            long end = start + seconds * 1_000 * MILLI;
            long next = start;
            long report = start + 1_000 * MILLI;
            while (System.nanoTime() < end + 1_000 * MILLI) {
                long now = System.nanoTime();
                if (now < end && now >= next) {
                    try {
                        x.call(Ch9329.CHANNEL_SEND, Probe.message(Probe.LOCAL, sent));
                    } catch (AdapterException e) {
                        if (e.cause == AdapterException.Cause.REFUSED) {
                            out.println(Texts.get("probe.local.refused", e.getMessage()));
                            return false;
                        }
                        throw e;
                    }
                    sent++;
                    next += 100 * MILLI;
                }
                x.pump();
                if (now >= report) {
                    report += 1_000 * MILLI;
                    out.println(
                            "  "
                                    + Texts.get(
                                            "probe.local.progress",
                                            sent,
                                            echoes.received(),
                                            fromRemote.received()));
                }
                Thread.sleep(5);
            }
            out.println();
            out.println(
                    Texts.get(
                            "probe.local.sent", sent, echoes.received(), sent - echoes.received()));
            out.println(
                    Texts.get(
                            "probe.local.received",
                            fromRemote.received(),
                            fromRemote.missing(),
                            fromRemote.duplicates()));
            out.println(Texts.get("probe.local.invalid", invalid[0], x.discarded()));
            boolean ok = echoes.received() > 0 && fromRemote.received() > 0;
            out.println(ok ? Texts.get("probe.ok") : Texts.get("probe.local.failed"));
            return ok;
        } catch (IOException e) {
            out.println(Texts.get("probe.local.error", e.getMessage()));
            return false;
        } catch (InterruptedException e) {
            return false;
        }
    }
}
