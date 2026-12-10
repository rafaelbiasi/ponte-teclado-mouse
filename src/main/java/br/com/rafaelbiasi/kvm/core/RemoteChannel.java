package br.com.rafaelbiasi.kvm.core;

/**
 * Comunicação com o programa do computador remoto (seção 4.18). Nenhum método espera pela resposta.
 */
public interface RemoteChannel {
    /**
     * Pede que o ponteiro do computador remoto seja colocado em um ponto, pelo próprio programa
     * dele (RF-130). Devolve o número do pedido, que volta nas posições informadas depois de
     * atendido.
     */
    int place(Point p);

    /** Há controle do computador remoto em uso (RF-120). */
    void controlActive(boolean active);
}
