package br.com.rafaelbiasi.kvm.adapter;

import br.com.rafaelbiasi.kvm.channel.Probe;
import java.io.IOException;
import java.io.PrintStream;

/**
 * Teste do canal no computador local (etapa 0 da evolução). Usa só a consulta de situação e o envio
 * de dados: nenhuma tecla, nenhum movimento e nenhuma gravação no adaptador.
 */
public final class LocalProbe {
    private static final long MILLI = 1_000_000L;

    private LocalProbe() {}

    /** Verdadeiro se houve troca de dados nos dois sentidos. */
    public static boolean run(
            String portName, int baud, int address, int seconds, PrintStream out) {
        out.println(
                "Teste do canal no computador local: porta "
                        + portName
                        + ", velocidade "
                        + baud
                        + ", "
                        + seconds
                        + " s.");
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
            out.println(e.getMessage() + " Feche a Ponte de Teclado e Mouse antes do teste.");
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
                out.println(
                        "O adaptador respondeu, mas o computador remoto não o reconheceu pelo USB.");
                return false;
            }
            out.println(
                    "Adaptador encontrado e reconhecido pelo computador remoto. Enviando 10 mensagens por "
                            + "segundo; no computador remoto, execute o teste também.");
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
                            out.println(
                                    "O adaptador recusou o envio de dados: "
                                            + e.getMessage()
                                            + " Ele pode estar em um modo sem o canal.");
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
                    out.printf(
                            "  enviadas %d, devolvidas %d, recebidas do computador remoto %d%n",
                            sent, echoes.received(), fromRemote.received());
                }
                Thread.sleep(5);
            }
            out.println();
            out.printf(
                    "Computador local → remoto: %d enviadas e confirmadas pelo adaptador, %d devolvidas, "
                            + "%d sem devolução%n",
                    sent, echoes.received(), sent - echoes.received());
            out.printf(
                    "Computador remoto → local: %d recebidas, %d faltando, %d repetidas%n",
                    fromRemote.received(), fromRemote.missing(), fromRemote.duplicates());
            out.printf(
                    "Mensagens inválidas: %d; bytes descartados pelo leitor: %d%n",
                    invalid[0], x.discarded());
            boolean ok = echoes.received() > 0 && fromRemote.received() > 0;
            out.println(
                    ok
                            ? "Resultado: o canal funciona nos dois sentidos."
                            : "Resultado: não houve troca nos dois sentidos. Confira se o teste está em execução no "
                                    + "computador remoto.");
            return ok;
        } catch (IOException e) {
            out.println("Falha na comunicação com o adaptador: " + e.getMessage());
            return false;
        } catch (InterruptedException e) {
            return false;
        }
    }
}
