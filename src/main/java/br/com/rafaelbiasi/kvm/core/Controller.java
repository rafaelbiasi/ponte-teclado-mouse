package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.config.Extra;
import br.com.rafaelbiasi.kvm.config.JiggleTiming;
import br.com.rafaelbiasi.kvm.config.Reach;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.config.WheelDirection;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.*;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.random.RandomGenerator;
import org.jspecify.annotations.Nullable;

/**
 * Regras de travessia, retorno, sessão e falha. O teclado no computador remoto ({@link
 * RemoteKeyboard}), as travas ({@link LockSync}), o programa do computador remoto ({@link
 * RemoteProgram}), as fontes de posição ({@link PositionSource}) e os movimentos da calibração
 * ({@link CalibrationMoves}) ficam em partes próprias, usadas só por aqui.
 *
 * <p>Todos os métodos são chamados pela thread de captura, exceto os de consulta e {@link #fail},
 * que podem ser chamados de qualquer thread e nunca esperam por outra. Métodos {@code on...} que
 * devolvem boolean informam se o evento deve ser retido, isto é, não agir no computador local.
 */
public final class Controller {
    /**
     * Mensagens relativas na fila a partir das quais a velocidade do ponteiro é contida (RQ-03,
     * RF-103).
     */
    private static final int MAX_RELATIVE_BACKLOG = 16;

    /** Situação dos portais a restaurar depois de uma falha ou suspensão (RF-15). */
    private record Saved(boolean armed) {}

    private final LocalDesktop desktop;
    private final Settings settings;
    private final EventLog log;
    private final Object failureLock = new Object();
    private Consumer<String> failureHandler = reason -> {};

    private volatile ControlState state = ControlState.DISCONNECTED;
    private volatile boolean capturing;
    private volatile boolean failed;
    private volatile boolean armed;
    private volatile @Nullable Saved saved;

    /** O computador remoto; nulo sem adaptador. */
    private volatile @Nullable RemoteSink sink;

    private volatile List<Monitor> monitors = List.of();
    private volatile @Nullable Monitor origin;
    private final Hints hints = new Hints();

    /** O assistente de calibração está aberto: os portais não funcionam (RF-102). */
    private boolean calibrating;

    // Geometria em vigor; só muda com o controle local (RF-84).
    @SuppressWarnings("NullAway.Init") // feito no construtor, por buildGeometry
    private volatile RemotePointer pointer;

    private Side side;
    private PortalEdges portals;
    private @Nullable PointerKey pointerKey;
    private boolean geometryPending;

    /** Etapa da ida e da volta (RF-31 e RF-57). */
    private final Crossing crossing = new Crossing();

    /** Reposicionar espera a soltura dos botões (RF-104). */
    private boolean recenterPending;

    /**
     * O ponteiro fica no computador em que está (RF-166): com o controle local, os portais não
     * levam ao computador remoto; com o remoto, a borda de retorno não devolve o controle.
     */
    private volatile boolean locked;

    /** Movimento automático do ponteiro do computador remoto (RF-167 a RF-169). */
    private final Jiggler jiggler;

    /**
     * Movimentos do mouse tomados do Windows. Não é {@code capturing}: uma falha em outra thread
     * encerra a captura, mas só a thread de captura devolve os movimentos.
     */
    private boolean motionCaptured;

    private final RemoteKeyboard keyboard;
    private final LockSync locks;
    private final RemoteProgram program;
    private final CalibrationMoves calibration;
    private final PositionSource source;

    /** Botões e rodas durante o controle do computador remoto. */
    private final RemoteMouse mouse = new RemoteMouse();

    /** Teclas e botões retidos até a soltura: já não pertencem a nenhum dos computadores. */
    private final Drain drain = new Drain();

    private final LateMoves lateMoves = new LateMoves();

    /**
     * Mensagens guardadas até o computador remoto confirmar o posicionamento pedido pelo canal:
     * enviadas antes, agiriam a partir do ponto antigo (RF-130). Nulo se nada espera.
     */
    private @Nullable List<Report> held;

    /** Brilho na borda (RF-150): o mostrado no computador local e o pedido ao remoto. */
    private final GlowControl glow;

    private final PortalStreak streak = new PortalStreak();

    /** Sessão do Windows suspensa e sua volta (RF-67). */
    private final SessionWatch session = new SessionWatch();

    public Controller(LocalDesktop desktop, Settings settings, EventLog log) {
        this.desktop = desktop;
        this.settings = settings;
        this.log = log;
        keyboard = new RemoteKeyboard(settings, log, this::send);
        locks = new LockSync(desktop, settings);
        program = new RemoteProgram(settings, log);
        calibration = new CalibrationMoves();
        source = new PositionSource(desktop, settings, log);
        glow = new GlowControl(settings, program, streak, () -> side, this::entry);
        jiggler = new Jiggler(settings, RandomGenerator.getDefault());
        buildGeometry();
    }

    // ---------------------------------------------------------------- consultas (qualquer thread)

    public ControlState state() {
        return state;
    }

    public boolean capturing() {
        return capturing;
    }

    public boolean armed() {
        return armed && !session.suspended();
    }

    /** O ponteiro está travado no computador em que está (RF-166). */
    public boolean locked() {
        return locked;
    }

    /** O movimento automático está ligado (RF-169), mesmo que espere a conexão. */
    public boolean jiggling() {
        return jiggler.on();
    }

    /** Segundos até o próximo movimento automático; 0 se já for a hora (RF-169). */
    public long secondsToJiggle() {
        return jiggler.secondsLeft(desktop.nanoTime());
    }

    public List<Monitor> monitors() {
        return monitors;
    }

    public @Nullable Monitor origin() {
        return origin;
    }

    /** O monitor de origem, que existe desde a primeira ida ao computador remoto. */
    private Monitor originMonitor() {
        return Objects.requireNonNull(origin, "sem monitor de origem");
    }

    public RemotePointer pointer() {
        return pointer;
    }

    /** Orientação momentânea ao usuário; vazia se não houver. */
    public String hint() {
        return hints.text();
    }

    public boolean healthy() {
        RemoteSink s = sink;
        return s != null && s.healthy() && !failed;
    }

    /** Informações do programa do computador remoto; nulo sem ele. */
    public @Nullable RemoteInfo remoteInfo() {
        return program.info();
    }

    /** A calibração exige conexão saudável e controle local. */
    public boolean calibrationAllowed() {
        return state == ControlState.LOCAL && healthy();
    }

    // ---------------------------------------------------------------- conexão

    /** Estado neutro com o ponteiro no ponto de repouso, a confirmar ao conectar (RF-03). */
    public static List<Report> initialReports(Settings settings) {
        List<Report> out =
                new ArrayList<>(
                        List.of(
                                Report.Keyboard.NEUTRAL,
                                Report.Media.NEUTRAL,
                                new Report.Relative(0, 0, 0, 0, false)));
        out.addAll(newPointer(settings).neutral());
        return out;
    }

    private static RemotePointer newPointer(Settings s) {
        return new RemotePointer(
                s.get(SettingDefs.SCREENS),
                s.get(SettingDefs.SIDE),
                s.get(SettingDefs.ABSOLUTE_REACH) == Reach.ALL,
                s.get(SettingDefs.BUTTON_MODE));
    }

    public void attach(RemoteSink newSink) {
        leaveCapture();
        sink = null;
        buildGeometry();
        sink = newSink;
        keyboard.takeMediaUsed(); // o estado neutro inicial já soltou as teclas multimídia
        jiggler.interrupt(); // o ponteiro é outro
        Saved previous = saved;
        saved = null;
        failed = false;
        state = ControlState.LOCAL;
        armed = false;
        streak.stop();
        if (previous == null || previous.armed()) {
            arm(true); // RF-05 e RF-15
        }
        if (!newSink.healthy()) {
            failSelf(Texts.get("controller.lostAtOnce"));
        }
    }

    /**
     * Encerramento pedido pelo usuário (RF-07) ou, com {@code remember}, suspensão do computador
     * (RF-68).
     */
    public void detach(boolean remember) {
        Saved before = saved != null ? saved : sink != null ? new Saved(armed) : null;
        releaseControl();
        streak.stop();
        glow.off();
        jiggler.interrupt();
        sink = null;
        program.forget();
        saved = remember ? before : null;
        armed = false;
        failed = false;
        state = ControlState.DISCONNECTED;
        hints.clear();
    }

    /**
     * Devolve o controle imediatamente, sem esperar pelo adaptador (RF-74). Encerrar a conexão, o
     * que leva o computador remoto ao estado neutro, e chamar {@link #afterFailure} cabem a quem
     * trata a falha.
     */
    public void fail(String reason) {
        failed = true;
        if (capturing) {
            locked = false; // o controle volta ao computador local, sem a trava (RF-166)
        }
        capturing = false;
        desktop.showCursor();
        synchronized (failureLock) {
            if (state == ControlState.LOCAL || state == ControlState.REMOTE) {
                saved = new Saved(armed);
            }
            state = ControlState.FAILED;
            armed = false;
        }
        hints.clear();
        log.failure(reason);
    }

    /** Recebe as falhas percebidas pelas próprias regras, depois de devolvido o controle. */
    public void onFailure(Consumer<String> handler) {
        failureHandler = handler;
    }

    /**
     * Brilho na borda do computador local (RF-150). Chamado pela thread de captura, sem esperar.
     */
    public interface GlowDisplay {
        /** Mostra o brilho com a aparência indicada; nulo o apaga. */
        void glow(@Nullable Glow glow, Glow.@Nullable Look look);

        /**
         * Chegada destacada em {@code at}, junto à borda {@code side} da tela, na cor {@code rgb};
         * ver PortalStreak.
         */
        default void arrived(Side side, Box screen, Point at, int rgb) {}
    }

    public void onGlow(GlowDisplay display) {
        glow.display(display);
    }

    private void failSelf(String reason) {
        fail(reason);
        failureHandler.accept(reason);
    }

    /** Limpeza, na thread de captura, depois de uma falha. */
    public void afterFailure() {
        if (failed) {
            leaveCapture();
            streak.stop();
            glow.off();
            sink = null;
            program.forget();
            jiggler.interrupt();
            recenterPending = false;
            hints.drop(Hints.Kind.RECENTER);
            calibration.stopTour();
        }
    }

    // ---------------------------------------------------------------- comandos do usuário

    /** Arma ou desarma os portais. */
    public void arm(boolean on) {
        if (!on) {
            boolean was = armed;
            releaseControl();
            armed = false;
            streak.stop();
            glow.off();
            if (was) {
                log.info(Texts.get("controller.disarmed"));
            }
            return;
        }
        String missing =
                state == ControlState.REMOTE
                        ? Texts.get("controller.needsLocal")
                        : state != ControlState.LOCAL || !healthy()
                                ? Texts.get("controller.needsHealthy")
                                : null;
        if (missing != null) {
            log.warn(Texts.get("controller.notArmed", missing));
            return;
        }
        armed = true;
        crossing.notReady();
        log.info(Texts.get("controller.armed", side.label().toLowerCase(Texts.locale())));
    }

    /** Emergência e botão Liberar controle (RF-64 e RF-66). */
    public void release(String reason) {
        boolean wasCapturing = capturing;
        releaseControl();
        armed = false;
        locked = false; // RF-166
        streak.stop();
        if (!wasCapturing && healthy()) {
            send(neutral());
        }
        log.info(reason);
    }

    public void sendCtrlAltDel() {
        if (!healthy()) {
            log.warn(Texts.get("controller.cadNotSent"));
            return;
        }
        if (send(keyboard.ctrlAltDel())) {
            log.info(Texts.get("controller.cadSent"));
        }
    }

    /**
     * Leva o ponteiro remoto ao centro da tela principal assim que os botões forem soltos (RF-104).
     */
    public void recenter() {
        if (!healthy()) {
            log.warn(Texts.get("controller.notRecentered"));
            return;
        }
        if (pointer.buttons() != 0) {
            recenterPending = true;
            hints.show(Hints.Kind.RECENTER);
            return;
        }
        recenterPending = false;
        crossing.recentered();
        calibration.stopTour();
        hints.drop(Hints.Kind.RECENTER);
        hints.drop(Hints.Kind.TO_LOCAL); // a volta pendente se perdeu com o reposicionamento
        Point center = pointer.layout().primary().box().center();
        if (pointer.tracking()) {
            place(center);
            log.info(Texts.get("controller.recentered"));
        } else if (send(pointer.placeAt(center))) {
            log.info(Texts.get("controller.recentered"));
        }
    }

    /**
     * Trava o ponteiro no computador em que ele está, ou o destrava (RF-166). A emergência e o
     * Liberar controle sempre devolvem o controle e tiram a trava (seção 1.1).
     */
    public void toggleLock() {
        locked = !locked;
        if (!locked) {
            log.info(Texts.get("controller.unlocked"));
            return;
        }
        glow.off();
        if (crossing.returnPending()) {
            crossing.dropped();
            hints.drop(Hints.Kind.TO_LOCAL);
        }
        hints.drop(Hints.Kind.TO_REMOTE);
        log.info(
                Texts.get(
                        capturing ? "controller.lockedRemote" : "controller.lockedLocal",
                        settings.get(SettingDefs.HOTKEY_LOCK).label()));
    }

    /** Liga ou desliga o movimento automático (RF-169). */
    public void jiggle(boolean on) {
        if (on == jiggler.on()) {
            return;
        }
        if (!on) {
            jiggler.stop();
            log.info(Texts.get("controller.jiggleOff"));
            return;
        }
        jiggler.start(desktop.nanoTime());
        log.info(
                settings.get(SettingDefs.JIGGLE_TIMING) == JiggleTiming.FIXED
                        ? Texts.get(
                                "controller.jiggleOnFixed",
                                settings.get(SettingDefs.JIGGLE_INTERVAL))
                        : Texts.get(
                                "controller.jiggleOnRandom",
                                Math.min(
                                        settings.get(SettingDefs.JIGGLE_MIN),
                                        settings.get(SettingDefs.JIGGLE_MAX)),
                                Math.max(
                                        settings.get(SettingDefs.JIGGLE_MIN),
                                        settings.get(SettingDefs.JIGGLE_MAX))));
    }

    /**
     * Um passo do movimento automático, se for a hora e nada o impedir (RF-168): sem conexão
     * saudável, com a calibração, um posicionamento ou um reposicionamento em andamento, ou com
     * algo pressionado no computador remoto, ele espera. Não passa pelas regras do mouse: nunca
     * leva nem devolve o controle.
     */
    private void jiggleStep(long now) {
        RemoteSink s = sink;
        if (!jiggler.on()
                || s == null
                || !healthy()
                || calibrating
                || calibration.touring()
                || held != null
                || program.placePending()
                || recenterPending
                || capturing && !(keyboard.idle() && mouse.idle())
                || s.relativeBacklog() > MAX_RELATIVE_BACKLOG) {
            return;
        }
        Point step = jiggler.next(now);
        if (step != null) {
            Point before = pointer.position();
            send(pointer.move(step.x(), step.y()).reports());
            Point after = pointer.position();
            jiggler.sent(step, new Point(after.x() - before.x(), after.y() - before.y()));
        }
    }

    // ---------------------------------------------------------------- configurações e monitores

    public void settingsChanged() {
        jiggler.settingsChanged(desktop.nanoTime());
        if (capturing) {
            geometryPending = true;
            return;
        }
        Side oldSide = side;
        RemotePointer oldPointer = pointer;
        buildGeometry();
        if (oldSide != side) {
            crossing.notReady();
        }
        if (oldPointer != pointer && healthy() && !program.positionsAvailable()) {
            send(pointer.placeAt(pointer.position()));
        }
        if (pointer.tracking()) {
            pointer.untrack(); // a velocidade do ponteiro pode ter mudado
        }
        updateTracking();
        if (!settings.get(SettingDefs.GLOW)) {
            glow.off();
        }
    }

    private void buildGeometry() {
        geometryPending = false;
        side = settings.get(SettingDefs.SIDE);
        portals =
                PortalEdges.of(
                        monitors,
                        side,
                        settings.get(SettingDefs.PORTAL_SCOPE),
                        settings.get(SettingDefs.MONITORS),
                        settings.get(SettingDefs.CORNER));
        PointerKey key = pointerKey();
        if (sink == null || !key.equals(pointerKey)) {
            pointerKey = key;
            pointer = newPointer();
        }
    }

    /** O que define o ponteiro do computador remoto: se mudar, ele é refeito. */
    private record PointerKey(
            String layout, Side side, boolean absoluteReachesAll, ButtonMode buttons) {}

    private PointerKey pointerKey() {
        return new PointerKey(
                program.layout().format(),
                side,
                program.absoluteReachesAll(),
                settings.get(SettingDefs.BUTTON_MODE));
    }

    private RemotePointer newPointer() {
        return new RemotePointer(
                program.layout(),
                side,
                program.absoluteReachesAll(),
                settings.get(SettingDefs.BUTTON_MODE));
    }

    // ---------------------------------------------------------------- programa do computador
    // remoto

    /**
     * O programa do computador remoto conectou ou mudou suas informações, ou, com {@code info}
     * nulo, deixou de responder. Perder o canal não é falha: o controle continua, com a posição
     * estimada.
     */
    public void channelChanged(RemoteChannel ch, @Nullable RemoteInfo info) {
        if (program.changed(ch, info, desktop.nanoTime(), capturing)) {
            applyRemoteGeometry();
            updateTracking();
        }
        releaseHeldIfPlaced();
    }

    /**
     * Telas mudaram no computador remoto: tudo é atualizado, mesmo durante o controle dele (RF-124
     * e RF-126).
     */
    private void applyRemoteGeometry() {
        PointerKey key = pointerKey();
        if (sink == null || key.equals(pointerKey)) {
            return;
        }
        RemotePointer old = pointer;
        pointerKey = key;
        pointer = newPointer();
        if (capturing) {
            pointer.continueFrom(old);
            log.info(Texts.get("controller.remoteScreensChanged"));
        } else if (healthy() && !program.positionsAvailable()) {
            send(pointer.placeAt(pointer.position()));
        }
    }

    /** Posição real do ponteiro, informada pelo programa do computador remoto (RF-127). */
    public void remotePosition(RemoteChannel ch, Point p, int placeEcho, boolean available) {
        if (program.position(ch, p, placeEcho, available, desktop.nanoTime(), pointer)) {
            updateTracking();
        }
        releaseHeldIfPlaced();
    }

    private void updateTracking() {
        program.track(pointer, capturing, desktop.nanoTime());
    }

    private void place(Point p) {
        program.place(p, pointer, desktop.nanoTime());
        if (held == null) {
            held = new ArrayList<>();
        }
    }

    /** O posicionamento foi confirmado, ou o prazo venceu: o que esperava segue, na ordem. */
    private void releaseHeldIfPlaced() {
        if (held != null && !program.placePending()) {
            releaseHeld();
        }
    }

    private void releaseHeld() {
        List<Report> h = held;
        held = null;
        if (h != null && !failed) {
            send(h);
        }
    }

    /** Monitores identificados novamente (RF-72). */
    public void monitorsChanged(List<Monitor> found) {
        if (found.equals(monitors)) {
            return;
        }
        boolean first = monitors.isEmpty();
        boolean bySession = session.explainsMonitorChange(desktop.nanoTime());
        monitors = List.copyOf(found);
        if (!first) {
            boolean wasArmed = armed;
            releaseControl();
            if (!bySession && settings.get(SettingDefs.DISARM_ON_MONITORS)) {
                armed = false;
                streak.stop();
            }
            log.info(
                    Texts.get(
                            wasArmed && !armed
                                    ? "controller.monitorsChangedDisarmed"
                                    : "controller.monitorsChanged"));
        }
        crossing.notReady();
        buildGeometry();
        monitors.forEach(m -> log.info(Texts.get("controller.monitor", m)));
    }

    // ---------------------------------------------------------------- sessão

    /** Bloqueio, troca de usuário ou início e fim de acesso remoto (RF-67). */
    public void sessionEvent(String description) {
        session.suspend(desktop.nanoTime());
        log.info(Texts.get("controller.session", description));
        releaseControl();
        streak.stop();
        glow.off();
        drain.forget(); // vale o que o sistema informa (RF-69)
    }

    private void resumeSession() {
        session.resume(desktop.nanoTime());
        crossing.notReady();
        source.forget();
        drain.forget(); // vale o que o sistema informa (RF-69)
        if (!settings.get(SettingDefs.RESTORE_ON_SESSION)) {
            armed = false;
        }
        log.info(
                Texts.get(
                        armed ? "controller.sessionBackArmed" : "controller.sessionBackDisarmed"));
    }

    /** Chamado periodicamente. */
    public void tick() {
        long now = desktop.nanoTime();
        followLocks();
        if (capturing) {
            String problem = desktop.captureProblem();
            if (!desktop.sessionAvailable()) {
                sessionEvent(Texts.get("controller.desktopUnavailable"));
            } else if (problem != null) {
                releaseControl();
                log.warn(problem);
            }
        } else if (session.settled(now) && desktop.sessionAvailable()) {
            resumeSession();
        }
        drain.expire(now);
        keepGlow();
        program.expirePlace(now);
        releaseHeldIfPlaced();
        updateTracking();
        if (calibration.tourDue(now)) {
            if (calibrationAllowed()) {
                send(pointer.placeAt(calibration.nextStop(now)));
            } else {
                calibration.stopTour();
            }
        }
        jiggleStep(now);
    }

    // ---------------------------------------------------------------- ida

    /** Movimento do ponteiro local, antes de acontecer; o destino pode estar fora das telas. */
    public boolean onMouseMove(int x, int y) {
        if (capturing || lateMoves.late(new Point(x, y), desktop::cursor, desktop.nanoTime())) {
            return true;
        }
        if (!armed || locked || session.suspended() || calibrating || state != ControlState.LOCAL) {
            glow.off();
            return false;
        }
        Point from = desktop.cursor();
        Monitor m = monitorAt(from);
        if (m == null) {
            glow.off();
            return false;
        }
        int distance = m.box().distanceToEdge(side, from.x(), from.y());
        int depth = side.horizontal() ? m.box().w() : m.box().h();
        if (distance >= Math.min(settings.get(SettingDefs.READY_DISTANCE), depth / 2)) {
            crossing.ready();
            hints.drop(Hints.Kind.TO_REMOTE);
        }
        glowToward(m, x, y);
        Point touch = crossing.portalReady() ? portals.crossing(m, from, x, y) : null;
        if (touch == null) {
            return false;
        }
        if (!nothingPressed()) {
            if (hints.show(Hints.Kind.TO_REMOTE)) {
                log.info(Hints.Kind.TO_REMOTE.text());
            }
            return false;
        }
        return enterRemote(m, from, touch, beyond(arrival(m, touch), m, from, x, y));
    }

    /**
     * Continua no computador remoto o que o movimento passou da borda, na proporção de 1 pixel por
     * pixel, a partir do ponto de chegada.
     */
    private Point beyond(Point arrival, Monitor m, Point from, int x, int y) {
        int advance = side.along(x - from.x(), y - from.y());
        int carry = advance - m.box().distanceToEdge(side, from.x(), from.y()) - 1;
        if (carry <= 0) {
            return arrival;
        }
        int sideways = side.horizontal() ? y - from.y() : x - from.x();
        int across = (int) Math.round(sideways * (double) carry / advance);
        int dx = side.horizontal() ? side.dx * carry : across;
        int dy = side.horizontal() ? across : side.dy * carry;
        return pointer.layout().walk(arrival, dx, dy, null).end();
    }

    /**
     * Chegada ao computador remoto pelo ponto {@code touch} do portal: a posição proporcional no
     * monitor de saída, levada à extensão das telas de chegada, a mesma referência da volta (RF-34,
     * RF-59 e RF-155).
     */
    private Point arrival(Monitor m, Point touch) {
        return pointer.layout().entryEdge(side, m.box().fraction(side, touch), entry());
    }

    /** Telas de chegada em vigor, nas telas atuais do computador remoto (RF-155). */
    private int entry() {
        return pointer.layout().entry(settings.get(SettingDefs.ENTRY_SCREENS));
    }

    /** {@code touch} é a posição informada pela fonte no momento da ida. */
    private boolean enterRemote(Monitor monitor, Point cursor, Point touch, Point destination) {
        program.entering(desktop.nanoTime());
        updateTracking();
        boolean viaChannel = pointer.tracking();
        List<Report> out = neutral();
        if (out.getLast() instanceof Report.Absolute) {
            out.removeLast(); // o posicionamento a seguir também solta os botões
        }
        if (!viaChannel) {
            out.addAll(pointer.placeAt(destination));
        }
        out.addAll(matchLocks());
        if (!send(out)) {
            return false;
        }
        if (viaChannel && !destination.equals(pointer.position())) {
            place(destination);
        }
        RemoteSink s = sink;
        if (s != null) {
            s.takeMotionTimes(); // a medida vale para cada período no computador remoto (RF-133)
        }
        origin = monitor;
        crossing.entering();
        jiggler.activity(desktop.nanoTime()); // o usuário passou a usar o computador remoto
        mouse.resetWheels();
        source.start(touch);
        glow.off();
        hints.clear();
        calibration.stopTour();
        synchronized (failureLock) {
            if (failed) {
                crossing.left(); // a captura nem começou
                return false;
            }
            state = ControlState.REMOTE;
        }
        capturing = true;
        motionCaptured = true;
        program.controlActive(true);
        desktop.captureMotion(true);
        desktop.hideCursor();
        int along = side.horizontal() ? touch.y() : touch.x();
        desktop.moveCursor(
                monitor.box().nearEdge(side, settings.get(SettingDefs.RETURN_INSET), along));
        if (failed) {
            // Houve uma falha em outra thread durante a ida: prevalece a devolução.
            leaveCapture();
            return false;
        }
        streak.entered(desktop.nanoTime(), true);
        log.info(
                Texts.get(
                        "controller.toRemote",
                        monitor.name(),
                        at(touch),
                        at(pointer.position()))); // RF-153
        return true;
    }

    // ---------------------------------------------------------------- Num, Caps e Scroll Lock
    // (RF-107)

    private List<Report> matchLocks() {
        return locks.match(sink);
    }

    private void followLocks() {
        if (capturing) {
            locks.follow(sink);
        }
    }

    // ---------------------------------------------------------------- volta

    /** {@code carry}: quanto o movimento passou da borda de retorno, a continuar no local. */
    private void returnLocal(int carry) {
        Point target = returnPoint(carry);
        if (source.refusesWarp()) {
            target = source.last(); // a fonte não aceita reposicionamento (RF-53)
        }
        Point exit = pointer.position();
        boolean real = pointer.tracking();
        handBack(target);
        Monitor m = target == null ? null : monitorAt(target);
        streakReturned(exit, m, target);
        log.info(
                m == null || target == null
                        ? Texts.get("controller.toLocal")
                        : Texts.get(
                                "controller.toLocalMonitor",
                                m.name(),
                                Texts.get("controller.reason.edge"),
                                at(exit),
                                Texts.get(
                                        real
                                                ? "controller.position.real"
                                                : "controller.position.estimated"),
                                at(target))); // RF-153
    }

    /**
     * Volta contada pelo PortalStreak. É só um enfeite: um erro nele o desliga, sem chegar à
     * captura, que nunca pode falhar por isso (seção 1.1).
     */
    private void streakReturned(Point exit, @Nullable Monitor m, @Nullable Point target) {
        try {
            if (streak.returned(desktop.nanoTime(), true)) {
                // O texto sai do computador remoto por onde o ponteiro saiu e chega ao local.
                program.arrival(side.opposite(), exit, PortalStreak.REMOTE_RGB);
                if (m != null && target != null) {
                    glow.arrived(side, m.box(), target, PortalStreak.LOCAL_RGB);
                }
            }
        } catch (RuntimeException e) {
            streak.stop();
        }
    }

    /** Ponto no registro, igual em todos os idiomas. */
    private static String at(Point p) {
        return "(" + p.x() + ", " + p.y() + ")";
    }

    /** Devolve o controle sem condições: emergência, liberação ou interrupção. */
    private void releaseControl() {
        recenterPending = false;
        hints.drop(Hints.Kind.RECENTER);
        calibration.stopTour();
        if (capturing) {
            handBack(returnPoint(0));
            log.info(Texts.get("controller.handedBack"));
        }
    }

    private void handBack(@Nullable Point target) {
        List<Report> release = neutral();
        followLocks();
        leaveCapture();
        if (target != null) {
            lateMoves.handedBack(desktop.cursor(), target, desktop.nanoTime());
            desktop.moveCursor(target);
        }
        send(release);
        logMotionTimes();
        if (geometryPending) {
            settingsChanged();
        }
    }

    /** Fluidez do período no computador remoto, para conferir o CA-46 (RF-133). */
    private void logMotionTimes() {
        RemoteSink s = sink;
        MotionTimes.Summary m = s == null ? null : s.takeMotionTimes();
        if (m != null) {
            log.info(
                    Texts.get(
                            program.present()
                                    ? "controller.motionTimesWithProgram"
                                    : "controller.motionTimes",
                            m.count(),
                            m.p99Millis(),
                            m.maxMillis()));
        }
    }

    /**
     * Chegada ao monitor principal, qualquer que seja a tela de saída do computador remoto ou o
     * monitor de origem, na posição proporcional do ponteiro ao longo da extensão das telas de
     * chegada, a mesma referência da ida (RF-59 e RF-155). Fica a 12 pixels da borda, ou mais
     * adiante, com o que o movimento passou da borda de retorno ({@code carry}).
     */
    private @Nullable Point returnPoint(int carry) {
        // No Windows, o monitor principal é o que contém a origem das coordenadas.
        Monitor primary = monitorAt(new Point(0, 0));
        if (primary == null) {
            return null;
        }
        double fraction = pointer.layout().entryFraction(side, pointer.position(), entry());
        Box box = primary.box();
        int depth = side.horizontal() ? box.w() : box.h();
        int inset = Math.min(Math.max(settings.get(SettingDefs.RETURN_INSET), carry), depth - 1);
        return box.atFraction(side, inset, fraction);
    }

    /**
     * O que o usuário ainda segura fica retido até a soltura, para não agir no computador local.
     */
    private void leaveCapture() {
        releaseHeld(); // antes da soltura, que precisa chegar por último
        capturing = false;
        glow.off();
        if (!motionCaptured) {
            return;
        }
        motionCaptured = false;
        if (locked) {
            // Travado no computador remoto, só uma emergência, liberação, falha ou mudança de
            // sessão devolve o controle; a trava não passa ao computador local (RF-166).
            locked = false;
            log.info(Texts.get("controller.unlocked"));
        }
        desktop.showCursor();
        desktop.captureMotion(false);
        program.controlActive(false);
        drain.hold(keyboard.clear(), mouse.release(), desktop.nanoTime());
        crossing.left();
        hints.clear();
        synchronized (failureLock) {
            if (state == ControlState.REMOTE) {
                state = ControlState.LOCAL;
            }
        }
    }

    private List<Report> neutral() {
        List<Report> out = new ArrayList<>();
        out.add(Report.Keyboard.NEUTRAL);
        if (keyboard.takeMediaUsed()) {
            out.add(Report.Media.NEUTRAL);
        }
        out.addAll(pointer.neutral());
        return out;
    }

    private boolean nothingPressed() {
        return drain.empty()
                && (capturing ? keyboard.idle() && mouse.idle() : !desktop.anythingPressed());
    }

    private void afterRelease() {
        if (pointer.buttons() == 0) {
            updateTracking(); // a posição real só volta a ser usada sem botões pressionados
        }
        if (!capturing) {
            return;
        }
        if (recenterPending && pointer.buttons() == 0) {
            recenter();
        }
        if (crossing.returnPending() && nothingPressed()) {
            returnLocal(0);
        }
    }

    // ---------------------------------------------------------------- mouse no computador remoto

    /** Deslocamento de um mouse comum, em unidades do dispositivo. */
    public void onMotion(int dx, int dy) {
        if (!capturing) {
            return;
        }
        // Mesmo um movimento descartado pela fila é uso: o automático para na hora (RF-168).
        jiggler.activity(desktop.nanoTime());
        RemoteSink s = sink;
        if (pointer.movesRelatively()
                && (s == null || s.relativeBacklog() > MAX_RELATIVE_BACKLOG)) {
            return;
        }
        double sensitivity = settings.get(SettingDefs.SENSITIVITY);
        Point step = crossing.scaled(dx, dy, sensitivity);
        if (step == null) {
            return;
        }
        RemotePointer.Move move = pointer.move(step.x(), step.y());
        if (!send(move.reports())) {
            return;
        }
        glowBack();
        boolean ready = awayFromReturnEdge();
        boolean atEdge = pointer.layout().distanceToReturnEdge(side, pointer.position()) == 0;
        int pushed = crossing.push(atEdge && ready, move.pushedBack());
        int extra = pointer.needsExtraPush() ? settings.get(SettingDefs.EXTRA_PUSH) : 0;
        // Travado, a borda de retorno não devolve o controle (RF-166).
        boolean back = ready && !locked && move.pushedBack() > 0 && pushed > extra;
        // O primeiro pixel além da borda é o da borda local; o resto continua no local.
        returnAtEdge(back && !source.evaluating(), atEdge, pushed - extra - 1);
    }

    private void returnAtEdge(boolean back, boolean atEdge, int carry) {
        if (back && nothingPressed()) {
            returnLocal(carry);
        } else if (back && !crossing.returnPending()) {
            crossing.pending();
            if (hints.show(Hints.Kind.TO_LOCAL)) {
                log.info(Hints.Kind.TO_LOCAL.text());
            }
        } else if (crossing.returnPending() && !atEdge) {
            crossing.dropped();
            hints.drop(Hints.Kind.TO_LOCAL);
        }
    }

    /** Posição informada por uma fonte de posição, em pixels locais (RF-52). */
    public void onPosition(long id, int x, int y) {
        if (!capturing) {
            return;
        }
        jiggler.activity(desktop.nanoTime()); // também no modo proporcional (RF-168)
        Point p = new Point(x, y);
        PositionSource.Motion m = source.next(id, p);
        if (m == null) {
            followSource(p);
            return;
        }
        onMotion(m.dx(), m.dy());
        if (capturing) {
            source.keepRoom(p, originMonitor().box());
        }
    }

    /** Modo Proporcional: a área do monitor de origem representa o conjunto das telas (RF-53). */
    private void followSource(Point p) {
        if (program.startProportional()) {
            updateTracking();
        }
        Box from = originMonitor().box();
        Box to = pointer.layout().bounds();
        Point inside = from.clamp(p.x(), p.y());
        source.moveTo(inside);
        RemoteSink s = sink;
        if (pointer.movesRelatively()
                && (s == null || s.relativeBacklog() > MAX_RELATIVE_BACKLOG)) {
            return;
        }
        Point target =
                new Point(
                        to.x()
                                + (int)
                                        Math.round(
                                                (inside.x() - from.x())
                                                        * (to.w() - 1.0)
                                                        / (from.w() - 1)),
                        to.y()
                                + (int)
                                        Math.round(
                                                (inside.y() - from.y())
                                                        * (to.h() - 1.0)
                                                        / (from.h() - 1)));
        if (!send(pointer.goTo(target))) {
            return;
        }
        glowBack();
        boolean ready = awayFromReturnEdge();
        boolean atEdge = pointer.layout().distanceToReturnEdge(side, pointer.position()) == 0;
        returnAtEdge(atEdge && ready && !locked, atEdge, 0);
    }

    /**
     * A borda de retorno só devolve o controle depois de o ponteiro remoto se afastar dela desde a
     * ida, pelo afastamento do RF-31, limitado à metade da extensão das telas (RF-57).
     */
    private boolean awayFromReturnEdge() {
        if (crossing.stage() == Crossing.Stage.REMOTE_ARRIVED) {
            Box all = pointer.layout().bounds();
            int depth = side.horizontal() ? all.w() : all.h();
            int distance = pointer.layout().distanceToReturnEdge(side, pointer.position());
            if (distance >= Math.min(settings.get(SettingDefs.READY_DISTANCE), depth / 2)) {
                crossing.away();
            }
        }
        return crossing.returnEdgeWorks();
    }

    /** Botões: 1 esquerdo, 2 direito, 4 central, 8 lateral voltar, 16 lateral avançar. */
    public boolean onButton(int mask, boolean down) {
        if (drain.button(mask) && !down) {
            afterRelease();
            return true;
        }
        if (!capturing) {
            return false;
        }
        jiggler.activity(desktop.nanoTime());
        if (!mouse.button(mask, down)) {
            return true;
        }
        if (mask <= 4) {
            send(pointer.button(mask, down));
        } else {
            keyboard.sideButton(mask, down);
        }
        if (!down) {
            afterRelease();
        }
        return true;
    }

    /** Roda vertical; 120 equivale a um passo físico. */
    public boolean onWheel(int delta) {
        if (!capturing) {
            return false;
        }
        jiggler.activity(desktop.nanoTime());
        int steps = mouse.wheel(delta * settings.get(SettingDefs.WHEEL_STEPS));
        if (steps != 0) {
            boolean inverted = settings.get(SettingDefs.WHEEL_DIRECTION) == WheelDirection.INVERTED;
            send(List.of(pointer.wheel(inverted ? -steps : steps)));
        }
        return true;
    }

    /** Roda horizontal, convertida em Shift + roda vertical; positivo rola para a direita. */
    public boolean onHorizontalWheel(int delta) {
        if (!capturing) {
            return false;
        }
        jiggler.activity(desktop.nanoTime());
        if (settings.get(SettingDefs.HORIZONTAL_WHEEL) == Extra.IGNORE) {
            return true;
        }
        int steps = mouse.horizontal(delta);
        if (steps != 0) {
            Report.Keyboard current = keyboard.current();
            send(
                    List.of(
                            new Report.Keyboard(current.modifiers() | 0x02, current.keys()),
                            pointer.wheel(-steps),
                            current));
        }
        return true;
    }

    // ---------------------------------------------------------------- teclado

    public boolean onKey(KeyInput e) {
        if (e.synthetic()) {
            return capturing;
        }
        if (e.vk() == KeyInput.VK_PACKET) {
            boolean swallow = capturing;
            if (swallow && e.down()) {
                keyboard.type(desktop.strokesFor((char) e.scan()));
            }
            return swallow;
        }
        int id = e.id();
        switch (drain.key(id, e.down(), desktop.nanoTime())) {
            case RELEASED -> {
                afterRelease();
                return true;
            }
            case REPEATED -> {
                return true;
            }
            case FREE -> {}
        }
        if (e.down() && !keyboard.holds(id) && hotkey(e)) {
            drain.holdKey(id, desktop.nanoTime());
            return true;
        }
        if (!capturing) {
            return false;
        }
        jiggler.activity(desktop.nanoTime());
        return e.down() ? keyboard.press(e, id) : keyUp(e, id);
    }

    private boolean hotkey(KeyInput e) {
        Hotkey emergency = settings.get(SettingDefs.HOTKEY_EMERGENCY);
        Hotkey lock = settings.get(SettingDefs.HOTKEY_LOCK);
        Hotkey ctrlAltDel = settings.get(SettingDefs.HOTKEY_CAD);
        Hotkey recenter = settings.get(SettingDefs.HOTKEY_RECENTER);
        int vk = e.vk();
        if (vk != emergency.vk()
                && vk != lock.vk()
                && vk != ctrlAltDel.vk()
                && vk != recenter.vk()) {
            return false;
        }
        Hotkey pressed =
                new Hotkey(
                        capturing ? Hotkey.fromHid(keyboard.modifiers()) : desktop.modifiersDown(),
                        vk);
        Runnable action =
                pressed.equals(lock)
                        ? this::toggleLock
                        : pressed.equals(ctrlAltDel)
                                ? this::sendCtrlAltDel
                                : pressed.equals(recenter) ? this::recenter : null;
        if (action != null) {
            if (!capturing) {
                desktop.maskModifiers();
            }
            action.run();
            return true;
        }
        // A emergência vale mesmo com outras teclas e modificadoras pressionadas.
        if (capturing
                && vk == emergency.vk()
                && (pressed.modifiers() & emergency.modifiers()) == emergency.modifiers()) {
            release(Texts.get("controller.emergency"));
            return true;
        }
        return false;
    }

    private boolean keyUp(KeyInput e, int id) {
        if (!keyboard.release(id)) {
            return keyboard.retainsUnheldRelease(e);
        }
        afterRelease();
        return true;
    }

    // ---------------------------------------------------------------- calibração (RF-102)

    /**
     * O assistente de calibração abriu. Os portais continuam armados, mas não funcionam enquanto
     * ele estiver aberto, para que o ponteiro local não leve o controle durante os ajustes.
     */
    public void startCalibration() {
        calibrating = true;
        glow.off();
    }

    /**
     * O assistente fechou. Concluído, percorre as telas para conferência; senão, devolve o ponteiro
     * remoto a um ponto conhecido.
     */
    public void endCalibration(boolean finished) {
        calibrating = false;
        if (!calibrationAllowed()) {
            return;
        }
        if (finished) {
            calibration.startTour(pointer.layout(), desktop.nanoTime());
            log.info(Texts.get("controller.tourStarted"));
        } else {
            send(pointer.placeAt(pointer.layout().restPoint(side)));
        }
    }

    /** Leva o ponteiro à borda inicial da tela e o desloca em direção à oposta (RF-102). */
    public void calibrationStep(Calibration c, int units) {
        if (!calibrationAllowed()) {
            log.warn(Texts.get("controller.calibrationNotAllowed"));
            return;
        }
        calibration.stopTour();
        send(CalibrationMoves.step(c, side, units));
    }

    // ---------------------------------------------------------------- brilho na borda (RF-150)

    /**
     * Com o controle local, o ponteiro indo para {@code (x, y)}: brilho no portal do monitor e, no
     * computador remoto, no ponto de chegada. Só com o portal pronto e dentro de um trecho de
     * portal, onde a travessia de fato aconteceria (RF-31 e RF-32).
     */
    private void glowToward(Monitor from, int x, int y) {
        Monitor m = monitorAt(new Point(x, y));
        Point p = m != null ? new Point(x, y) : from.box().clamp(x, y);
        if (m == null) {
            m = from;
        }
        int along = side.horizontal() ? p.y() : p.x();
        double strength =
                crossing.portalReady() && portals.contains(m, along)
                        ? glow.strength(m.box().distanceToEdge(side, p.x(), p.y()))
                        : 0;
        if (strength == 0) {
            glow.off();
            return;
        }
        Point touch = m.box().nearEdge(side, 0, along);
        glow.show(new Glow(side, portals.strips(m), along, strength), arrival(m, touch), strength);
    }

    /**
     * Com o controle remoto: brilho na borda de retorno do computador remoto, onde está o ponteiro,
     * e no monitor principal local, onde ele vai reaparecer (RF-59). Só depois de o ponteiro se
     * afastar da borda de retorno, quando ela passa a funcionar (RF-57).
     */
    private void glowBack() {
        Point p = pointer.position();
        int distance = pointer.layout().distanceToReturnEdge(side, p);
        Monitor primary = monitorAt(new Point(0, 0));
        Point target = returnPoint(0);
        boolean ready =
                awayFromReturnEdge() && !locked && target != null && settings.get(SettingDefs.GLOW);
        // O computador remoto, quando sabe, acende o próprio brilho: o ponto não ocupa o canal a
        // cada movimento (RF-152 e CA-46).
        boolean itself = glow.returnGlow(ready);
        double strength = ready ? glow.strength(distance) : 0;
        if (strength == 0 || target == null || primary == null) { // sem o ponto, ready é falso
            glow.show(null, null, 0);
            return;
        }
        int along = side.horizontal() ? target.y() : target.x();
        glow.show(
                new Glow(side, List.of(Glow.Strip.of(primary.box(), side)), along, strength),
                itself ? null : p,
                strength);
    }

    /** A cada verificação: o brilho só cabe com a captura ou com os portais prontos para uso. */
    private void keepGlow() {
        glow.keep(
                !locked
                        && (capturing
                                || armed
                                        && !session.suspended()
                                        && !calibrating
                                        && state == ControlState.LOCAL
                                        && !failed));
    }

    // ---------------------------------------------------------------- apoio

    private @Nullable Monitor monitorAt(Point p) {
        for (Monitor m : monitors) {
            if (m.box().contains(p.x(), p.y())) {
                return m;
            }
        }
        return null;
    }

    private boolean send(List<? extends Report> reports) {
        if (reports.isEmpty()) {
            return true;
        }
        RemoteSink s = sink;
        if (held != null && s != null && !failed) {
            held.addAll(reports);
            return true;
        }
        if (s != null && !failed && s.send(reports)) {
            return true;
        }
        if (capturing) {
            failSelf(Texts.get("controller.noMoreCommands"));
        }
        return false;
    }
}
