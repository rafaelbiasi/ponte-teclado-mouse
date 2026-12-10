package br.com.rafaelbiasi.kvm.channel;

import java.io.IOException;

/** Identidades já pareadas, para os testes que não tratam do pareamento. */
public final class TestKeys {
    private static final Pairing LOCAL = Pairing.inMemory();
    private static final Pairing REMOTE = Pairing.inMemory();

    static {
        try {
            LOCAL.trust(REMOTE.publicKey());
            REMOTE.trust(LOCAL.publicKey());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private TestKeys() {}

    /** Identidade do papel, pareada com a do outro papel. */
    public static Pairing of(int role) {
        return role == Endpoint.ROLE_LOCAL ? LOCAL : REMOTE;
    }
}
