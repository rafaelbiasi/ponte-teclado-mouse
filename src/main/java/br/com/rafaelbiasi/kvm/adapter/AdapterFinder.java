package br.com.rafaelbiasi.kvm.adapter;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Procura o adaptador nas portas, enviando apenas consultas de situação (RF-09 a RF-12). */
final class AdapterFinder {
    record Found(String port, int baud) {
        @Override
        public String toString() {
            return Texts.get("finder.found", port, baud);
        }
    }

    /**
     * Tempo máximo de cada etapa em uma porta: abrir ou consultar a uma velocidade. Portas
     * Bluetooth podem levar muito tempo para abrir, e as de entrada, sem aparelho ligado, nunca
     * terminam a escrita (RF-12).
     */
    static final long STEP_MILLIS = 3000;

    private AdapterFinder() {}

    static List<Found> search(
            ConnectionManager.Parameters wanted,
            Settings settings,
            List<String> available,
            BiFunction<String, Integer, Transport> transports,
            EventLog log,
            BooleanSupplier cancelled,
            Consumer<String> progress) {
        Set<String> ports = new LinkedHashSet<>();
        if (available.contains(wanted.port())) {
            ports.add(wanted.port());
        }
        ports.addAll(available);
        settings.get(SettingDefs.EXCLUDED_PORTS).forEach(ports::remove);
        Set<Integer> bauds = new LinkedHashSet<>(List.of(wanted.baud()));
        bauds.addAll(SettingDefs.BAUDS);

        List<Found> found = new ArrayList<>();
        int index = 0;
        for (String port : ports) {
            index++;
            if (cancelled.getAsBoolean()) {
                break;
            }
            int number = index;
            Integer baud =
                    probe(
                            port,
                            transports,
                            bauds,
                            wanted.address(),
                            settings,
                            log,
                            cancelled,
                            b ->
                                    progress.accept(
                                            Texts.get(
                                                    "finder.searching",
                                                    port,
                                                    b,
                                                    number,
                                                    ports.size())));
            if (baud != null) {
                found.add(new Found(port, baud));
            }
        }
        return found;
    }

    /**
     * Consulta a porta em uma thread própria, para que uma porta que não responde não prenda a
     * busca nem o cancelamento. Devolve a velocidade em que o adaptador respondeu, ou nulo.
     */
    private static Integer probe(
            String port,
            BiFunction<String, Integer, Transport> transports,
            Set<Integer> bauds,
            int address,
            Settings settings,
            EventLog log,
            BooleanSupplier cancelled,
            Consumer<Integer> progress) {
        // Completada com nulo por quem espera, a porta foi deixada de lado.
        CompletableFuture<Integer> answer = new CompletableFuture<>();
        AtomicLong step = new AtomicLong(System.nanoTime());
        Thread.ofPlatform()
                .daemon()
                .name("busca-porta")
                .start(() -> {
                    Transport transport;
                    try {
                        transport = transports.apply(port, bauds.iterator().next());
                        transport.open();
                    } catch (IOException | RuntimeException e) {
                        answer.complete(null); // em uso ou inexistente (RF-11)
                        return;
                    }
                    try {
                        Integer result = null;
                        for (int baud : bauds) {
                            if (answer.isDone() || cancelled.getAsBoolean()) {
                                break;
                            }
                            step.set(System.nanoTime());
                            progress.accept(baud);
                            transport.setBaud(baud);
                            transport.discardInput();
                            if (answers(transport, address, settings)) {
                                result = baud;
                                break;
                            }
                        }
                        answer.complete(result);
                    } catch (RuntimeException e) {
                        answer.complete(null);
                    } finally {
                        transport.close();
                    }
                });
        while (true) {
            try {
                return answer.get(50, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                boolean stalled =
                        System.nanoTime() - step.get() > TimeUnit.MILLISECONDS.toNanos(STEP_MILLIS);
                if ((cancelled.getAsBoolean() || stalled) && answer.complete(null)) {
                    if (stalled && !cancelled.getAsBoolean()) {
                        log.info(Texts.get("finder.stalled", port));
                    }
                    return null;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                answer.complete(null);
                return null;
            } catch (Exception e) {
                return null;
            }
        }
    }

    private static boolean answers(Transport transport, int address, Settings settings) {
        try {
            new Exchange(transport, address, Math.min(500, settings.get(SettingDefs.REPLY_TIMEOUT)))
                    .call(Ch9329.GET_INFO);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
