package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class PairingTest {
    /** Cofre na memória, que conta as gravações e guarda o que for posto à parte. */
    private static final class MemoryVault implements Pairing.Vault {
        byte[] data;
        byte[] aside;
        int writes;
        boolean canSetAside = true;

        @Override
        public byte[] read() {
            return data;
        }

        @Override
        public void write(byte[] d) {
            data = d.clone();
            writes++;
        }

        @Override
        public String setAside() throws IOException {
            if (!canSetAside) {
                throw new IOException("arquivo em uso");
            }
            aside = data;
            data = null;
            return "canal.chave.invalida";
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
    void unreadableVaultIsKeptAsideBeforeANewIdentityIsCreated() { // RF-143
        MemoryVault vault = new MemoryVault();
        Pairing original = Pairing.load(vault, m -> fail(m));
        vault.data[vault.data.length / 2] ^= 1;
        byte[] unreadable = vault.data.clone();
        List<String> problems = new ArrayList<>();
        Pairing replaced = Pairing.load(vault, problems::add);
        assertEquals(1, problems.size());
        assertTrue(problems.getFirst().contains("mantido como canal.chave.invalida"));
        assertTrue(problems.getFirst().contains("o pareamento será pedido de novo"));
        assertArrayEquals(unreadable, vault.aside, "o arquivo ilegível é mantido");
        assertFalse(replaced.paired());
        assertFalse(Arrays.equals(original.publicKey(), replaced.publicKey()));
        assertArrayEquals(
                replaced.publicKey(),
                Pairing.load(vault, m -> fail(m)).publicKey(),
                "a identidade nova é gravada");
    }

    @Test
    void unreadableVaultThatCannotBeKeptAsideIsNeverOverwritten() throws Exception { // RF-143
        MemoryVault vault = new MemoryVault();
        Pairing.load(vault, m -> fail(m));
        vault.data[vault.data.length / 2] ^= 1;
        byte[] unreadable = vault.data.clone();
        int writes = vault.writes;
        vault.canSetAside = false;
        List<String> problems = new ArrayList<>();
        Pairing p = Pairing.load(vault, problems::add);
        assertEquals(1, problems.size());
        assertTrue(problems.getFirst().contains("arquivo em uso"));
        assertTrue(problems.getFirst().contains("só para esta execução"));

        byte[] other = Pairing.inMemory().publicKey();
        assertThrows(IOException.class, () -> p.trust(other));
        assertTrue(p.trusts(other), "a confiança vale até o fim da execução");
        assertEquals(writes, vault.writes);
        assertArrayEquals(unreadable, vault.data, "o arquivo não é alterado");
    }

    @Test
    void invalidPeerKeyIsRefused() { // RF-141
        Pairing p = Pairing.inMemory();
        // Ponto de ordem baixa: levaria a um segredo nulo, conhecido por qualquer um.
        assertThrows(GeneralSecurityException.class, () -> p.agree(new byte[32]));
        assertThrows(GeneralSecurityException.class, () -> p.agree(new byte[31]));
    }
}
