package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.EventLog;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.*;
import java.util.function.Consumer;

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
    private static final long MILLI = 1_000_000L;

    /** Maior intervalo entre repetições de uma tecla mantida; acima disso, é um novo toque. */
    private static final long REPEAT_LIMIT = 1_100 * MILLI;

    private static final long DRAIN_LIMIT = 10_000 * MILLI;

    /**
     * Mensagens relativas na fila a partir das quais a velocidade do ponteiro é contida (RQ-03,
     * RF-103).
     */
    private static final int MAX_RELATIVE_BACKLOG = 16;

    /**
     * Vezes que o pedido de apagar o brilho é repetido no computador remoto, pois vai sem
     * confirmação (RF-150).
     */
    private static final int GLOW_OFF_RESENDS = 3;

    private static final long SESSION_SETTLE = 700 * MILLI;
    private static final long SESSION_MONITOR_GRACE = 5_000 * MILLI;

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
    private volatile boolean suspended;
    private volatile Saved saved;
    private volatile RemoteSink sink;
    private volatile List<Monitor> monitors = List.of();
    private volatile Monitor origin;
    private volatile String hint = "";

    /** O assistente de calibração está aberto: os portais não funcionam (RF-102). */
    private boolean calibrating;

    // Geometria em vigor; só muda com o controle local (RF-84).
    private volatile RemotePointer pointer;
    private Side side;
    private PortalEdges portals;
    private String pointerKey = "";
    private boolean geometryPending;

    // Travessia e retorno.
    private boolean portalReady;
    private boolean returnPending;
    private boolean togglePending;
    private boolean recenterPending;
    private boolean releaseHintShown;
    private boolean motionCaptured;
    private int pushed;
    private Point lastLocal;
    private double restX;
    private double restY;

    private final RemoteKeyboard keyboard;
    private final LockSync locks;
    private final RemoteProgram program;
    private final CalibrationMoves calibration;
    private final PositionSource source;

    // Botões e rodas durante o controle do computador remoto.
    private int physicalButtons;
    private int wheelRest;
    private int horizontalRest;

    // Teclas e botões retidos até a soltura: já não pertencem a nenhum dos computadores.
    private final Map<Integer, Long> drainKeys = new HashMap<>();
    private int drainButtons;

    private final LateMoves lateMoves = new LateMoves();

    /**
     * Mensagens guardadas até o computador remoto confirmar o posicionamento pedido pelo canal:
     * enviadas antes, agiriam a partir do ponto antigo (RF-130). Nulo se nada espera.
     */
    private List<Report> held;

    /**
     * Desde a ida, o ponteiro remoto já se afastou da borda de retorno: só então ela devolve o
     * controle (RF-57), como o afastamento do RF-31 na ida.
     */
    private boolean leftReturnEdge;

    // Brilho na borda (RF-150): o mostrado no computador local e o pedido ao remoto.
    private GlowDisplay glowDisplay = (g, look) -> {};
    private Glow glowShown;
    private Glow.Look lookShown;
    private Point remoteSpot;
    private int remoteLevel;
    private int remoteOffResends;

    /** O computador remoto acende o próprio brilho da borda de retorno (RF-152). */
    private boolean remoteGlowsItself;

    private final PortalStreak streak = new PortalStreak();

    private long sessionEventTime;
    private boolean sessionEverResumed;
    private long sessionResumeTime;

    public Controller(LocalDesktop desktop, Settings settings, EventLog log) {
        this.desktop = desktop;
        this.settings = settings;
        this.log = log;
        keyboard = new RemoteKeyboard(settings, log, this::send);
        locks = new LockSync(desktop, settings);
        program = new RemoteProgram(settings, log);
        calibration = new CalibrationMoves();
        source = new PositionSource(desktop, settings, log);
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
        return armed && !suspended;
    }

    public List<Monitor> monitors() {
        return monitors;
    }

    public Monitor origin() {
        return origin;
    }

    public RemotePointer pointer() {
        return pointer;
    }

    /** Orientação momentânea ao usuário; vazia se não houver. */
    public String hint() {
        return hint;
    }

    public boolean healthy() {
        RemoteSink s = sink;
        return s != null && s.healthy() && !failed;
    }

    /** Informações do programa do computador remoto; nulo sem ele. */
    public RemoteInfo remoteInfo() {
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
                s.get(Settings.SCREENS),
                s.get(Settings.SIDE),
                s.get(Settings.ABSOLUTE_REACH) == Settings.Reach.ALL,
                s.get(Settings.BUTTON_MODE));
    }

    public void attach(RemoteSink newSink) {
        leaveCapture();
        sink = null;
        buildGeometry();
        sink = newSink;
        keyboard.takeMediaUsed(); // o estado neutro inicial já soltou as teclas multimídia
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
        glowOff();
        sink = null;
        program.forget();
        saved = remember ? before : null;
        armed = false;
        failed = false;
        state = ControlState.DISCONNECTED;
        hint = "";
    }

    /**
     * Devolve o controle imediatamente, sem esperar pelo adaptador (RF-74). Encerrar a conexão, o
     * que leva o computador remoto ao estado neutro, e chamar {@link #afterFailure} cabem a quem
     * trata a falha.
     */
    public void fail(String reason) {
        failed = true;
        capturing = false;
        desktop.showCursor();
        synchronized (failureLock) {
            if (state == ControlState.LOCAL || state == ControlState.REMOTE) {
                saved = new Saved(armed);
            }
            state = ControlState.FAILED;
            armed = false;
        }
        hint = "";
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
        void glow(Glow glow, Glow.Look look);

        /**
         * Chegada destacada em {@code at}, junto à borda {@code side} da tela, na cor {@code rgb};
         * ver PortalStreak.
         */
        default void arrived(Side side, Box screen, Point at, int rgb) {}
    }

    public void onGlow(GlowDisplay display) {
        glowDisplay = display;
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
            glowOff();
            sink = null;
            program.forget();
            togglePending = false;
            recenterPending = false;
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
            glowOff();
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
        portalReady = false;
        log.info(Texts.get("controller.armed", side.label().toLowerCase(Texts.locale())));
    }

    /** Emergência e botão Liberar controle (RF-64 e RF-66). */
    public void release(String reason) {
        boolean wasCapturing = capturing;
        releaseControl();
        armed = false;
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
            hint = Texts.get("controller.hint.recenter");
            return;
        }
        recenterPending = false;
        returnPending = false;
        pushed = 0;
        calibration.stopTour();
        hint = "";
        Point center = pointer.layout().primary().box().center();
        if (pointer.tracking()) {
            place(center);
            log.info(Texts.get("controller.recentered"));
        } else if (send(pointer.placeAt(center))) {
            log.info(Texts.get("controller.recentered"));
        }
    }

    private void requestToggle() {
        String missing =
                !healthy()
                        ? Texts.get("controller.needsHealthy")
                        : suspended ? Texts.get("controller.needsSession") : null;
        if (missing != null) {
            log.warn(Texts.get("controller.notToggled", missing));
            return;
        }
        togglePending = true;
        hint = Texts.get("controller.hint.toggle");
    }

    // ---------------------------------------------------------------- configurações e monitores

    public void settingsChanged() {
        if (capturing) {
            geometryPending = true;
            return;
        }
        Side oldSide = side;
        RemotePointer oldPointer = pointer;
        buildGeometry();
        if (oldSide != side) {
            portalReady = false;
        }
        if (oldPointer != pointer && healthy() && !program.positionsAvailable()) {
            send(pointer.placeAt(pointer.position()));
        }
        if (pointer.tracking()) {
            pointer.untrack(); // a velocidade do ponteiro pode ter mudado
        }
        updateTracking();
        if (!settings.get(Settings.GLOW)) {
            glowOff();
        }
    }

    private void buildGeometry() {
        geometryPending = false;
        side = settings.get(Settings.SIDE);
        portals =
                PortalEdges.of(
                        monitors,
                        side,
                        settings.get(Settings.PORTAL_SCOPE),
                        settings.get(Settings.MONITORS),
                        settings.get(Settings.CORNER));
        String key = pointerKey();
        if (sink == null || !key.equals(pointerKey)) {
            pointerKey = key;
            pointer = newPointer();
        }
    }

    private String pointerKey() {
        return program.layout().format()
                + side
                + program.absoluteReachesAll()
                + settings.get(Settings.BUTTON_MODE);
    }

    private RemotePointer newPointer() {
        return new RemotePointer(
                program.layout(),
                side,
                program.absoluteReachesAll(),
                settings.get(Settings.BUTTON_MODE));
    }

    // ---------------------------------------------------------------- programa do computador
    // remoto

    /**
     * O programa do computador remoto conectou ou mudou suas informações, ou, com {@code info}
     * nulo, deixou de responder. Perder o canal não é falha: o controle continua, com a posição
     * estimada.
     */
    public void channelChanged(RemoteChannel ch, RemoteInfo info) {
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
        String key = pointerKey();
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
        boolean session =
                suspended
                        || sessionEverResumed
                                && desktop.nanoTime() - sessionResumeTime < SESSION_MONITOR_GRACE;
        monitors = List.copyOf(found);
        if (!first) {
            boolean wasArmed = armed;
            releaseControl();
            if (!session && settings.get(Settings.DISARM_ON_MONITORS)) {
                armed = false;
                streak.stop();
            }
            log.info(
                    Texts.get(
                            wasArmed && !armed
                                    ? "controller.monitorsChangedDisarmed"
                                    : "controller.monitorsChanged"));
        }
        portalReady = false;
        buildGeometry();
        monitors.forEach(m -> log.info(Texts.get("controller.monitor", m)));
    }

    // ---------------------------------------------------------------- sessão

    /** Bloqueio, troca de usuário ou início e fim de acesso remoto (RF-67). */
    public void sessionEvent(String description) {
        sessionEventTime = desktop.nanoTime();
        log.info(Texts.get("controller.session", description));
        suspended = true;
        releaseControl();
        streak.stop();
        glowOff();
        forgetPressed();
    }

    private void resumeSession() {
        suspended = false;
        sessionEverResumed = true;
        sessionResumeTime = desktop.nanoTime();
        portalReady = false;
        source.forget();
        forgetPressed();
        if (!settings.get(Settings.RESTORE_ON_SESSION)) {
            armed = false;
        }
        log.info(
                Texts.get(
                        armed ? "controller.sessionBackArmed" : "controller.sessionBackDisarmed"));
    }

    /**
     * Esquece o que foi acompanhado por eventos; no local, vale o que o sistema informa (RF-69).
     */
    private void forgetPressed() {
        drainKeys.clear();
        drainButtons = 0;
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
        } else if (suspended
                && now - sessionEventTime > SESSION_SETTLE
                && desktop.sessionAvailable()) {
            resumeSession();
        }
        drainKeys.values().removeIf(t -> now - t > DRAIN_LIMIT);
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
        settle();
    }

    /** Há uma alternância esperando a soltura de tudo. */
    public boolean awaitingRelease() {
        return togglePending;
    }

    /**
     * Conclui a alternância que esperava a soltura. Chamado depois que o sistema processou o
     * evento.
     */
    public void settle() {
        if (!togglePending || !nothingPressed()) {
            return;
        }
        togglePending = false;
        hint = "";
        if (capturing) {
            returnLocal(true, 0);
            return;
        }
        Point cursor = desktop.cursor();
        Monitor m = monitorAt(cursor);
        if (state != ControlState.LOCAL || !healthy() || suspended || m == null) {
            log.warn(Texts.get("controller.notToggled", Texts.get("controller.situationChanged")));
            return;
        }
        enterRemote(m, cursor, cursor, pointer.position(), false);
    }

    // ---------------------------------------------------------------- ida

    /** Movimento do ponteiro local, antes de acontecer; o destino pode estar fora das telas. */
    public boolean onMouseMove(int x, int y) {
        if (capturing || lateMoves.late(new Point(x, y), desktop::cursor, desktop.nanoTime())) {
            return true;
        }
        if (!armed || suspended || calibrating || state != ControlState.LOCAL) {
            glowOff();
            return false;
        }
        Point from = desktop.cursor();
        Monitor m = monitorAt(from);
        if (m == null) {
            glowOff();
            return false;
        }
        int distance = m.box().distanceToEdge(side, from.x(), from.y());
        int depth = side.horizontal() ? m.box().w() : m.box().h();
        if (distance >= Math.min(settings.get(Settings.READY_DISTANCE), depth / 2)) {
            portalReady = true;
            if (releaseHintShown) {
                releaseHintShown = false;
                hint = "";
            }
        }
        glowToward(m, x, y);
        Point touch = portalReady ? portals.crossing(m, from, x, y) : null;
        if (touch == null) {
            return false;
        }
        if (!nothingPressed()) {
            if (!releaseHintShown) {
                releaseHintShown = true;
                hint = Texts.get("controller.hint.toRemote");
                log.info(hint);
            }
            return false;
        }
        return enterRemote(m, from, touch, beyond(arrival(m, touch), m, from, x, y), true);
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
        return pointer.layout().entry(settings.get(Settings.ENTRY_SCREENS));
    }

    /**
     * {@code touch} é a posição informada pela fonte no momento da ida; {@code viaPortal}, falso
     * pelo atalho.
     */
    private boolean enterRemote(
            Monitor monitor, Point cursor, Point touch, Point destination, boolean viaPortal) {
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
        sink.takeMotionTimes(); // a medida vale para cada período no computador remoto (RF-133)
        origin = monitor;
        lastLocal = cursor;
        portalReady = false;
        returnPending = false;
        togglePending = false;
        releaseHintShown = false;
        pushed = 0;
        restX = 0;
        restY = 0;
        wheelRest = 0;
        horizontalRest = 0;
        source.start(touch);
        leftReturnEdge = false;
        glowOff();
        hint = "";
        calibration.stopTour();
        synchronized (failureLock) {
            if (failed) {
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
                monitor.box().nearEdge(side, settings.get(Settings.RETURN_INSET), along));
        if (failed) {
            // Houve uma falha em outra thread durante a ida: prevalece a devolução.
            leaveCapture();
            return false;
        }
        streak.entered(desktop.nanoTime(), viaPortal);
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
    private void returnLocal(boolean toggled, int carry) {
        Point target = toggled && monitorAt(lastLocal) != null ? lastLocal : returnPoint(carry);
        if (!toggled && source.refusesWarp()) {
            target = source.last(); // a fonte não aceita reposicionamento (RF-53)
        }
        Point exit = pointer.position();
        boolean real = pointer.tracking();
        handBack(target);
        Monitor m = target == null ? null : monitorAt(target);
        streakReturned(toggled, exit, m, target);
        log.info(
                m == null
                        ? Texts.get("controller.toLocal")
                        : Texts.get(
                                "controller.toLocalMonitor",
                                m.name(),
                                Texts.get(
                                        toggled
                                                ? "controller.reason.toggle"
                                                : "controller.reason.edge"),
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
    private void streakReturned(boolean toggled, Point exit, Monitor m, Point target) {
        try {
            if (streak.returned(desktop.nanoTime(), !toggled)) {
                // O texto sai do computador remoto por onde o ponteiro saiu e chega ao local.
                program.arrival(side.opposite(), exit, PortalStreak.REMOTE_RGB);
                if (m != null) {
                    glowDisplay.arrived(side, m.box(), target, PortalStreak.LOCAL_RGB);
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
        togglePending = false;
        recenterPending = false;
        calibration.stopTour();
        if (capturing) {
            handBack(returnPoint(0));
            log.info(Texts.get("controller.handedBack"));
        }
    }

    private void handBack(Point target) {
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
    private Point returnPoint(int carry) {
        // No Windows, o monitor principal é o que contém a origem das coordenadas.
        Monitor primary = monitorAt(new Point(0, 0));
        if (primary == null) {
            return null;
        }
        double fraction = pointer.layout().entryFraction(side, pointer.position(), entry());
        Box box = primary.box();
        int depth = side.horizontal() ? box.w() : box.h();
        int inset = Math.min(Math.max(settings.get(Settings.RETURN_INSET), carry), depth - 1);
        return box.atFraction(side, inset, fraction);
    }

    /**
     * O que o usuário ainda segura fica retido até a soltura, para não agir no computador local.
     */
    private void leaveCapture() {
        releaseHeld(); // antes da soltura, que precisa chegar por último
        capturing = false;
        glowOff();
        if (!motionCaptured) {
            return;
        }
        motionCaptured = false;
        desktop.showCursor();
        desktop.captureMotion(false);
        program.controlActive(false);
        long now = desktop.nanoTime();
        keyboard.clear().forEach(id -> drainKeys.putIfAbsent(id, now));
        drainButtons |= physicalButtons;
        physicalButtons = 0;
        returnPending = false;
        pushed = 0;
        portalReady = false;
        hint = "";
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
        return drainKeys.isEmpty()
                && drainButtons == 0
                && (capturing
                        ? keyboard.idle() && physicalButtons == 0
                        : !desktop.anythingPressed());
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
        if (returnPending && nothingPressed()) {
            returnLocal(false, 0);
        } else {
            settle();
        }
    }

    // ---------------------------------------------------------------- mouse no computador remoto

    /** Deslocamento de um mouse comum, em unidades do dispositivo. */
    public void onMotion(int dx, int dy) {
        if (!capturing
                || pointer.movesRelatively() && sink.relativeBacklog() > MAX_RELATIVE_BACKLOG) {
            return;
        }
        double sensitivity = settings.get(Settings.SENSITIVITY);
        restX += dx * sensitivity;
        restY += dy * sensitivity;
        int px = (int) (restX + Math.copySign(1e-9, restX));
        int py = (int) (restY + Math.copySign(1e-9, restY));
        if (px == 0 && py == 0) {
            return;
        }
        restX -= px;
        restY -= py;
        RemotePointer.Move move = pointer.move(px, py);
        if (!send(move.reports())) {
            return;
        }
        glowBack();
        boolean ready = awayFromReturnEdge();
        boolean atEdge = pointer.layout().distanceToReturnEdge(side, pointer.position()) == 0;
        pushed = atEdge && ready ? pushed + move.pushedBack() : 0;
        int extra = pointer.needsExtraPush() ? settings.get(Settings.EXTRA_PUSH) : 0;
        boolean back = ready && move.pushedBack() > 0 && pushed > extra;
        // O primeiro pixel além da borda é o da borda local; o resto continua no local.
        returnAtEdge(back && !source.evaluating(), atEdge, pushed - extra - 1);
    }

    private void returnAtEdge(boolean back, boolean atEdge, int carry) {
        if (back && nothingPressed()) {
            returnLocal(false, carry);
        } else if (back && !returnPending) {
            returnPending = true;
            hint = Texts.get("controller.hint.toLocal");
            log.info(hint);
        } else if (returnPending && !atEdge) {
            returnPending = false;
            hint = "";
        }
    }

    /** Posição informada por uma fonte de posição, em pixels locais (RF-52). */
    public void onPosition(long id, int x, int y) {
        if (!capturing) {
            return;
        }
        Point p = new Point(x, y);
        PositionSource.Motion m = source.next(id, p);
        if (m == null) {
            followSource(p);
            return;
        }
        onMotion(m.dx(), m.dy());
        if (capturing) {
            source.keepRoom(p, origin.box());
        }
    }

    /** Modo Proporcional: a área do monitor de origem representa o conjunto das telas (RF-53). */
    private void followSource(Point p) {
        if (program.startProportional()) {
            updateTracking();
        }
        Box from = origin.box();
        Box to = pointer.layout().bounds();
        Point inside = from.clamp(p.x(), p.y());
        source.moveTo(inside);
        if (pointer.movesRelatively() && sink.relativeBacklog() > MAX_RELATIVE_BACKLOG) {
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
        returnAtEdge(atEdge && ready, atEdge, 0);
    }

    /**
     * A borda de retorno só devolve o controle depois de o ponteiro remoto se afastar dela desde a
     * ida, pelo afastamento do RF-31, limitado à metade da extensão das telas (RF-57).
     */
    private boolean awayFromReturnEdge() {
        if (!leftReturnEdge) {
            Box all = pointer.layout().bounds();
            int depth = side.horizontal() ? all.w() : all.h();
            int distance = pointer.layout().distanceToReturnEdge(side, pointer.position());
            leftReturnEdge = distance >= Math.min(settings.get(Settings.READY_DISTANCE), depth / 2);
        }
        return leftReturnEdge;
    }

    /** Botões: 1 esquerdo, 2 direito, 4 central, 8 lateral voltar, 16 lateral avançar. */
    public boolean onButton(int mask, boolean down) {
        if ((drainButtons & mask) != 0) {
            drainButtons &= ~mask;
            if (!down) {
                afterRelease();
                return true;
            }
        }
        if (!capturing) {
            return false;
        }
        int before = physicalButtons;
        physicalButtons = down ? before | mask : before & ~mask;
        if (physicalButtons == before) {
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
        wheelRest += delta * settings.get(Settings.WHEEL_STEPS);
        int steps = wheelRest / 120;
        wheelRest %= 120;
        if (steps != 0) {
            boolean inverted =
                    settings.get(Settings.WHEEL_DIRECTION) == Settings.WheelDirection.INVERTED;
            send(List.of(pointer.wheel(inverted ? -steps : steps)));
        }
        return true;
    }

    /** Roda horizontal, convertida em Shift + roda vertical; positivo rola para a direita. */
    public boolean onHorizontalWheel(int delta) {
        if (!capturing) {
            return false;
        }
        if (settings.get(Settings.HORIZONTAL_WHEEL) == Settings.Extra.IGNORE) {
            return true;
        }
        horizontalRest += delta;
        int steps = horizontalRest / 120;
        horizontalRest %= 120;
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
        Long drained = drainKeys.get(id);
        if (drained != null) {
            long now = desktop.nanoTime();
            if (!e.down()) {
                drainKeys.remove(id);
                afterRelease();
                return true;
            }
            if (now - drained < REPEAT_LIMIT) {
                drainKeys.put(id, now);
                return true;
            }
            drainKeys.remove(id); // a soltura se perdeu: este é um novo toque
        }
        if (e.down() && !keyboard.holds(id) && hotkey(e)) {
            drainKeys.put(id, desktop.nanoTime());
            return true;
        }
        if (!capturing) {
            return false;
        }
        return e.down() ? keyboard.press(e, id) : keyUp(e, id);
    }

    private boolean hotkey(KeyInput e) {
        Hotkey emergency = settings.get(Settings.HOTKEY_EMERGENCY);
        Hotkey toggle = settings.get(Settings.HOTKEY_TOGGLE);
        Hotkey ctrlAltDel = settings.get(Settings.HOTKEY_CAD);
        Hotkey recenter = settings.get(Settings.HOTKEY_RECENTER);
        int vk = e.vk();
        if (vk != emergency.vk()
                && vk != toggle.vk()
                && vk != ctrlAltDel.vk()
                && vk != recenter.vk()) {
            return false;
        }
        Hotkey pressed =
                new Hotkey(
                        capturing ? Hotkey.fromHid(keyboard.modifiers()) : desktop.modifiersDown(),
                        vk);
        Runnable action =
                pressed.equals(toggle)
                        ? this::requestToggle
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
        glowOff();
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
                portalReady && portals.contains(m, along)
                        ? glowStrength(m.box().distanceToEdge(side, p.x(), p.y()))
                        : 0;
        if (strength == 0) {
            glowOff();
            return;
        }
        Point touch = m.box().nearEdge(side, 0, along);
        glow(new Glow(side, portals.strips(m), along, strength), arrival(m, touch), strength);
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
        boolean ready = awayFromReturnEdge() && target != null && settings.get(Settings.GLOW);
        // O computador remoto, quando sabe, acende o próprio brilho: o ponto não ocupa o canal a
        // cada movimento (RF-152 e CA-46).
        boolean itself = returnGlow(ready);
        double strength = ready ? glowStrength(distance) : 0;
        if (strength == 0) {
            glow(null, null, 0);
            return;
        }
        int along = side.horizontal() ? target.y() : target.x();
        glow(
                new Glow(side, List.of(Glow.Strip.of(primary.box(), side)), along, strength),
                itself ? null : p,
                strength);
    }

    /**
     * Pede ou dispensa o brilho de retorno calculado pelo computador remoto. Verdadeiro se ele o
     * acende.
     */
    private boolean returnGlow(boolean on) {
        if (on) {
            remoteGlowsItself =
                    program.returnGlow(
                            side.opposite(),
                            streak.remote(remoteGlowLook(settings)),
                            settings.get(Settings.GLOW_DISTANCE));
        } else if (remoteGlowsItself) {
            remoteGlowsItself = false;
            program.returnGlow(side.opposite(), streak.remote(remoteGlowLook(settings)), 0);
        }
        return remoteGlowsItself;
    }

    /** Zero sem o brilho ou fora da distância dele; em degraus, para poupar atualizações. */
    private double glowStrength(int distance) {
        if (!settings.get(Settings.GLOW)) {
            return 0;
        }
        return Glow.stepped(distance, settings.get(Settings.GLOW_DISTANCE));
    }

    private void glow(Glow local, Point remote, double strength) {
        Glow.Look look = local == null ? null : streak.local(glowLook(settings));
        if (!Objects.equals(local, glowShown) || !Objects.equals(look, lookShown)) {
            glowShown = local;
            lookShown = look;
            glowDisplay.glow(local, look);
        }
        int level = remote == null ? 0 : Math.max(1, (int) Math.round(strength * 255));
        Point spot = level == 0 ? null : remote;
        if (level != remoteLevel || !Objects.equals(spot, remoteSpot)) {
            remoteLevel = level;
            remoteSpot = spot;
            remoteOffResends = level == 0 ? GLOW_OFF_RESENDS : 0;
            sendGlow();
        }
    }

    /** Cor, concentração e espessura do brilho em vigor (RF-152). */
    private static Glow.Look glowLook(Settings settings) {
        return new Glow.Look(
                settings.get(Settings.GLOW_COLOR),
                settings.get(Settings.GLOW_CONCENTRATION),
                settings.get(Settings.GLOW_THICKNESS));
    }

    /** No computador remoto, a cor dele, se as cores não forem iguais (RF-152). */
    private static Glow.Look remoteGlowLook(Settings settings) {
        Glow.Look look = glowLook(settings);
        return settings.get(Settings.GLOW_SAME_COLOR)
                ? look
                : new Glow.Look(
                        settings.get(Settings.GLOW_REMOTE_COLOR),
                        look.concentration(),
                        look.thickness());
    }

    private void glowOff() {
        glow(null, null, 0);
        returnGlow(false);
    }

    private void sendGlow() {
        program.glow(
                side.opposite(),
                streak.remote(remoteGlowLook(settings)),
                entry(),
                remoteSpot != null ? remoteSpot : new Point(0, 0),
                remoteLevel);
    }

    /**
     * A cada verificação: apaga o brilho que não cabe mais na situação e repete o do computador
     * remoto, que vai sem confirmação e se apaga sozinho se deixar de chegar.
     */
    private void keepGlow() {
        boolean possible =
                capturing
                        || armed
                                && !suspended
                                && !calibrating
                                && state == ControlState.LOCAL
                                && !failed;
        if (!possible || !settings.get(Settings.GLOW)) {
            glowOff();
        }
        if (remoteGlowsItself) {
            returnGlow(true); // aparência e distância novas chegam ao computador remoto
        }
        if (remoteLevel > 0 || remoteOffResends > 0) {
            if (remoteLevel == 0) {
                remoteOffResends--;
            }
            sendGlow();
        }
    }

    // ---------------------------------------------------------------- apoio

    private Monitor monitorAt(Point p) {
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
