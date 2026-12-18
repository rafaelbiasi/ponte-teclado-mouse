package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Fontes de posição durante o controle do computador remoto (RF-52 a RF-54): dispositivos que
 * informam onde está o ponteiro, em vez de deslocamentos, como uma mesa digitalizadora ou uma
 * sessão de acesso remoto. Decide se cada uma acompanha o reposicionamento do ponteiro oculto e, se
 * não acompanhar, passa ao modo Proporcional. Usada pela thread de captura.
 */
final class PositionSource {
    private static final long MILLI = 1_000_000L;

    /** Deslocamento a aplicar como o de um mouse comum. */
    record Motion(int dx, int dy) {}

    private final LocalDesktop desktop;
    private final Settings settings;
    private final EventLog log;

    /** Se cada fonte acompanha o reposicionamento; sem registro, ainda não se sabe. */
    private final Map<Long, Boolean> follows = new HashMap<>();

    private boolean active;
    private long id;
    private @Nullable Point last;

    // Reposicionamento do ponteiro oculto em andamento.
    private @Nullable Point warpTarget;
    private boolean warpPending;
    private int warpEvents;
    private long warpTime;
    private boolean warpOdd;

    PositionSource(LocalDesktop desktop, Settings settings, EventLog log) {
        this.desktop = desktop;
        this.settings = settings;
        this.log = log;
    }

    /** Início do controle: {@code touch} é a posição informada pela fonte no momento da ida. */
    void start(Point touch) {
        active = false;
        last = touch;
    }

    /** Esquece o que se sabia das fontes, que podem ter mudado com a sessão. */
    void forget() {
        follows.clear();
    }

    /** Última posição considerada. */
    @Nullable Point last() {
        return last;
    }

    /** No modo Proporcional, a posição considerada é a limitada ao monitor de origem. */
    void moveTo(Point inside) {
        last = inside;
    }

    /**
     * Posição informada. Devolve o deslocamento a aplicar ou, se a fonte deve ser seguida no modo
     * Proporcional, nulo.
     */
    @Nullable Motion next(long source, Point p) {
        if (!active || source != id) {
            if (active) {
                last = p;
            }
            active = true;
            id = source;
            warpPending = false;
        }
        MotionMode mode = settings.get(SettingDefs.MOTION_MODE);
        Boolean known = follows.get(source);
        if (mode == MotionMode.PROPORTIONAL
                || mode == MotionMode.AUTO && Boolean.FALSE.equals(known)) {
            return null;
        }
        Point from = Objects.requireNonNull(last, "fonte sem início");
        if (warpPending) {
            Point warp = Objects.requireNonNull(warpTarget);
            double before = from.distance(warp);
            if (p.distance(warp) < before / 2 && p.distance(from) > before / 2) {
                // Salto até perto do novo lugar: a fonte acompanhou o reposicionamento.
                warpPending = false;
                follows.put(source, true);
                from = warp;
            } else if (++warpEvents >= 8
                    && desktop.nanoTime() - warpTime
                            > (Boolean.TRUE.equals(known) ? 2_000 : 600) * MILLI) {
                warpPending = false;
                if (mode == MotionMode.AUTO) {
                    follows.put(source, false);
                    log.info(Texts.get("position.proportional"));
                    return null;
                }
            }
        }
        Motion m = new Motion(p.x() - from.x(), p.y() - from.y());
        last = p;
        return m;
    }

    /**
     * Recoloca o ponteiro oculto no centro do monitor de origem, para que nunca falte espaço. Não
     * faz nada enquanto um reposicionamento anterior não for percebido.
     */
    void keepRoom(Point p, Box origin) {
        if (warpPending) {
            return;
        }
        Point c = origin.center();
        if (Math.abs(p.x() - c.x()) <= origin.w() / 4
                && Math.abs(p.y() - c.y()) <= origin.h() / 4) {
            return;
        }
        // Alterna um pixel para que o sistema sempre propague o reposicionamento à fonte.
        warpOdd = !warpOdd;
        warpTarget = new Point(c.x() + (warpOdd ? 1 : 0), c.y());
        warpPending = true;
        warpEvents = 0;
        warpTime = desktop.nanoTime();
        desktop.moveCursor(warpTarget);
    }

    /**
     * Ainda não se sabe se a fonte em uso acompanha o ponteiro. Encostada no limite da própria
     * tela, ela só consegue se mover no sentido da volta; retornar agora impediria o uso do
     * computador remoto (RF-54).
     */
    boolean evaluating() {
        return active
                && settings.get(SettingDefs.MOTION_MODE) == MotionMode.AUTO
                && !follows.containsKey(id);
    }

    /**
     * A fonte em uso não aceita reposicionamento: a volta deixa o ponteiro onde ela está (RF-53).
     */
    boolean refusesWarp() {
        return active && Boolean.FALSE.equals(follows.get(id));
    }
}
