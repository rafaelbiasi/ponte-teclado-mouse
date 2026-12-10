package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PairingTest {
    /** Cofre na memória, que conta as gravações. */
    private static final class MemoryVault implements Pairing.Vault {
        byte[] data;
        int writes;

        @Override
        public byte[] read() {
            return data;
        }

        @Override
        public void write(byte[] d) {
            data = d.clone();
            writes++;
        }
    }

    @Test
    void identityAndPairingSurviveARestart() throws Exception { // RF-143
        MemoryVault vault = new MemoryVault();
        Pairing first = Pairing.load(vault, m -> fail(m));
        assertFalse(first.paired());
        byte[] other = Pairing.inMemory().publicKey();
        first.trust(other);

        Pairing again = Pairing.load(vault, m -> fail(m));
        assertArrayEquals(first.publicKey(), again.publicKey());
        assertTrue(again.trusts(other));
        assertFalse(again.trusts(Pairing.inMemory().publicKey()));
    }

    @Test
    void unreadableVaultCreatesANewIdentity() { // RF-143
        MemoryVault vault = new MemoryVault();
        Pairing original = Pairing.load(vault, m -> fail(m));
        vault.data[vault.data.length / 2] ^= 1;
        List<String> problems = new ArrayList<>();
        Pairing replaced = Pairing.load(vault, problems::add);
        assertEquals(1, problems.size());
        assertTrue(problems.getFirst().contains("o pareamento será pedido de novo"));
        assertFalse(replaced.paired());
        assertFalse(java.util.Arrays.equals(original.publicKey(), replaced.publicKey()));
    }

    @Test
    void invalidPeerKeyIsRefused() { // RF-141
        Pairing p = Pairing.inMemory();
        // Ponto de ordem baixa: levaria a um segredo nulo, conhecido por qualquer um.
        assertThrows(GeneralSecurityException.class, () -> p.agree(new byte[32]));
        assertThrows(GeneralSecurityException.class, () -> p.agree(new byte[31]));
    }
}
