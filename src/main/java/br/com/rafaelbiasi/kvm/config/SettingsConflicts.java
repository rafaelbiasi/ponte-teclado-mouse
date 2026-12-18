package br.com.rafaelbiasi.kvm.config;

import static br.com.rafaelbiasi.kvm.config.SettingDefs.CORNER;
import static br.com.rafaelbiasi.kvm.config.SettingDefs.HOTKEY_CAD;
import static br.com.rafaelbiasi.kvm.config.SettingDefs.HOTKEY_EMERGENCY;
import static br.com.rafaelbiasi.kvm.config.SettingDefs.HOTKEY_LOCK;
import static br.com.rafaelbiasi.kvm.config.SettingDefs.HOTKEY_RECENTER;
import static br.com.rafaelbiasi.kvm.config.SettingDefs.JIGGLE_MAX;
import static br.com.rafaelbiasi.kvm.config.SettingDefs.JIGGLE_MIN;
import static br.com.rafaelbiasi.kvm.config.SettingDefs.JIGGLE_TIMING;
import static br.com.rafaelbiasi.kvm.config.SettingDefs.MONITORS;
import static br.com.rafaelbiasi.kvm.config.SettingDefs.READY_DISTANCE;
import static br.com.rafaelbiasi.kvm.config.SettingDefs.RETURN_INSET;
import static br.com.rafaelbiasi.kvm.config.SettingDefs.SIDE;

import br.com.rafaelbiasi.kvm.core.*;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.*;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/** Regras entre valores de configurações que, sozinhos, são válidos. */
public final class SettingsConflicts {
    private SettingsConflicts() {}

    /**
     * Incompatibilidade entre valores individualmente válidos: a explicação e as configurações que
     * a resolvem, a primeira delas a mostrar ao usuário (RF-164).
     */
    public record Conflict(String message, List<Setting<?>> settings) {}

    /** Explica a incompatibilidade entre valores individualmente válidos, ou {@code null}. */
    public static @Nullable String conflict(
            Map<Setting<?>, Object> candidate, List<Monitor> monitors) {
        Conflict c = conflicting(candidate, monitors);
        return c == null ? null : c.message();
    }

    /** A incompatibilidade entre valores individualmente válidos, ou {@code null}. */
    public static @Nullable Conflict conflicting(
            Map<Setting<?>, Object> candidate, List<Monitor> monitors) {
        int ready = value(candidate, READY_DISTANCE);
        int corner = value(candidate, CORNER);
        Side side = value(candidate, SIDE);
        if (value(candidate, RETURN_INSET) >= ready) {
            return new Conflict(
                    Texts.get("settings.conflict.return"), List.of(RETURN_INSET, READY_DISTANCE));
        }
        List<String> chosen = value(candidate, MONITORS);
        for (Monitor m : monitors) {
            if (!chosen.isEmpty() && !chosen.contains(m.id())) {
                continue;
            }
            int depth = side.horizontal() ? m.box().w() : m.box().h();
            if (ready * 2 >= depth || corner * 2 >= m.box().alongLength(side)) {
                return new Conflict(
                        Texts.get("settings.conflict.monitor", m.name()),
                        ready * 2 >= depth
                                ? List.of(READY_DISTANCE, RETURN_INSET, MONITORS)
                                : List.of(CORNER, MONITORS));
            }
        }
        List<Setting<Hotkey>> shortcuts =
                List.of(HOTKEY_EMERGENCY, HOTKEY_LOCK, HOTKEY_CAD, HOTKEY_RECENTER);
        List<Hotkey> used =
                shortcuts.stream().map(s -> value(candidate, s)).filter(h -> !h.none()).toList();
        if (used.stream().collect(Collectors.toSet()).size() != used.size()) {
            return new Conflict(Texts.get("settings.conflict.hotkeys"), List.copyOf(shortcuts));
        }
        if (value(candidate, JIGGLE_TIMING) == JiggleTiming.RANDOM
                && value(candidate, JIGGLE_MIN) > value(candidate, JIGGLE_MAX)) {
            return new Conflict(
                    Texts.get("settings.conflict.jiggleRange"), List.of(JIGGLE_MIN, JIGGLE_MAX));
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <T> T value(Map<Setting<?>, Object> map, Setting<T> s) {
        return (T) map.getOrDefault(s, s.defaultValue);
    }
}
