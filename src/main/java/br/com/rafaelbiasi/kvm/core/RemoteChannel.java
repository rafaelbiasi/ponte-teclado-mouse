package br.com.rafaelbiasi.kvm.core;

/**
 * Comunicação com o programa do computador remoto (evolução). Nenhum método espera pela resposta.
 */
public interface RemoteChannel {
    /**
     * Pede que o ponteiro do computador remoto seja colocado em um ponto, pelo próprio programa
     * dele (EV-21). Devolve o número do pedido, que volta nas posições informadas depois de
     * atendido.
     */
    int place(Point p);

    /** Há controle do computador remoto em uso (EV-11). */
    void controlActive(boolean active);
}
