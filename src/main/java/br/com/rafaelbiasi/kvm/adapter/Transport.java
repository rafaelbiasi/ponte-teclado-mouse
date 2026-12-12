package br.com.rafaelbiasi.kvm.adapter;

import java.io.IOException;

/** Canal de bytes até o adaptador. */
public interface Transport extends AutoCloseable {
    void open() throws IOException;

    /** Muda a velocidade da porta, aberta ou não. */
    void setBaud(int baud);

    void write(byte[] data) throws IOException;

    /** Espera por ao menos um byte, até o limite; devolve a quantidade lida, possivelmente zero. */
    int read(byte[] buffer, int timeoutMillis) throws IOException;

    /** Lê o que já foi recebido, sem esperar; devolve a quantidade lida, possivelmente zero. */
    int poll(byte[] buffer) throws IOException;

    /** Descarta o que foi recebido e ainda não lido. */
    void discardInput();

    @Override
    void close();
}
