package br.com.rafaelbiasi.kvm.remote;

import br.com.rafaelbiasi.kvm.channel.Probe;
import java.io.IOException;
import java.io.PrintStream;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Teste do canal no computador remoto (etapa 0 da evolução): devolve o que chega e envia mensagens
 * próprias.
 */
public final class RemoteProbe {
    private RemoteProbe() {}

    /** Verdadeiro se houve troca de dados nos dois sentidos. */
    public static boolean run(RemoteAgent.Port port, int seconds, PrintStream out) {
        out.println("Teste do canal no computador remoto, " + seconds + " s.");
        try {
            port.open();
        } catch (IOException e) {
            out.println(e.getMessage());
            return false;
        }
        out.println(
                "Canal encontrado: "
                        + port.description()
                        + ". No computador local, execute o teste também.");
        Probe.Tally fromLocal = new Probe.Tally();
        AtomicInteger invalid = new AtomicInteger();
        ConcurrentLinkedQueue<byte[]> echoes = new ConcurrentLinkedQueue<>();
        Thread reader =
                Thread.ofPlatform()
                        .daemon()
                        .name("teste-leitura")
                        .start(() -> {
                            while (!Thread.currentThread().isInterrupted()) {
                                try {
                                    byte[] data = port.read();
                                    int seq = data == null ? -1 : Probe.check(data, Probe.LOCAL);
                                    if (seq < 0) {
                                        invalid.incrementAndGet();
                                    } else {
                                        fromLocal.add(seq);
                                        echoes.add(Probe.echo(data));
                                    }
                                } catch (IOException e) {
                                    out.println("O canal deixou de responder: " + e.getMessage());
                                    return;
                                }
                            }
                        });
        int sent = 0;
        int echoed = 0;
        try {
            long start = System.nanoTime();
            long end = start + seconds * 1_000_000_000L;
            long next = start;
            long report = start + 1_000_000_000L;
            while (System.nanoTime() < end + 1_000_000_000L) {
                long now = System.nanoTime();
                for (byte[] e; (e = echoes.poll()) != null; echoed++) {
                    port.write(e);
                }
                if (now < end && now >= next) {
                    port.write(Probe.message(Probe.REMOTE, sent++));
                    next += 100_000_000L;
                }
                if (now >= report) {
                    report += 1_000_000_000L;
                    out.printf(
                            "  recebidas do computador local %d, devolvidas %d, enviadas %d%n",
                            fromLocal.received(), echoed, sent);
                }
                Thread.sleep(5);
            }
        } catch (IOException e) {
            out.println("Falha ao enviar: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            reader.interrupt();
            port.close();
        }
        out.println();
        out.printf(
                "Computador local → remoto: %d recebidas, %d faltando, %d repetidas, %d inválidas%n",
                fromLocal.received(), fromLocal.missing(), fromLocal.duplicates(), invalid.get());
        out.printf(
                "Computador remoto → local: %d enviadas (a contagem do que chegou aparece no computador local)%n",
                sent);
        boolean ok = fromLocal.received() > 0 && sent > 0;
        out.println(
                ok
                        ? "Resultado: dados recebidos do computador local; confira o resultado no computador local."
                        : "Resultado: nada chegou do computador local. Confira se o teste está em execução nele.");
        return ok;
    }
}
