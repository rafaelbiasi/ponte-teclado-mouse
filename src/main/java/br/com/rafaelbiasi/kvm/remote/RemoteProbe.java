package br.com.rafaelbiasi.kvm.remote;

import br.com.rafaelbiasi.kvm.channel.Probe;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.io.PrintStream;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/** Teste do canal no computador remoto (RF-132): devolve o que chega e envia mensagens próprias. */
public final class RemoteProbe {
    private RemoteProbe() {}

    /** Verdadeiro se houve troca de dados nos dois sentidos. */
    public static boolean run(RemoteAgent.Port port, int seconds, PrintStream out) {
        out.println(Texts.get("probe.remote.start", seconds));
        try {
            port.open();
        } catch (IOException e) {
            out.println(e.getMessage());
            return false;
        }
        out.println(Texts.get("probe.remote.found", port.description()));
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
                                    out.println(Texts.get("probe.remote.lost", e.getMessage()));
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
                    out.println(
                            "  "
                                    + Texts.get(
                                            "probe.remote.progress",
                                            fromLocal.received(),
                                            echoed,
                                            sent));
                }
                Thread.sleep(5);
            }
        } catch (IOException e) {
            out.println(Texts.get("probe.remote.sendFailed", e.getMessage()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            reader.interrupt();
            port.close();
        }
        out.println();
        out.println(
                Texts.get(
                        "probe.remote.received",
                        fromLocal.received(),
                        fromLocal.missing(),
                        fromLocal.duplicates(),
                        invalid.get()));
        out.println(Texts.get("probe.remote.sent", sent));
        boolean ok = fromLocal.received() > 0 && sent > 0;
        out.println(ok ? Texts.get("probe.remote.ok") : Texts.get("probe.remote.failed"));
        return ok;
    }
}
