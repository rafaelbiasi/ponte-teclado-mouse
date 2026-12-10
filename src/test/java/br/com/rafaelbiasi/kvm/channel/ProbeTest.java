package br.com.rafaelbiasi.kvm.channel;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ProbeTest {
    @Test
    void messagesAlternateSizesAndAreChecked() { // etapa 0 da evolução
        assertEquals(8, Probe.message(Probe.LOCAL, 0).length);
        assertEquals(63, Probe.message(Probe.LOCAL, 1).length);
        for (int seq : new int[] {0, 1, 300, 65535}) {
            byte[] m = Probe.message(Probe.LOCAL, seq);
            assertEquals(seq, Probe.check(m, Probe.LOCAL));
            assertEquals(seq, Probe.check(Probe.echo(m), Probe.ECHO));
            assertEquals(-1, Probe.check(m, Probe.REMOTE), "outra origem");
        }
    }

    @Test
    void changedContentIsRejected() {
        byte[] m = Probe.message(Probe.REMOTE, 5);
        m[20] ^= 1;
        assertEquals(-1, Probe.check(m, Probe.REMOTE));
    }
}
