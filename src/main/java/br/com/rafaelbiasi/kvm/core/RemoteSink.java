package br.com.rafaelbiasi.kvm.core;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** Destino das mensagens para o computador remoto. Nenhum método espera pelo adaptador (RQ-02). */
public interface RemoteSink {
    boolean healthy();

    /** Enfileira todas as mensagens, em ordem; falso se a conexão não estiver saudável. */
    boolean send(List<? extends Report> reports);

    /**
     * Travas ligadas no computador remoto, conforme a última informação. Bits 0 a 2: Num, Caps e
     * Scroll Lock.
     */
    int leds();

    /** Quantidade de mensagens de deslocamento relativo ainda por enviar. */
    int relativeBacklog();

    /**
     * Intervalos entre movimentos enviados desde a chamada anterior (RF-133); nulo se não houver o
     * bastante.
     */
    default MotionTimes.@Nullable Summary takeMotionTimes() {
        return null;
    }
}
