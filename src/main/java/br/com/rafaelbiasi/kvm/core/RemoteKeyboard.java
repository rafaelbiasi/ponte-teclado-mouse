package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.config.Extra;
import br.com.rafaelbiasi.kvm.config.MediaTarget;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Teclado no computador remoto: teclas, modificadoras, multimídia e botões laterais mantidos
 * durante o controle dele, e os relatórios que os representam. Usado pela thread de captura.
 */
final class RemoteKeyboard {
    /** Envia ao computador remoto; falso se o adaptador não aceitar. */
    interface Sender {
        boolean send(List<? extends Report> reports);
    }

    /** Tecla mantida que não vai ao computador remoto, mas cuja soltura é retida. */
    private static final KeyMap.Target IGNORED = new KeyMap.Target(KeyMap.Kind.KEY, 0);

    /** Limite do adaptador para teclas comuns simultâneas. */
    private static final int MAX_KEYS = 6;

    private final Settings settings;
    private final EventLog log;
    private final Sender sender;

    private final Map<Integer, KeyMap.Target> held = new HashMap<>();
    private final LinkedHashMap<Integer, Integer> keys = new LinkedHashMap<>();
    private int modifiers;
    private int mediaKeys;
    private int sideButtonMedia;
    private boolean mediaUsed;

    RemoteKeyboard(Settings settings, EventLog log, Sender sender) {
        this.settings = settings;
        this.log = log;
        this.sender = sender;
    }

    boolean holds(int id) {
        return held.containsKey(id);
    }

    /** Nenhuma tecla mantida. */
    boolean idle() {
        return held.isEmpty();
    }

    /** Modificadoras mantidas, nos bits do Anexo A.3. */
    int modifiers() {
        return modifiers;
    }

    /** Estado atual das teclas comuns e modificadoras. */
    Report.Keyboard current() {
        return new Report.Keyboard(modifiers, keys.values().stream().distinct().toList());
    }

    /** Tecla pressionada. Falso se ela deve agir no computador local, como a multimídia local. */
    boolean press(KeyInput e, int id) {
        if (held.containsKey(id)) {
            return true; // a repetição é feita pelo computador remoto (RF-44)
        }
        KeyMap.Target target = KeyMap.lookup(e.vk(), e.scan(), e.extended());
        if (target == null) {
            held.put(id, IGNORED);
            log.warn(
                    Texts.get(
                            e.extended() ? "keyboard.unmappedExtended" : "keyboard.unmapped",
                            e.vk(),
                            e.scan()));
            return true;
        }
        switch (target.kind()) {
            case MEDIA -> {
                if (settings.get(SettingDefs.MEDIA_TARGET) == MediaTarget.LOCAL) {
                    return false;
                }
                held.put(id, target);
                mediaKeys |= target.code();
                sendMedia();
            }
            case MODIFIER -> {
                held.put(id, target);
                modifiers |= target.code();
                sender.send(List.of(current()));
            }
            case KEY -> {
                if (keys.size() >= MAX_KEYS) {
                    held.put(id, IGNORED);
                    log.warn(Texts.get("keyboard.sixKeys"));
                } else {
                    held.put(id, target);
                    keys.put(id, target.code());
                    sender.send(List.of(current()));
                }
            }
        }
        return true;
    }

    /** Soltura de uma tecla. Falso se ela não estava mantida. */
    boolean release(int id) {
        KeyMap.Target target = held.remove(id);
        if (target == null) {
            return false;
        }
        switch (target.kind()) {
            case MEDIA -> {
                mediaKeys &= ~target.code();
                sendMedia();
            }
            case MODIFIER -> {
                modifiers &= ~target.code();
                sender.send(List.of(current()));
            }
            case KEY -> {
                if (keys.remove(id) != null) {
                    sender.send(List.of(current()));
                }
            }
        }
        return true;
    }

    /**
     * Soltura de uma tecla que não estava mantida: retida, exceto a multimídia que age no
     * computador local.
     */
    boolean retainsUnheldRelease(KeyInput e) {
        KeyMap.Target other = KeyMap.lookup(e.vk(), e.scan(), e.extended());
        return other == null
                || other.kind() != KeyMap.Kind.MEDIA
                || settings.get(SettingDefs.MEDIA_TARGET) != MediaTarget.LOCAL;
    }

    /**
     * Botão lateral do mouse: 8 voltar, 16 avançar. Equivalente às teclas multimídia, se assim
     * configurado.
     */
    void sideButton(int mask, boolean down) {
        int media = mask == 8 ? KeyMap.MEDIA_BACK : KeyMap.MEDIA_FORWARD;
        boolean equivalent = settings.get(SettingDefs.SIDE_BUTTONS) == Extra.EQUIVALENT;
        int next = down && equivalent ? sideButtonMedia | media : sideButtonMedia & ~media;
        if (next != sideButtonMedia) {
            sideButtonMedia = next;
            sendMedia();
        }
    }

    /**
     * Caractere enviado por outro programa, já convertido nos toques do layout local (RF-55). O
     * caractere não é registrado (RF-91).
     */
    void type(List<LocalDesktop.Stroke> strokes) {
        if (strokes.isEmpty()) {
            log.warn(Texts.get("keyboard.noKeyForCharacter"));
            return;
        }
        List<Report> out = new ArrayList<>();
        for (LocalDesktop.Stroke s : strokes) {
            out.add(new Report.Keyboard(s.modifiers(), List.of(s.usage())));
            out.add(Report.Keyboard.NEUTRAL);
        }
        if (modifiers != 0 || !keys.isEmpty()) {
            out.add(current());
        }
        sender.send(out);
    }

    /** Ctrl+Alt+Del, sem perder o que continua mantido. */
    List<Report> ctrlAltDel() {
        List<Report> out = new ArrayList<>();
        int media = mediaKeys | sideButtonMedia;
        if (media != 0) {
            out.add(Report.Media.NEUTRAL);
        }
        out.add(Report.Keyboard.NEUTRAL);
        out.add(new Report.Keyboard(0x05, List.of()));
        out.add(new Report.Keyboard(0x05, List.of(0x4C)));
        out.add(Report.Keyboard.NEUTRAL);
        if (modifiers != 0 || !keys.isEmpty()) {
            out.add(current());
        }
        if (media != 0) {
            out.add(new Report.Media(media));
        }
        return out;
    }

    /**
     * Esquece tudo, ao fim do controle. Devolve as teclas ainda pressionadas, cuja soltura deve ser
     * retida.
     */
    Set<Integer> clear() {
        Set<Integer> pressed = new HashSet<>(held.keySet());
        held.clear();
        keys.clear();
        modifiers = 0;
        mediaKeys = 0;
        sideButtonMedia = 0;
        return pressed;
    }

    /** As teclas multimídia foram usadas desde a última consulta: o estado neutro as inclui. */
    boolean takeMediaUsed() {
        boolean used = mediaUsed;
        mediaUsed = false;
        return used;
    }

    void markMediaUsed() {
        mediaUsed = true;
    }

    private void sendMedia() {
        mediaUsed = true;
        sender.send(List.of(new Report.Media(mediaKeys | sideButtonMedia)));
    }
}
