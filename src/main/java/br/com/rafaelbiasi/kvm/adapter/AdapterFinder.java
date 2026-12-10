package br.com.rafaelbiasi.kvm.adapter;

import br.com.rafaelbiasi.kvm.config.Settings;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Procura o adaptador nas portas, enviando apenas consultas de situação (RF-09 a RF-12). */
final class AdapterFinder {
    record Found(String port, int baud) {
        @Override
        public String toString() {
            return port + ", velocidade " + baud;
        }
    }

    private AdapterFinder() {}

    static List<Found> search(
            ConnectionManager.Parameters wanted,
            Settings settings,
            BooleanSupplier cancelled,
            Consumer<String> progress) {
        Set<String> ports = new LinkedHashSet<>();
        List<String> available = SerialTransport.available();
        if (available.contains(wanted.port())) {
            ports.add(wanted.port());
        }
        ports.addAll(available);
        settings.get(Settings.EXCLUDED_PORTS).forEach(ports::remove);
        Set<Integer> bauds = new LinkedHashSet<>(List.of(wanted.baud()));
        bauds.addAll(Settings.BAUDS);

        List<Found> found = new ArrayList<>();
        int index = 0;
        for (String port : ports) {
            index++;
            SerialTransport transport = new SerialTransport(port, wanted.baud());
            if (cancelled.getAsBoolean() || !openWithin(transport, 3)) {
                continue;
            }
            try (transport) {
                for (int baud : bauds) {
                    if (cancelled.getAsBoolean()) {
                        break;
                    }
                    progress.accept(
                            "Procurando: "
                                    + port
                                    + " a "
                                    + baud
                                    + " (porta "
                                    + index
                                    + " de "
                                    + ports.size()
                                    + ")");
                    transport.setBaud(baud);
                    transport.discardInput();
                    if (answers(transport, wanted.address(), settings)) {
                        found.add(new Found(port, baud));
                        break;
                    }
                }
            }
        }
        return found;
    }

    private static boolean answers(Transport transport, int address, Settings settings) {
        try {
            new Exchange(transport, address, Math.min(500, settings.get(Settings.REPLY_TIMEOUT)))
                    .call(Ch9329.GET_INFO);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Portas Bluetooth podem levar muito tempo para abrir; nesse caso são deixadas de lado. */
    private static boolean openWithin(SerialTransport transport, int seconds) {
        CompletableFuture<Void> opening = new CompletableFuture<>();
        Thread.ofPlatform()
                .daemon()
                .name("abertura-porta")
                .start(() -> {
                    try {
                        transport.open();
                        if (!opening.complete(null)) {
                            transport.close();
                        }
                    } catch (IOException | RuntimeException e) {
                        opening.completeExceptionally(e);
                    }
                });
        try {
            opening.get(seconds, TimeUnit.SECONDS);
            return true;
        } catch (TimeoutException e) {
            if (opening.completeExceptionally(e)) {
                return false;
            }
            return !opening.isCompletedExceptionally();
        } catch (Exception e) {
            return false;
        }
    }
}
