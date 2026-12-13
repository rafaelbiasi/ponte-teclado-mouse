package br.com.rafaelbiasi.kvm.adapter;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.core.Controller;
import br.com.rafaelbiasi.kvm.core.Report;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * A porta serial real dos testes em laço, com o {@link FrameGuard} antes de cada envio e a
 * simulação da remoção do cabo serial (CA-12 e CA-13). Cada conexão abre uma porta nova, como na
 * aplicação, e todas obedecem ao mesmo estado.
 */
public final class LoopbackConnection {
    private final String port;
    private final int baud;
    private final Consumer<String> violation;
    private final List<String> violations = new CopyOnWriteArrayList<>();
    private volatile boolean unplugged;
    private volatile boolean cancelled;
    private volatile Port current;

    /** {@code violation} recebe o motivo de cada quadro recusado pelo filtro. */
    public LoopbackConnection(String port, int baud, Consumer<String> violation) {
        this.port = port;
        this.baud = baud;
        this.violation = violation;
    }

    /** O mesmo gerenciador da aplicação, só com esta porta e sem busca em outras. */
    public ConnectionManager manager(
            Settings settings,
            EventLog log,
            Controller controller,
            ConnectionManager.Capture capture,
            ActiveLinkFile marker) {
        return new ConnectionManager(
                settings,
                log,
                controller,
                capture,
                marker,
                options -> null,
                () -> List.of(port),
                (name, speed) -> new Port(new SerialTransport(name, speed)));
    }

    /** Como tirar o cabo serial: a conexão em uso cai, e as novas não abrem. */
    public void unplug() {
        unplugged = true;
        Port p = current;
        if (p != null) {
            p.inner.close();
        }
    }

    public void replug() {
        unplugged = false;
    }

    /** Depois do cancelamento, só consultas, o canal e o estado neutro chegam ao adaptador. */
    public void cancel() {
        cancelled = true;
    }

    /** Quadros recusados pelo filtro, com o motivo. */
    public List<String> violations() {
        return List.copyOf(violations);
    }

    /**
     * Consulta de situação direta pela porta, fora de qualquer conexão (Anexo A.4): versão, USB
     * reconhecido e luzes do teclado. Não envia teclas nem movimentos.
     */
    public byte[] info(int address) throws IOException {
        try (Transport t = new Port(new SerialTransport(port, baud))) {
            t.open();
            t.discardInput();
            return new Exchange(t, address, 500).call(Ch9329.GET_INFO);
        }
    }

    /**
     * Solta tudo diretamente pela porta, fora de qualquer conexão: a última proteção ao fim dos
     * testes. Falso se o adaptador não confirmou.
     */
    public boolean neutralize(int address) {
        try (Transport t = new Port(new SerialTransport(port, baud))) {
            t.open();
            t.discardInput();
            Exchange x = new Exchange(t, address, 500);
            x.call(Ch9329.KEYBOARD, Ch9329.data(Report.Keyboard.NEUTRAL));
            x.call(Ch9329.MOUSE_RELATIVE, Ch9329.data(new Report.Relative(0, 0, 0, 0, false)));
            x.call(
                    Ch9329.MOUSE_ABSOLUTE,
                    Ch9329.data(new Report.Absolute(2048, 2048, 0, 0, false)));
            try {
                x.call(Ch9329.MEDIA, Ch9329.data(Report.Media.NEUTRAL));
            } catch (AdapterException e) {
                // Nem todo adaptador aceita teclas multimídia.
            }
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private final class Port implements Transport {
        final SerialTransport inner;

        Port(SerialTransport inner) {
            this.inner = inner;
        }

        private void present() throws AdapterException {
            if (unplugged) {
                throw new AdapterException(
                        AdapterException.Cause.NO_RESPONSE, "cabo serial removido (simulação)");
            }
        }

        @Override
        public void open() throws IOException {
            present();
            inner.open();
            current = this;
        }

        @Override
        public void setBaud(int baud) {
            inner.setBaud(baud);
        }

        @Override
        public void write(byte[] data) throws IOException {
            present();
            String reason = FrameGuard.check(data, cancelled);
            if (reason != null) {
                // Depois do cancelamento, a recusa é o esperado, não um defeito.
                if (!cancelled) {
                    violations.add(reason);
                    violation.accept(reason);
                }
                throw new AdapterException(
                        AdapterException.Cause.OTHER, "recusado pela bancada: " + reason);
            }
            inner.write(data);
        }

        @Override
        public int read(byte[] buffer, int timeoutMillis) throws IOException {
            present();
            return inner.read(buffer, timeoutMillis);
        }

        @Override
        public int poll(byte[] buffer) throws IOException {
            present();
            return inner.poll(buffer);
        }

        @Override
        public void discardInput() {
            inner.discardInput();
        }

        @Override
        public void close() {
            inner.close();
            if (current == this) {
                current = null;
            }
        }
    }
}
