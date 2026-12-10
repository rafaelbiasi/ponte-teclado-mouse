package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.EventLog;
import br.com.rafaelbiasi.kvm.config.Settings;
import java.util.*;
import java.util.function.Consumer;

/**
 * Regras de travessia, retorno, sessão e falha. O teclado no computador remoto ({@link
 * RemoteKeyboard}), as travas ({@link LockSync}), o programa do computador remoto ({@link
 * RemoteProgram}) e os testes ({@link Diagnostics}) ficam em partes próprias, usadas só por aqui.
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

    private static final long SESSION_SETTLE = 700 * MILLI;
    private static final long SESSION_MONITOR_GRACE = 5_000 * MILLI;

    /** Situação dos portais a restaurar depois de uma falha ou suspensão (RF-15). */
    private record Saved(boolean mapping, boolean armed) {}

    private final LocalDesktop desktop;
    private final Settings settings;
    private final EventLog log;
    private final Object failureLock = new Object();
    private Consumer<String> failureHandler = reason -> {};

    private volatile ControlState state = ControlState.DISCONNECTED;
    private volatile boolean capturing;
    private volatile boolean failed;
    private volatile boolean armed;
    private volatile boolean mapping;
    private volatile boolean suspended;
    private volatile Saved saved;
    private volatile RemoteSink sink;
    private volatile List<Monitor> monitors = List.of();
    private volatile Monitor origin;
    private volatile String hint = "";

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
    private final Diagnostics diagnostics;

    // Botões e rodas durante o controle do computador remoto.
    private int physicalButtons;
    private int wheelRest;
    private int horizontalRest;

    // Teclas e botões retidos até a soltura: já não pertencem a nenhum dos computadores.
    private final Map<Integer, Long> drainKeys = new HashMap<>();
    private int drainButtons;

    // Fonte de posição (RF-52).
    private final Map<Long, Boolean> sourceFollows = new HashMap<>();
    private boolean sourceActive;
    private long sourceId;
    private Point sourceLast;
    private Point warpTarget;
    private boolean warpPending;

    // Último reposicionamento feito ao devolver o controle.
    private Point handedFrom;
    private Point handedTo;
    private long handedTime;

    /** Quantos movimentos atrasados ainda podem chegar: um por dispositivo em uso. */
    private int handedMoves;

    private int warpEvents;
    private long warpTime;
    private boolean warpOdd;
    private boolean leftReturnEdge;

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
        diagnostics = new Diagnostics(settings);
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

    public boolean mappingConfirmed() {
        return mapping;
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

    /** Os testes exigem conexão saudável, portais desarmados e controle local. */
    public boolean testsAllowed() {
        return state == ControlState.LOCAL && healthy() && !armed;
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
        mapping = previous != null ? previous.mapping() : settings.get(Settings.CONFIRM_MAPPING);
        armed = false;
        if (previous != null ? previous.armed() : settings.get(Settings.ARM_ON_CONNECT)) {
            arm(true);
        }
        if (!newSink.healthy()) {
            failSelf("A conexão foi perdida logo após ser estabelecida.");
        }
    }

    /**
     * Encerramento pedido pelo usuário (RF-07) ou, com {@code remember}, suspensão do computador
     * (RF-68).
     */
    public void detach(boolean remember) {
        Saved before = saved != null ? saved : sink != null ? new Saved(mapping, armed) : null;
        releaseControl();
        sink = null;
        program.forget();
        saved = remember ? before : null;
        armed = false;
        mapping = false;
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
                saved = new Saved(mapping, armed);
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

    private void failSelf(String reason) {
        fail(reason);
        failureHandler.accept(reason);
    }

    /** Limpeza, na thread de captura, depois de uma falha. */
    public void afterFailure() {
        if (failed) {
            leaveCapture();
            sink = null;
            program.forget();
            togglePending = false;
            recenterPending = false;
            diagnostics.stopTour();
        }
    }

    // ---------------------------------------------------------------- comandos do usuário

    /** Arma ou desarma os portais. */
    public void arm(boolean on) {
        if (!on) {
            boolean was = armed;
            releaseControl();
            armed = false;
            if (was) {
                log.info("Portais desarmados.");
            }
            return;
        }
        String missing =
                state == ControlState.REMOTE
                        ? "o controle precisa estar no computador local"
                        : state != ControlState.LOCAL || !healthy()
                                ? "é preciso uma conexão saudável"
                                : !mapping ? "confirme o mapeamento" : null;
        if (missing != null) {
            log.warn("Os portais não foram armados: " + missing + ".");
            return;
        }
        armed = true;
        portalReady = false;
        diagnostics.stopTour();
        log.info("Portais armados. Lado do computador remoto: " + side.label().toLowerCase() + ".");
    }

    public void confirmMapping(boolean on) {
        if (on && !healthy()) {
            log.warn("O mapeamento só pode ser confirmado com uma conexão saudável.");
            return;
        }
        if (mapping != on) {
            mapping = on;
            log.info(on ? "Mapeamento confirmado." : "Confirmação do mapeamento removida.");
        }
        if (!on) {
            arm(false);
        }
    }

    /** Emergência e botão Liberar controle (RF-64 e RF-66). */
    public void release(String reason) {
        boolean wasCapturing = capturing;
        releaseControl();
        armed = false;
        if (!wasCapturing && healthy()) {
            send(neutral());
        }
        log.info(reason);
    }

    public void sendCtrlAltDel() {
        if (!healthy()) {
            log.warn("Ctrl+Alt+Del não enviado: é preciso uma conexão saudável.");
            return;
        }
        if (send(keyboard.ctrlAltDel())) {
            log.info("Ctrl+Alt+Del enviado ao computador remoto.");
        }
    }

    /**
     * Leva o ponteiro remoto ao centro da tela principal assim que os botões forem soltos (RF-104).
     */
    public void recenter() {
        if (!healthy()) {
            log.warn("Ponteiro não reposicionado: é preciso uma conexão saudável.");
            return;
        }
        if (pointer.buttons() != 0) {
            recenterPending = true;
            hint = "Solte os botões do mouse para reposicionar o ponteiro.";
            return;
        }
        recenterPending = false;
        returnPending = false;
        pushed = 0;
        diagnostics.stopTour();
        hint = "";
        Point center = pointer.layout().primary().box().center();
        if (pointer.tracking()) {
            place(center);
            log.info("Ponteiro do computador remoto levado ao centro da tela principal.");
        } else if (send(pointer.placeAt(center))) {
            log.info("Ponteiro do computador remoto levado ao centro da tela principal.");
        }
    }

    private void requestToggle() {
        String missing =
                !healthy()
                        ? "é preciso uma conexão saudável"
                        : !mapping
                                ? "confirme o mapeamento"
                                : suspended ? "a sessão não está disponível" : null;
        if (missing != null) {
            log.warn("O controle não foi alternado: " + missing + ".");
            return;
        }
        togglePending = true;
        hint = "Solte todas as teclas e botões para alternar o controle.";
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
            log.info("As telas do computador remoto mudaram; o controle continua.");
        } else if (healthy() && !program.positionsAvailable()) {
            send(pointer.placeAt(pointer.position()));
        }
    }

    /** Posição real do ponteiro, informada pelo programa do computador remoto (RF-127). */
    public void remotePosition(RemoteChannel ch, Point p, int placeEcho, boolean available) {
        if (program.position(ch, p, placeEcho, available, desktop.nanoTime(), pointer)) {
            updateTracking();
        }
    }

    private void updateTracking() {
        program.track(pointer, capturing, desktop.nanoTime());
    }

    private void place(Point p) {
        program.place(p, pointer, desktop.nanoTime());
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
            }
            log.info("Os monitores mudaram" + (wasArmed && !armed ? "; portais desarmados." : "."));
        }
        portalReady = false;
        buildGeometry();
        monitors.forEach(m -> log.info("Monitor " + m + "."));
    }

    // ---------------------------------------------------------------- sessão

    /** Bloqueio, troca de usuário ou início e fim de acesso remoto (RF-67). */
    public void sessionEvent(String description) {
        sessionEventTime = desktop.nanoTime();
        log.info("Sessão: " + description + ".");
        suspended = true;
        releaseControl();
        forgetPressed();
    }

    private void resumeSession() {
        suspended = false;
        sessionEverResumed = true;
        sessionResumeTime = desktop.nanoTime();
        portalReady = false;
        sourceFollows.clear();
        forgetPressed();
        if (!settings.get(Settings.RESTORE_ON_SESSION)) {
            armed = false;
        }
        log.info("Sessão disponível; portais " + (armed ? "armados." : "desarmados."));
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
                sessionEvent("área de trabalho indisponível");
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
        program.expirePlace(now);
        updateTracking();
        if (diagnostics.tourDue(now)) {
            if (testsAllowed()) {
                send(pointer.placeAt(diagnostics.nextStop(now)));
            } else {
                diagnostics.stopTour();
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
            returnLocal(true);
            return;
        }
        Point cursor = desktop.cursor();
        Monitor m = monitorAt(cursor);
        if (state != ControlState.LOCAL || !healthy() || !mapping || suspended || m == null) {
            log.warn("O controle não foi alternado: a situação mudou.");
            return;
        }
        enterRemote(m, cursor, cursor, pointer.position());
    }

    // ---------------------------------------------------------------- ida

    /** Movimento do ponteiro local, antes de acontecer; o destino pode estar fora das telas. */
    public boolean onMouseMove(int x, int y) {
        if (capturing || lateMove(new Point(x, y))) {
            return true;
        }
        if (!armed || suspended || state != ControlState.LOCAL) {
            return false;
        }
        Point from = desktop.cursor();
        Monitor m = monitorAt(from);
        if (m == null) {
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
        int advance = side.along(x - from.x(), y - from.y());
        if (!portalReady || advance <= 0 || distance - advance > 1) {
            return false;
        }
        // Ponto em que a trajetória encosta na borda.
        double t = Math.min(1, distance / (double) advance);
        int along =
                (int)
                        Math.round(
                                side.horizontal()
                                        ? from.y() + (y - from.y()) * t
                                        : from.x() + (x - from.x()) * t);
        if (!portals.contains(m, along)) {
            return false;
        }
        if (!nothingPressed()) {
            if (!releaseHintShown) {
                releaseHintShown = true;
                hint = "Solte todas as teclas e botões para passar ao computador remoto.";
                log.info(hint);
            }
            return false;
        }
        Point touch = m.box().nearEdge(side, 0, along);
        // Qualquer monitor serve de saída, mas a chegada é sempre na tela principal do computador
        // remoto. Com a
        // posição real, é na tela voltada para o portal (RF-127).
        double fraction = m.box().fraction(side, touch);
        Point destination = pointer.tracking() ? pointer.layout().returnEdge(side, fraction) : null;
        if (destination == null) {
            destination = pointer.layout().primary().box().atFraction(side.opposite(), 0, fraction);
        }
        return enterRemote(m, from, touch, destination);
    }

    /**
     * Quando o controle volta, costuma haver movimentos já em trânsito, calculados pelo Windows a
     * partir de onde o ponteiro oculto estava. Aceitos, eles desfariam o reposicionamento (RF-59).
     */
    private boolean lateMove(Point p) {
        if (handedMoves == 0
                || p.equals(handedTo)
                || desktop.nanoTime() - handedTime > 100 * MILLI) {
            return false;
        }
        Point now = desktop.cursor();
        boolean late =
                2 * p.distance(handedFrom) < p.distance(now.equals(handedFrom) ? handedTo : now);
        if (late) {
            handedMoves--;
        }
        return late;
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
        sourceActive = false;
        sourceLast = touch;
        leftReturnEdge = false;
        hint = "";
        diagnostics.stopTour();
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
        log.info("Controle no computador remoto, a partir do monitor " + monitor.name() + ".");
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

    private void returnLocal(boolean toggled) {
        Point target = toggled && monitorAt(lastLocal) != null ? lastLocal : returnPoint();
        if (!toggled && sourceActive && Boolean.FALSE.equals(sourceFollows.get(sourceId))) {
            target = sourceLast; // a fonte não aceita reposicionamento (RF-53)
        }
        handBack(target);
        Monitor m = monitorAt(target);
        log.info(
                "Controle no computador local" + (m == null ? "." : ", monitor " + m.name() + "."));
    }

    /** Devolve o controle sem condições: emergência, liberação ou interrupção. */
    private void releaseControl() {
        togglePending = false;
        recenterPending = false;
        diagnostics.stopTour();
        if (capturing) {
            handBack(returnPoint());
            log.info("Controle devolvido ao computador local.");
        }
    }

    private void handBack(Point target) {
        List<Report> release = neutral();
        followLocks();
        leaveCapture();
        if (target != null) {
            handedFrom = desktop.cursor();
            handedTo = target;
            handedTime = desktop.nanoTime();
            handedMoves = 4;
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
                    String.format(
                            Locale.forLanguageTag("pt-BR"),
                            "Movimentos enviados: %d intervalos, 99%% até %.1f ms, maior %.1f ms%s.",
                            m.count(),
                            m.p99Millis(),
                            m.maxMillis(),
                            program.present() ? ", com o programa do computador remoto" : ""));
        }
    }

    /**
     * Chegada ao monitor principal, qualquer que seja a tela de saída do computador remoto ou o
     * monitor de origem, em posição proporcional à que o ponteiro ocupava naquela tela.
     */
    private Point returnPoint() {
        // No Windows, o monitor principal é o que contém a origem das coordenadas.
        Monitor primary = monitorAt(new Point(0, 0));
        if (primary == null) {
            return null;
        }
        Point p = pointer.position();
        double fraction =
                Objects.requireNonNull(pointer.layout().at(p.x(), p.y())).box().fraction(side, p);
        return primary.box().atFraction(side, settings.get(Settings.RETURN_INSET), fraction);
    }

    /**
     * O que o usuário ainda segura fica retido até a soltura, para não agir no computador local.
     */
    private void leaveCapture() {
        capturing = false;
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
            returnLocal(false);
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
        boolean atEdge = pointer.layout().distanceToReturnEdge(side, pointer.position()) == 0;
        pushed = atEdge ? pushed + move.pushedBack() : 0;
        boolean back =
                move.pushedBack() > 0
                        && pushed
                                > (pointer.needsExtraPush()
                                        ? settings.get(Settings.EXTRA_PUSH)
                                        : 0);
        returnAtEdge(back && !evaluatingSource(), atEdge);
    }

    /**
     * Ainda não se sabe se a fonte acompanha o ponteiro. Encostada no limite da própria tela, ela
     * só consegue se mover no sentido da volta; retornar agora impediria o uso do computador remoto
     * (RF-54).
     */
    private boolean evaluatingSource() {
        return sourceActive
                && settings.get(Settings.MOTION_MODE) == MotionMode.AUTO
                && !sourceFollows.containsKey(sourceId);
    }

    private void returnAtEdge(boolean back, boolean atEdge) {
        if (back && nothingPressed()) {
            returnLocal(false);
        } else if (back && !returnPending) {
            returnPending = true;
            hint = "Solte todas as teclas e botões para voltar ao computador local.";
            log.info(hint);
        } else if (returnPending && !atEdge) {
            returnPending = false;
            hint = "";
        }
    }

    /** Posição informada por uma fonte de posição, em pixels locais (RF-52). */
    public void onPosition(long source, int x, int y) {
        if (!capturing) {
            return;
        }
        Point p = new Point(x, y);
        if (!sourceActive || source != sourceId) {
            if (sourceActive) {
                sourceLast = p;
            }
            sourceActive = true;
            sourceId = source;
            warpPending = false;
        }
        MotionMode mode = settings.get(Settings.MOTION_MODE);
        Boolean follows = sourceFollows.get(source);
        if (mode == MotionMode.PROPORTIONAL
                || mode == MotionMode.AUTO && Boolean.FALSE.equals(follows)) {
            followSource(p);
            return;
        }
        if (warpPending) {
            double before = sourceLast.distance(warpTarget);
            if (p.distance(warpTarget) < before / 2 && p.distance(sourceLast) > before / 2) {
                // Salto até perto do novo lugar: a fonte acompanhou o reposicionamento.
                warpPending = false;
                sourceFollows.put(source, true);
                sourceLast = warpTarget;
            } else if (++warpEvents >= 8
                    && desktop.nanoTime() - warpTime
                            > (Boolean.TRUE.equals(follows) ? 2_000 : 600) * MILLI) {
                warpPending = false;
                if (mode == MotionMode.AUTO) {
                    sourceFollows.put(source, false);
                    log.info(
                            "A fonte de posição não acompanha o ponteiro; em uso o modo Proporcional.");
                    followSource(p);
                    return;
                }
            }
        }
        int dx = p.x() - sourceLast.x();
        int dy = p.y() - sourceLast.y();
        sourceLast = p;
        onMotion(dx, dy);
        if (capturing && !warpPending) {
            keepRoom(p);
        }
    }

    /** Recoloca o ponteiro oculto no centro do monitor de origem, para que nunca falte espaço. */
    private void keepRoom(Point p) {
        Box b = origin.box();
        Point c = b.center();
        if (Math.abs(p.x() - c.x()) <= b.w() / 4 && Math.abs(p.y() - c.y()) <= b.h() / 4) {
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

    /** Modo Proporcional: a área do monitor de origem representa o conjunto das telas (RF-53). */
    private void followSource(Point p) {
        if (program.startProportional()) {
            updateTracking();
        }
        Box from = origin.box();
        Box to = pointer.layout().bounds();
        Point inside = from.clamp(p.x(), p.y());
        sourceLast = inside;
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
        int distance = pointer.layout().distanceToReturnEdge(side, pointer.position());
        leftReturnEdge |= distance >= settings.get(Settings.READY_DISTANCE);
        returnAtEdge(distance == 0 && leftReturnEdge, distance == 0);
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
            release("Emergência: controle local e portais desarmados.");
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

    // ---------------------------------------------------------------- diagnóstico

    public void runTest(DiagnosticTest test) {
        if (!testsAllowed()) {
            log.warn("Os testes exigem conexão saudável, portais desarmados e controle local.");
            return;
        }
        diagnostics.stopTour();
        List<Report> out;
        if (test == DiagnosticTest.RELEASE_ALL) {
            keyboard.markMediaUsed();
            out = neutral();
        } else {
            out = diagnostics.reports(test, pointer, desktop.nanoTime());
        }
        if (send(out)) {
            log.info("Teste " + test + " enviado. Confira o efeito no computador remoto.");
        }
    }

    /** Leva o ponteiro à borda inicial da tela e o desloca em direção à oposta (RF-102). */
    public void calibrationStep(Calibration c, int units) {
        if (!testsAllowed()) {
            log.warn("A calibração exige conexão saudável, portais desarmados e controle local.");
            return;
        }
        send(Diagnostics.calibration(c, side, units));
    }

    /** Devolve o ponteiro remoto a um ponto conhecido, depois da calibração. */
    public void restPointer() {
        if (testsAllowed()) {
            send(pointer.placeAt(pointer.layout().restPoint(side)));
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
        if (s != null && !failed && s.send(reports)) {
            return true;
        }
        if (capturing) {
            failSelf("A conexão com o adaptador não aceita mais comandos.");
        }
        return false;
    }
}
