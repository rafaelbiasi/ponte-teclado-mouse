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

    /**
     * Brilho na borda do computador remoto (RF-150): a borda voltada para o computador local, a
     * aparência, as telas de chegada, com o bit {@code i} para a tela {@code i} (RF-155), o ponto
     * de passagem e a intensidade, de 1 a 255; 0 apaga. Vale o mais recente, sem reenvio.
     */
    void glow(Side facing, Glow.Look look, int entry, Point spot, int level);

    /**
     * Durante o controle, o próprio computador remoto acende o brilho da borda de retorno, a partir
     * do ponteiro dele, até {@code reach} pixels dela; 0 deixa de acender (RF-152). Assim, o ponto
     * não ocupa o canal a cada movimento (CA-46). Falso se o programa do computador remoto não sabe
     * fazer isso: o brilho segue por {@link #glow}.
     */
    boolean returnGlow(Side facing, Glow.Look look, int reach);

    /** Chegada destacada no ponto {@code at}, junto à borda {@code facing}; ver PortalStreak. */
    void arrival(Side facing, Point at, int rgb);
}
