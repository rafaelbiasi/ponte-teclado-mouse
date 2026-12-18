package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.config.Extra;
import br.com.rafaelbiasi.kvm.config.MediaTarget;
import br.com.rafaelbiasi.kvm.config.Setting;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Teclado no computador remoto (RF-43 a RF-47, RF-55, RF-63). */
class RemoteKeyboardTest {
    private static final KeyInput A = new KeyInput('A', 0x1E, false, true);
    private static final KeyInput B = new KeyInput('B', 0x30, false, true);
    private static final KeyInput SHIFT = new KeyInput(0xA0, 0x2A, false, true);
    private static final KeyInput VOLUME_UP = new KeyInput(0xAF, 0, false, true);
    private static final KeyInput UNMAPPED = new KeyInput(0xFF, 0x70, false, true);

    private final Settings settings = new Settings(null);
    private final EventLog log = new EventLog();
    private final List<Report> sent = new ArrayList<>();
    private final RemoteKeyboard keyboard =
            new RemoteKeyboard(
                    settings,
                    log,
                    reports -> {
                        sent.addAll(reports);
                        return true;
                    });

    private <T> void set(Setting<T> s, T value) {
        try {
            settings.set(s, value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean press(KeyInput e) {
        return keyboard.press(e, e.id());
    }

    @Test
    void modifiersAndKeysFormTheFullState() {
        assertTrue(press(SHIFT));
        assertTrue(press(A));
        assertTrue(press(B));
        assertEquals(
                List.of(
                        new Report.Keyboard(0x02, List.of()),
                        new Report.Keyboard(0x02, List.of(0x04)),
                        new Report.Keyboard(0x02, List.of(0x04, 0x05))),
                sent);
        assertEquals(0x02, keyboard.modifiers());
        assertTrue(keyboard.release(A.id()));
        assertEquals(new Report.Keyboard(0x02, List.of(0x05)), sent.getLast());
        assertTrue(keyboard.release(SHIFT.id()));
        assertEquals(new Report.Keyboard(0, List.of(0x05)), sent.getLast());
        assertFalse(keyboard.idle());
        assertTrue(keyboard.release(B.id()));
        assertEquals(Report.Keyboard.NEUTRAL, sent.getLast());
        assertTrue(keyboard.idle());
    }

    @Test
    void aReleaseOfAKeyNotHeldIsNotSent() {
        assertFalse(keyboard.release(A.id()));
        assertEquals(List.of(), sent);
    }

    @Test
    void anUnmappedKeyIsHeldButNeverSent() { // RF-46
        assertTrue(press(UNMAPPED));
        assertTrue(keyboard.holds(UNMAPPED.id()));
        assertEquals(List.of(), sent);
        assertTrue(log.last().endsWith(Texts.get("keyboard.unmapped", 0xFF, 0x70)), log.last());
        assertTrue(keyboard.release(UNMAPPED.id()), "a soltura é retida");
        assertEquals(List.of(), sent);
    }

    @Test
    void theSeventhKeyIsIgnoredAndItsReleaseIsNotSent() { // RF-45
        for (int i = 0; i < 7; i++) {
            assertTrue(press(new KeyInput('1' + i, 0x02 + i, false, true)));
        }
        assertEquals(6, sent.size());
        assertTrue(log.last().endsWith(Texts.get("keyboard.sixKeys")), log.last());
        assertTrue(keyboard.release(0x08), "a sétima tecla continua retida");
        assertEquals(6, sent.size());
        assertTrue(keyboard.release(0x02));
        assertEquals(5, ((Report.Keyboard) sent.getLast()).keys().size());
        assertTrue(press(new KeyInput('8', 0x09, false, true)), "abre lugar para outra");
        assertEquals(6, ((Report.Keyboard) sent.getLast()).keys().size());
    }

    @Test
    void localMediaKeysActLocally() { // RF-47
        set(SettingDefs.MEDIA_TARGET, MediaTarget.LOCAL);
        assertFalse(press(VOLUME_UP));
        assertFalse(keyboard.holds(VOLUME_UP.id()));
        assertFalse(keyboard.retainsUnheldRelease(VOLUME_UP));
        assertTrue(keyboard.retainsUnheldRelease(A));
        assertTrue(keyboard.retainsUnheldRelease(UNMAPPED));
        assertEquals(List.of(), sent);
    }

    @Test
    void remoteMediaKeysAreSentAndMarkedAsUsed() { // RF-47
        assertFalse(keyboard.takeMediaUsed());
        assertTrue(press(VOLUME_UP));
        assertEquals(new Report.Media(1), sent.getLast());
        assertTrue(keyboard.retainsUnheldRelease(VOLUME_UP));
        assertTrue(keyboard.takeMediaUsed());
        assertFalse(keyboard.takeMediaUsed(), "a consulta apaga a marca");
        keyboard.markMediaUsed();
        assertTrue(keyboard.takeMediaUsed());
        assertTrue(keyboard.release(VOLUME_UP.id()));
        assertEquals(Report.Media.NEUTRAL, sent.getLast());
    }

    @Test
    void sideButtonsCombineWithMediaKeys() { // RF-39
        press(VOLUME_UP);
        keyboard.sideButton(16, true);
        assertEquals(new Report.Media(1 | KeyMap.MEDIA_FORWARD), sent.getLast());
        int count = sent.size();
        keyboard.sideButton(16, true);
        assertEquals(count, sent.size(), "sem mudança, nada é enviado");
        keyboard.sideButton(16, false);
        assertEquals(new Report.Media(1), sent.getLast());
    }

    @Test
    void ignoredSideButtonsSendNothing() { // RF-39
        set(SettingDefs.SIDE_BUTTONS, Extra.IGNORE);
        keyboard.sideButton(8, true);
        keyboard.sideButton(8, false);
        assertEquals(List.of(), sent);
    }

    @Test
    void typedCharactersRestoreWhatIsStillHeld() { // RF-55
        press(SHIFT);
        sent.clear();
        keyboard.type(List.of(new LocalDesktop.Stroke(0, 0x04), new LocalDesktop.Stroke(2, 0x05)));
        assertEquals(
                List.of(
                        new Report.Keyboard(0, List.of(0x04)),
                        Report.Keyboard.NEUTRAL,
                        new Report.Keyboard(2, List.of(0x05)),
                        Report.Keyboard.NEUTRAL,
                        new Report.Keyboard(2, List.of())),
                sent);
    }

    @Test
    void aCharacterWithoutKeysIsOnlyWarned() { // RF-55, RF-91
        keyboard.type(List.of());
        assertEquals(List.of(), sent);
        assertTrue(log.last().contains(Texts.get("keyboard.noKeyForCharacter")));
    }

    @Test
    void ctrlAltDelKeepsHeldMediaKeys() { // RF-63
        press(VOLUME_UP);
        keyboard.sideButton(8, true);
        press(A);
        assertEquals(
                List.of(
                        Report.Media.NEUTRAL,
                        Report.Keyboard.NEUTRAL,
                        new Report.Keyboard(0x05, List.of()),
                        new Report.Keyboard(0x05, List.of(0x4C)),
                        Report.Keyboard.NEUTRAL,
                        new Report.Keyboard(0, List.of(0x04)),
                        new Report.Media(1 | KeyMap.MEDIA_BACK)),
                keyboard.ctrlAltDel());
    }

    @Test
    void ctrlAltDelWithNothingHeldEndsNeutral() { // RF-63
        assertEquals(
                List.of(
                        Report.Keyboard.NEUTRAL,
                        new Report.Keyboard(0x05, List.of()),
                        new Report.Keyboard(0x05, List.of(0x4C)),
                        Report.Keyboard.NEUTRAL),
                keyboard.ctrlAltDel());
    }

    @Test
    void clearingForgetsEverythingAndReturnsWhatWasHeld() { // RF-64, RF-65
        press(SHIFT);
        press(A);
        press(UNMAPPED);
        press(VOLUME_UP);
        keyboard.sideButton(8, true);
        assertEquals(Set.of(SHIFT.id(), A.id(), UNMAPPED.id(), VOLUME_UP.id()), keyboard.clear());
        assertTrue(keyboard.idle());
        assertEquals(0, keyboard.modifiers());
        assertEquals(Report.Keyboard.NEUTRAL, keyboard.current());
        assertEquals(List.of(Report.Keyboard.NEUTRAL), keyboard.ctrlAltDel().subList(0, 1));
    }
}
