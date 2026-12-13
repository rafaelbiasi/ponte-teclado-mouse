package br.com.rafaelbiasi.kvm.adapter;

import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.function.Consumer;

/**
 * Envio de um comando e espera pela respectiva resposta. Usado por uma única thread.
 *
 * <p>A leitura é contínua: o que chega depois da resposta fica guardado, e a situação enviada sem
 * pedido ({@code 81}) e os dados do canal ({@code 87}) são separados das respostas.
 *
 * <p>Os blocos do canal podem ser enviados sem esperar a resposta ({@link #post}): o adaptador
 * responde em ordem, e as respostas deles chegam antes da de qualquer comando enviado depois.
 */
final class Exchange {
    private final Transport transport;
    private final int address;
    private final int timeoutMillis;
    private final Consumer<byte[]> spontaneousInfo;
    private final Consumer<byte[]> channelData;
    private final FrameReader reader = new FrameReader();
    private final byte[] buffer = new byte[256];

    /** Quando cada envio sem espera ainda sem resposta foi feito, do mais antigo ao mais novo. */
    private final ArrayDeque<Long> posted = new ArrayDeque<>();

    /** Recusa de um envio sem espera, ainda não tratada. */
    private AdapterException postRefused;

    Exchange(Transport transport, int address, int timeoutMillis) {
        this(transport, address, timeoutMillis, info -> {}, data -> {});
    }

    /**
     * {@code spontaneousInfo} recebe os dados da situação enviada sem pedido, e {@code
     * channelData}, os dados recebidos pelo canal (Anexo A.9).
     */
    Exchange(
            Transport transport,
            int address,
            int timeoutMillis,
            Consumer<byte[]> spontaneousInfo,
            Consumer<byte[]> channelData) {
        this.spontaneousInfo = spontaneousInfo;
        this.channelData = channelData;
        this.transport = transport;
        this.address = address;
        this.timeoutMillis = timeoutMillis;
    }

    /**
     * Devolve os dados da resposta; lança {@link AdapterException} em recusa, resposta inválida ou
     * silêncio.
     */
    byte[] call(int command, byte... data) throws IOException {
        return call(command, timeoutMillis, false, data);
    }

    /**
     * Soltura depois de uma falha: a resposta atrasada de um comando anterior é ignorada, em vez de
     * ser tratada como inválida.
     */
    void release(int command, int timeoutMillis, byte... data) throws IOException {
        call(command, timeoutMillis, true, data);
    }

    /**
     * Envia sem esperar a resposta, que chega depois, em ordem, e é conferida por {@link #pump},
     * {@link #awaitPosted} ou pelo próximo {@link #call}. Só para o canal (Anexo A.9): a recusa
     * fica para {@link #takePostRefusal}, e uma resposta inválida é falha, como em {@link #call}.
     */
    void post(int command, byte... data) throws IOException {
        pump();
        transport.write(Ch9329.frame(address, command, data));
        posted.addLast(System.nanoTime());
    }

    /** Envios sem espera ainda sem resposta. */
    int posted() {
        return posted.size();
    }

    /**
     * Espera a resposta do envio sem espera mais antigo. Falso se ela não chegar no prazo, contado
     * do envio; os que estavam sem resposta deixam de ser esperados, e quem chama confere o
     * adaptador.
     */
    boolean awaitPosted() throws IOException {
        if (posted.isEmpty()) {
            return true;
        }
        int before = posted.size();
        long deadline = posted.getFirst() + timeoutMillis * 1_000_000L;
        while (posted.size() == before) {
            long now = System.nanoTime();
            byte[] f = reader.next(now);
            if (f != null) {
                unsolicited(f);
                continue;
            }
            if (now >= deadline) {
                posted.clear();
                return false;
            }
            reader.feed(buffer, transport.read(buffer, 50), System.nanoTime());
        }
        return true;
    }

    /** A recusa de um envio sem espera, se houve, só uma vez. */
    AdapterException takePostRefusal() {
        AdapterException e = postRefused;
        postRefused = null;
        return e;
    }

    /**
     * Trata o que já chegou, sem esperar. Nada do que chega sem comando em andamento é resposta.
     */
    void pump() throws IOException {
        int n;
        while ((n = transport.poll(buffer)) > 0) {
            reader.feed(buffer, n, System.nanoTime());
        }
        for (byte[] f; (f = reader.next(System.nanoTime())) != null; ) {
            unsolicited(f);
        }
    }

    /** Bytes recebidos que não formavam uma mensagem válida (RF-121). */
    long discarded() {
        return reader.discarded();
    }

    private byte[] call(int command, int timeoutMillis, boolean skipLate, byte... data)
            throws IOException {
        // Uma situação recebida antes do pedido não deve passar por resposta dele.
        pump();
        transport.write(Ch9329.frame(address, command, data));
        long deadline = System.nanoTime() + timeoutMillis * 1_000_000L;
        while (true) {
            long now = System.nanoTime();
            byte[] f = reader.next(now);
            if (f != null) {
                int reply = f[3] & 0xFF;
                // Sem os dois bits mais altos, o código da resposta é o do comando (A.4).
                boolean late = skipLate && (reply & 0x3F) != command;
                if (!late && !Ch9329.unsolicited(command, reply) && !channelReply(command, reply)) {
                    // A resposta deste comando chegou: as dos envios anteriores que faltam se
                    // perderam, e o adaptador continua respondendo.
                    posted.clear();
                    return validate(command, f);
                }
                unsolicited(f);
                continue;
            }
            long left = (deadline - now) / 1_000_000;
            if (left <= 0) {
                throw new AdapterException(
                        AdapterException.Cause.NO_RESPONSE,
                        Texts.get("exchange.timeout", timeoutMillis));
            }
            // Passos fixos evitam reconfigurar a porta a cada leitura.
            reader.feed(buffer, transport.read(buffer, 50), System.nanoTime());
        }
    }

    /**
     * Resposta de um bloco do canal que não é a do comando em andamento: de um envio sem espera,
     * que vem antes da de qualquer comando seguinte, ou atrasada, depois do prazo.
     */
    private boolean channelReply(int command, int reply) {
        return (reply & 0x3F) == Ch9329.CHANNEL_SEND
                && (command != Ch9329.CHANNEL_SEND || !posted.isEmpty());
    }

    private void unsolicited(byte[] f) throws AdapterException {
        int code = f[3] & 0xFF;
        if ((code & 0x3F) == Ch9329.CHANNEL_SEND) {
            if (posted.isEmpty()) {
                return; // atrasada: o prazo dela já passou
            }
            posted.removeFirst();
            try {
                validate(Ch9329.CHANNEL_SEND, f);
            } catch (AdapterException e) {
                if (e.cause != AdapterException.Cause.REFUSED) {
                    throw e;
                }
                if (postRefused == null) {
                    postRefused = e;
                }
            }
        } else if (code == 0x81 && f.length == 14) {
            spontaneousInfo.accept(Arrays.copyOfRange(f, 5, 13));
        } else if (code == Ch9329.HID_DATA) {
            channelData.accept(Arrays.copyOfRange(f, 5, f.length - 1));
        }
        // Outros, como respostas atrasadas, não interessam mais.
    }

    private byte[] validate(int command, byte[] f) throws AdapterException {
        int from = f[2] & 0xFF;
        int reply = f[3] & 0xFF;
        // Um adaptador com endereço 0 aceita comandos destinados a qualquer endereço.
        if (f[f.length - 1] != Ch9329.checksum(f) || from != address && from != 0) {
            throw new AdapterException(AdapterException.Cause.OTHER, Texts.get("exchange.invalid"));
        }
        byte[] data = Arrays.copyOfRange(f, 5, f.length - 1);
        int expected =
                switch (command) {
                    case Ch9329.GET_INFO -> 8;
                    case Ch9329.GET_CONFIG -> Ch9329.CONFIG_SIZE;
                    default -> 1;
                };
        boolean refused =
                reply == (command | 0xC0)
                        || reply == (command | 0x80)
                                && expected == 1
                                && data.length == 1
                                && data[0] != 0;
        if (refused) {
            throw new AdapterException(
                    AdapterException.Cause.REFUSED,
                    Texts.get(
                            "exchange.refused",
                            command,
                            Ch9329.reason(data.length == 0 ? 0 : data[0] & 0xFF)));
        }
        if (reply != (command | 0x80) || data.length != expected) {
            throw new AdapterException(
                    AdapterException.Cause.OTHER, Texts.get("exchange.unexpected"));
        }
        return data;
    }
}
