package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import java.util.Objects;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Brilho na borda (RF-150 a RF-152): o mostrado no computador local e o pedido ao computador
 * remoto. O {@link Controller} decide onde o brilho fica; aqui ficam o que já foi mostrado ou
 * pedido, a aparência e as repetições do pedido ao computador remoto, que vai sem confirmação.
 *
 * <p>Usado só pela thread de captura.
 */
final class GlowControl {
    /**
     * Vezes que o pedido de apagar o brilho é repetido no computador remoto, pois vai sem
     * confirmação (RF-150).
     */
    static final int OFF_RESENDS = 3;

    private final Settings settings;
    private final RemoteProgram program;
    private final PortalStreak streak;

    /** Borda dos portais em vigor; o computador remoto brilha na oposta. */
    private final Supplier<Side> side;

    /** Telas de chegada em vigor (RF-155). */
    private final IntSupplier entry;

    private Controller.GlowDisplay display = (g, look) -> {};
    private @Nullable Glow shown;
    private Glow.@Nullable Look lookShown;
    private @Nullable Point remoteSpot;
    private int remoteLevel;
    private int remoteOffResends;

    /** O computador remoto acende o próprio brilho da borda de retorno (RF-152). */
    private boolean remoteGlowsItself;

    GlowControl(
            Settings settings,
            RemoteProgram program,
            PortalStreak streak,
            Supplier<Side> side,
            IntSupplier entry) {
        this.settings = settings;
        this.program = program;
        this.streak = streak;
        this.side = side;
        this.entry = entry;
    }

    void display(Controller.GlowDisplay display) {
        this.display = display;
    }

    /** Destaca a chegada no computador local; ver PortalStreak. */
    void arrived(Side side, Box screen, Point at, int rgb) {
        display.arrived(side, screen, at, rgb);
    }

    /** Zero sem o brilho ou fora da distância dele; em degraus, para poupar atualizações. */
    double strength(int distance) {
        if (!settings.get(SettingDefs.GLOW)) {
            return 0;
        }
        return Glow.stepped(distance, settings.get(SettingDefs.GLOW_DISTANCE));
    }

    /**
     * Mostra {@code local} no computador local e pede o brilho em {@code remote} ao computador
     * remoto, com a intensidade {@code strength}; nulos os apagam. Só o que mudou é redesenhado ou
     * enviado.
     */
    void show(@Nullable Glow local, @Nullable Point remote, double strength) {
        Glow.Look look = local == null ? null : streak.local(look(settings));
        if (!Objects.equals(local, shown) || !Objects.equals(look, lookShown)) {
            shown = local;
            lookShown = look;
            display.glow(local, look);
        }
        int level = remote == null ? 0 : Math.max(1, (int) Math.round(strength * 255));
        Point spot = level == 0 ? null : remote;
        if (level != remoteLevel || !Objects.equals(spot, remoteSpot)) {
            remoteLevel = level;
            remoteSpot = spot;
            remoteOffResends = level == 0 ? OFF_RESENDS : 0;
            send();
        }
    }

    /**
     * Pede ou dispensa o brilho de retorno calculado pelo computador remoto. Verdadeiro se ele o
     * acende.
     */
    boolean returnGlow(boolean on) {
        if (on) {
            remoteGlowsItself =
                    program.returnGlow(
                            side.get().opposite(),
                            streak.remote(remoteLook(settings)),
                            settings.get(SettingDefs.GLOW_DISTANCE));
        } else if (remoteGlowsItself) {
            remoteGlowsItself = false;
            program.returnGlow(side.get().opposite(), streak.remote(remoteLook(settings)), 0);
        }
        return remoteGlowsItself;
    }

    /** Apaga o brilho nos dois computadores. */
    void off() {
        show(null, null, 0);
        returnGlow(false);
    }

    /**
     * A cada verificação: apaga o brilho se ele não for {@code possible} ou estiver desligado, e
     * repete o do computador remoto, que vai sem confirmação e se apaga sozinho se deixar de
     * chegar.
     */
    void keep(boolean possible) {
        if (!possible || !settings.get(SettingDefs.GLOW)) {
            off();
        }
        if (remoteGlowsItself) {
            returnGlow(true); // aparência e distância novas chegam ao computador remoto
        }
        if (remoteLevel > 0 || remoteOffResends > 0) {
            if (remoteLevel == 0) {
                remoteOffResends--;
            }
            send();
        }
    }

    private void send() {
        program.glow(
                side.get().opposite(),
                streak.remote(remoteLook(settings)),
                entry.getAsInt(),
                remoteSpot != null ? remoteSpot : new Point(0, 0),
                remoteLevel);
    }

    /** Cor, concentração e espessura do brilho em vigor (RF-152). */
    private static Glow.Look look(Settings settings) {
        return new Glow.Look(
                settings.get(SettingDefs.GLOW_COLOR),
                settings.get(SettingDefs.GLOW_CONCENTRATION),
                settings.get(SettingDefs.GLOW_THICKNESS));
    }

    /** No computador remoto, a cor dele, se as cores não forem iguais (RF-152). */
    private static Glow.Look remoteLook(Settings settings) {
        Glow.Look look = look(settings);
        return settings.get(SettingDefs.GLOW_SAME_COLOR)
                ? look
                : new Glow.Look(
                        settings.get(SettingDefs.GLOW_REMOTE_COLOR),
                        look.concentration(),
                        look.thickness());
    }
}
