package br.com.rafaelbiasi.kvm.channel;

import java.util.Random;

/** Textos para os testes do canal. */
public final class TestText {
    private TestText() {}

    /** Caracteres visíveis sorteados: a compressão quase não os reduz. */
    public static String noise(int length, long seed) {
        Random r = new Random(seed);
        StringBuilder b = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            b.append((char) (0x21 + r.nextInt(94)));
        }
        return b.toString();
    }
}
