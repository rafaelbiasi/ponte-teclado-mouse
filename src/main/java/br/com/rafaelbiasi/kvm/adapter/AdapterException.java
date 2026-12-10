package br.com.rafaelbiasi.kvm.adapter;

import java.io.IOException;

/** Problema de comunicação com o adaptador, com mensagem pronta para o usuário. */
public final class AdapterException extends IOException {
    public enum Cause {
        /** Porta indisponível ou adaptador que não responde: vale a pena procurá-lo (RF-09). */
        NO_RESPONSE,
        /** O adaptador respondeu recusando o comando. */
        REFUSED,
        /** O computador remoto não reconheceu o adaptador pelo USB. */
        NO_USB,
        OTHER
    }

    public final Cause cause;

    public AdapterException(Cause cause, String message) {
        super(message);
        this.cause = cause;
    }
}
