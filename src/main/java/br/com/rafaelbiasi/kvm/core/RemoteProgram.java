package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.config.PointerSpeed;
import br.com.rafaelbiasi.kvm.config.Reach;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * O programa do computador remoto visto pelo controle (seção 4.18): as telas que ele informa, a
 * posição real do ponteiro e os pedidos de posicionamento. Perder o programa não é falha: o
 * controle continua com a posição estimada. Usado pela thread de captura, exceto {@link #info}.
 */
final class RemoteProgram {
    private static final long MILLI = 1_000_000L;

    private final Settings settings;
    private final EventLog log;

    private @Nullable RemoteChannel channel;
    private volatile @Nullable RemoteInfo info;
    private @Nullable Point realPosition;
    private boolean realAvailable;
    private long positionTime;
    private boolean placePending;
    private int placeId;
    private long placeTime;

    /** Fonte de posição no modo Proporcional: usa as regras da seção 4.17. */
    private boolean proportionalSource;

    RemoteProgram(Settings settings, EventLog log) {
        this.settings = settings;
        this.log = log;
    }

    /** Informações do programa; nulo sem ele. Qualquer thread. */
    @Nullable RemoteInfo info() {
        return info;
    }

    /** O programa responde. */
    boolean present() {
        return channel != null;
    }

    /**
     * O programa conectou ou mudou suas informações, ou, com {@code info} nulo, deixou de
     * responder. Falso se a notícia for de um canal que já não está em uso.
     */
    boolean changed(RemoteChannel ch, @Nullable RemoteInfo newInfo, long now, boolean capturing) {
        if (newInfo == null && ch != channel) {
            return false;
        }
        RemoteInfo before = info;
        channel = newInfo == null ? null : ch;
        info = newInfo;
        if (newInfo == null) {
            realPosition = null;
            realAvailable = false;
            placePending = false;
        } else if (before == null) {
            positionTime = now;
            if (capturing) {
                ch.controlActive(true);
            }
        }
        if (newInfo != null
                && newInfo.layout() == null
                && (before == null || before.layout() != null)) {
            log.warn(Texts.get("program.invalidScreens"));
        }
        return true;
    }

    /** Esquece o programa, ao fim da conexão com o adaptador. */
    void forget() {
        channel = null;
        info = null;
        realPosition = null;
        realAvailable = false;
        placePending = false;
    }

    /**
     * Telas em vigor: as informadas pelo computador remoto ou, sem o canal, as configuradas
     * (RF-124).
     */
    ScreenLayout layout() {
        RemoteInfo r = info;
        return r != null && r.layout() != null ? r.layout() : settings.get(SettingDefs.SCREENS);
    }

    boolean absoluteReachesAll() {
        RemoteInfo r = info;
        return r != null && r.layout() != null
                ? r.absoluteAll()
                : settings.get(SettingDefs.ABSOLUTE_REACH) == Reach.ALL;
    }

    boolean positionsAvailable() {
        RemoteInfo r = info;
        return r != null && r.positions() && r.layout() != null;
    }

    /**
     * Posição real do ponteiro (RF-127). Apenas corrige a estimativa: nenhuma posição transfere o
     * controle (RF-131). Falso se ela for ignorada: de outro canal ou anterior ao posicionamento
     * pedido.
     */
    boolean position(
            RemoteChannel ch,
            Point p,
            int placeEcho,
            boolean available,
            long now,
            RemotePointer pointer) {
        if (ch != channel || info == null) {
            return false;
        }
        positionTime = now;
        realAvailable = available;
        if (available && placePending && placeEcho != placeId && now - placeTime < positionWait()) {
            return false; // anterior ao posicionamento pedido
        }
        placePending = false;
        if (available) {
            realPosition = p;
            if (pointer.tracking()) {
                pointer.real(p);
            }
        }
        return true;
    }

    /**
     * Usa a posição real enquanto ela chega. Se deixar de chegar durante o controle, inclusive na
     * tela de bloqueio, volta às regras da seção 4.17 sem interromper o controle (RF-129).
     */
    void track(RemotePointer pointer, boolean capturing, long now) {
        RemoteInfo r = info;
        Point real = realPosition;
        boolean fresh = !capturing || now - positionTime <= positionWait();
        boolean wanted =
                r != null
                        && positionsAvailable()
                        && !r.locked()
                        && realAvailable
                        && real != null
                        && fresh
                        && !proportionalSource;
        if (wanted == pointer.tracking()) {
            return;
        }
        if (!wanted) {
            pointer.untrack();
            if (capturing) {
                log.info(Texts.get("program.realPositionLost"));
            }
        } else if (pointer.buttons() == 0 && r != null && real != null) { // wanted: os dois existem
            pointer.track(
                    r.pixelsPerUnit(),
                    settings.get(SettingDefs.CHANNEL_SPEED) == PointerSpeed.ONE_TO_ONE);
            pointer.real(real);
            if (capturing) {
                log.info(Texts.get("program.realPosition"));
            }
        }
    }

    /** Coloca o ponteiro pelo programa (RF-130). */
    void place(Point p, RemotePointer pointer, long now) {
        placeId = Objects.requireNonNull(channel, "sem o programa").place(p);
        placePending = true;
        placeTime = now;
        pointer.placed(p);
    }

    /** Há um posicionamento pedido ainda sem confirmação nem prazo vencido (RF-130). */
    boolean placePending() {
        return placePending;
    }

    /** O pedido de posicionamento não foi atendido a tempo: vale a posição informada. */
    void expirePlace(long now) {
        if (placePending && now - placeTime > positionWait()) {
            placePending = false;
        }
    }

    /** Início do controle do computador remoto: as posições passam a chegar com frequência. */
    void entering(long now) {
        proportionalSource = false;
        positionTime = now;
    }

    /** Há controle do computador remoto em uso (RF-120). */
    void controlActive(boolean on) {
        if (channel != null) {
            channel.controlActive(on);
        }
    }

    /** Chegada destacada no computador remoto; ver PortalStreak. */
    void arrival(Side facing, Point at, int rgb) {
        if (channel != null) {
            channel.arrival(facing, at, rgb);
        }
    }

    /** Brilho no computador remoto (RF-150); sem o programa, não há onde mostrá-lo. */
    void glow(Side facing, Glow.Look look, int entry, Point spot, int level) {
        if (channel != null) {
            channel.glow(facing, look, entry, spot, level);
        }
    }

    /**
     * Brilho da borda de retorno calculado pelo computador remoto (RF-152). Só com a posição real,
     * que garante as telas informadas por ele, as mesmas que valem aqui (RF-124).
     */
    boolean returnGlow(Side facing, Glow.Look look, int reach) {
        RemoteChannel ch = channel;
        return ch != null
                && (reach == 0 || positionsAvailable())
                && ch.returnGlow(facing, look, reach);
    }

    /** A fonte de posição passou ao modo Proporcional. Verdadeiro se isso for novidade. */
    boolean startProportional() {
        if (proportionalSource) {
            return false;
        }
        proportionalSource = true;
        return true;
    }

    private long positionWait() {
        return settings.get(SettingDefs.CHANNEL_POSITION_WAIT) * MILLI;
    }
}
