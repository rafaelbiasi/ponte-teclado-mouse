package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Num, Caps e Scroll Lock iguais nos dois computadores (RF-107). */
class LockSyncTest {
    private static final int NUM = 1;
    private static final int CAPS = 2;
    private static final int SCROLL = 4;

    private final Bench b = new Bench();
    private final LockSync sync = new LockSync(b, b.settings);

    private static List<Report> toggle(int usage) {
        return List.of(new Report.Keyboard(0, List.of(usage)), Report.Keyboard.NEUTRAL);
    }

    @Test
    void onlyTheDifferentLocksAreToggled() {
        b.locks = NUM | SCROLL;
        b.leds = NUM | CAPS;
        assertEquals(
                List.of(
                        new Report.Keyboard(0, List.of(0x39)),
                        Report.Keyboard.NEUTRAL,
                        new Report.Keyboard(0, List.of(0x47)),
                        Report.Keyboard.NEUTRAL),
                sync.match(b));
        b.leds = NUM | SCROLL;
        b.now += 1_000_000_000L;
        assertEquals(List.of(), sync.match(b), "já iguais");
    }

    @Test
    void aToggleNotYetConfirmedIsNotRepeated() {
        b.locks = NUM | CAPS;
        b.leds = NUM;
        assertEquals(toggle(0x39), sync.match(b));
        b.now += 100_000_000L;
        assertEquals(List.of(), sync.match(b), "o computador remoto ainda não informou");
        b.now += 500_000_000L;
        assertEquals(toggle(0x39), sync.match(b), "sem confirmação, o toque perdido é refeito");
    }

    @Test
    void withoutTheSettingOrTheAdapterNothingIsSent() {
        b.locks = CAPS;
        assertEquals(List.of(), sync.match(null));
        b.set(SettingDefs.SYNC_LOCKS, false);
        assertEquals(List.of(), sync.match(b));
    }

    @Test
    void aRemoteChangeIsRepeatedLocally() {
        b.locks = NUM;
        b.leds = NUM;
        sync.match(b);
        b.leds = NUM | CAPS;
        sync.follow(b);
        assertEquals(NUM | CAPS, b.locks);
        b.leds = CAPS;
        sync.follow(b);
        assertEquals(CAPS, b.locks);
    }

    @Test
    void aLockTheRemoteRefusesIsNotUndoneLocally() {
        b.locks = NUM | SCROLL;
        b.leds = NUM;
        assertEquals(toggle(0x47), sync.match(b));
        // O computador remoto não aceita Scroll Lock e continua informando só Num.
        sync.follow(b);
        assertEquals(NUM | SCROLL, b.locks);
        b.leds = NUM | CAPS;
        sync.follow(b);
        assertEquals(NUM | CAPS | SCROLL, b.locks, "só a mudança de Caps é repetida");
    }

    @Test
    void aChangeTheLocalAlreadyHasIsNotToggledAgain() {
        b.locks = NUM;
        b.leds = NUM;
        sync.match(b);
        b.locks = NUM | CAPS; // mudou nos dois ao mesmo tempo
        b.leds = NUM | CAPS;
        sync.follow(b);
        assertEquals(NUM | CAPS, b.locks);
    }

    @Test
    void withoutTheSettingTheLocalLocksStay() {
        b.locks = NUM;
        b.leds = NUM;
        sync.match(b);
        b.set(SettingDefs.SYNC_LOCKS, false);
        b.leds = NUM | CAPS;
        sync.follow(b);
        assertEquals(NUM, b.locks);
        sync.follow(null);
        assertEquals(NUM, b.locks);
    }
}
