package br.com.rafaelbiasi.kvm.remote;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.base.Version;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.channel.Pairing;
import br.com.rafaelbiasi.kvm.clipboard.ClipboardSync;
import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Point;
import br.com.rafaelbiasi.kvm.core.Screen;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import br.com.rafaelbiasi.kvm.core.Side;
import br.com.rafaelbiasi.kvm.files.FileTransfer;
import br.com.rafaelbiasi.kvm.i18n.Labeled;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * Papel de computador remoto (RF-110 e RF-111): informa telas, configurações e a posição do
 * ponteiro e atende aos pedidos de posicionamento. Não captura teclado e mouse nem usa portas
 * seriais. Não depende do Windows: o acesso ao adaptador e ao sistema vem de fora.
 */
public final class RemoteAgent {
    /** Acesso ao canal pelo HID personalizado do adaptador. */
    public interface Port {
        /** Lança {@link IOException}, com a explicação, se o adaptador não for encontrado. */
        void open() throws IOException;

        /** Espera o próximo bloco; lança {@link IOException} se o adaptador for removido. */
        byte[] read() throws IOException;

        void write(byte[] data) throws IOException;

        void close();

        /** Identificação do dispositivo aberto. */
        String description();
    }

    /** O que o programa precisa do sistema do computador remoto. */
    public interface Desktop {
        /** Telas atuais; vazio se não for possível obtê-las. */
        List<Message.ScreenInfo> screens();

        Message.Status status();

        /** Posição do ponteiro; nulo se indisponível, como na tela de bloqueio. */
        Point cursor();

        void moveCursor(Point p);

        /**
         * Mostra o brilho na borda, com a aparência indicada, ou o apaga com {@code null} (RF-150).
         * Não espera.
         */
        void glow(Glow glow, Glow.Look look);

        /** Chegada destacada em {@code at}, junto à borda {@code facing} da tela. Não espera. */
        default void arrival(Side facing, Box screen, Point at, int rgb) {}

        /** Onde avisar o que o sistema não permitiu fazer, como mostrar o brilho. */
        default void warnings(java.util.function.Consumer<String> warn) {}
    }

    public enum State implements Labeled {
        NO_ADAPTER,
        WAITING,
        CONNECTED,
        PAIRING,
        REJECTED,
        INCOMPATIBLE,
        BLOCKED
    }

    private static final long MILLI = 1_000_000L;
    private static final long REOPEN = 2_000 * MILLI;
    private static final long REFRESH = 1_000 * MILLI;
    private static final int BLOCK = 63;
    private static final Message.Control IDLE = new Message.Control(false, false, 16);

    /**
     * O computador local repete o brilho a cada 100 ms; sem notícias por este tempo, ele se apaga,
     * mesmo que o pedido de apagar tenha se perdido (RF-150).
     */
    private static final long GLOW_TIMEOUT = 500 * MILLI;

    private final Port port;
    private final Desktop desktop;
    private final EventLog log;
    private final ClipboardSync clipboard;
    private final FileTransfer files;
    private final Endpoint endpoint;

    private volatile State state = State.NO_ADAPTER;
    private volatile Message.Control control = IDLE;
    private volatile boolean stopped;
    private volatile boolean open;
    private volatile String openProblem = "";
    private volatile List<Message.ScreenInfo> screens = List.of();
    private volatile int placed;
    private volatile boolean positionDue;
    private Thread loop;

    /** Muda a cada abertura, para que a leitura de uma abertura anterior não feche a atual. */
    private volatile int generation;

    private volatile boolean resend;
    private long nextOpen;
    private long nextRefresh;
    private Message.Status sentStatus;
    private List<Message.ScreenInfo> sentScreens;
    private long nextSample;
    private long lastPositionSent;
    private Point lastPosition;
    private boolean lastAvailable;

    // Brilho na borda (RF-150), com a trava do próprio objeto.
    private Message.GlowStyle glowStyle;
    private Message.GlowSpot glowSpot;
    private boolean glowShown;
    private long glowTime;

    /** Alcance do brilho de retorno calculado aqui, durante o controle; 0 sem ele (RF-152). */
    private int returnReach;

    private Glow ownGlow;

    public RemoteAgent(
            Port port, Desktop desktop, EventLog log, long absenceNanos, Pairing pairing) {
        this(port, desktop, log, absenceNanos, pairing, null);
    }

    /**
     * {@code pairing}: identidade deste computador e a do pareado (RF-142). {@code clipboard}: nulo
     * sem a área de transferência.
     */
    public RemoteAgent(
            Port port,
            Desktop desktop,
            EventLog log,
            long absenceNanos,
            Pairing pairing,
            ClipboardSync clipboard) {
        this(port, desktop, log, absenceNanos, pairing, clipboard, null);
    }

    /** {@code files}: nulo sem o envio de arquivos (RF-158). */
    public RemoteAgent(
            Port port,
            Desktop desktop,
            EventLog log,
            long absenceNanos,
            Pairing pairing,
            ClipboardSync clipboard,
            FileTransfer files) {
        this.port = port;
        this.desktop = desktop;
        this.log = log;
        this.clipboard = clipboard;
        this.files = files;
        desktop.warnings(log::warn);
        endpoint =
                new Endpoint(
                        Endpoint.ROLE_REMOTE,
                        Endpoint.FEATURE_SCREENS
                                | Endpoint.FEATURE_POSITION
                                | Endpoint.FEATURE_GLOW
                                | Endpoint.FEATURE_RETURN_GLOW
                                | Endpoint.FEATURE_ENTRY_SCREENS
                                | Endpoint.FEATURE_ARRIVAL
                                | (clipboard != null
                                        ? Endpoint.FEATURE_CLIPBOARD
                                                | Endpoint.FEATURE_CLIPBOARD_LIMIT
                                        : 0)
                                | (files != null ? Endpoint.FEATURE_FILES : 0),
                        absenceNanos,
                        pairing,
                        new Endpoint.Listener() {
                            @Override
                            public void stateChanged(Endpoint.State s, int features) {
                                if (clipboard != null) {
                                    if (s == Endpoint.State.CONNECTED) {
                                        clipboard.connected(RemoteAgent.this.endpoint, features);
                                    } else {
                                        clipboard.disconnected(RemoteAgent.this.endpoint);
                                    }
                                }
                                if (files != null) {
                                    if (s == Endpoint.State.CONNECTED) {
                                        files.connected(RemoteAgent.this.endpoint, features);
                                    } else {
                                        files.disconnected(RemoteAgent.this.endpoint);
                                    }
                                }
                                peerChanged(s);
                            }

                            @Override
                            public void received(Message m) {
                                handle(m);
                            }

                            @Override
                            public void warning(String text) {
                                log.warn(text);
                            }
                        });
    }

    public RemoteAgent start() {
        loop = Thread.ofPlatform().daemon().name("canal").start(this::run);
        return this;
    }

    public void stop() {
        stopped = true;
        if (loop != null) {
            loop.interrupt();
        }
        closePort();
    }

    public State state() {
        return state;
    }

    /** Explicação de por que o adaptador não foi aberto. */
    public String problem() {
        return openProblem;
    }

    public boolean controlActive() {
        return control.active();
    }

    public List<Message.ScreenInfo> screens() {
        return screens;
    }

    public String device() {
        return open ? port.description() : "";
    }

    /** Pareamento em andamento, ou nulo (RF-142). */
    public Endpoint.PairingRequest pairingRequest() {
        return endpoint.pairingRequest();
    }

    /** Resposta do usuário ao código mostrado. */
    public void confirmPairing(String code, boolean accept) {
        endpoint.confirmPairing(code, accept);
    }

    // ---------------------------------------------------------------- execução

    private void run() {
        while (!stopped) {
            long now = System.nanoTime();
            try {
                if (!open) {
                    if (now >= nextOpen) {
                        openPort(now);
                    }
                } else {
                    step(now);
                }
            } catch (IOException e) {
                if (!stopped) {
                    log.warn(Texts.get("agent.adapterLost", e.getMessage()));
                }
                closePort();
            } catch (RuntimeException e) {
                log.failure(Texts.get("agent.unexpected", e));
            }
            try {
                Thread.sleep(open ? 2 : 100);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Um passo: informações do sistema, posição e envio do que estiver pronto. */
    void step(long now) throws IOException {
        if (now >= nextRefresh || resend) {
            nextRefresh = now + REFRESH;
            refresh();
        }
        samplePosition(now);
        expireGlow(now);
        Message.Control c = control;
        // Os dados enviados também atrasam o mouse: durante o controle, blocos pequenos (RF-119 e
        // RF-120).
        int max = c.active() ? c.block() : BLOCK;
        byte[] segment;
        for (int i = 0; i < 8 && (segment = endpoint.next(now, max)) != null; i++) {
            port.write(segment);
        }
    }

    private void openPort(long now) {
        nextOpen = now + REOPEN;
        try {
            port.open();
        } catch (IOException e) {
            if (!e.getMessage().equals(openProblem)) {
                openProblem = e.getMessage();
                log.warn(openProblem);
            }
            return;
        }
        openProblem = "";
        int g = ++generation;
        open = true;
        state = State.WAITING;
        log.info(Texts.get("agent.found", port.description()));
        Thread.ofPlatform().daemon().name("canal-leitura").start(() -> read(g));
    }

    private void read(int g) {
        while (open && !stopped && g == generation) {
            try {
                byte[] data = port.read();
                if (data != null && g == generation) {
                    endpoint.receive(data, System.nanoTime());
                }
            } catch (IOException e) {
                synchronized (this) {
                    if (g != generation) {
                        return;
                    }
                    if (open && !stopped) {
                        log.warn(Texts.get("agent.adapterLost", e.getMessage()));
                    }
                    closePort();
                }
            }
        }
    }

    private synchronized void closePort() {
        if (open) {
            open = false;
            port.close();
            state = State.NO_ADAPTER;
            if (clipboard != null) {
                clipboard.disconnected(endpoint);
            }
            if (files != null) {
                files.disconnected(endpoint);
            }
            glowOff();
        }
    }

    // ---------------------------------------------------------------- protocolo

    private void peerChanged(Endpoint.State s) {
        State before = state;
        if (s != Endpoint.State.CONNECTED) {
            returnGlow(0);
            glowOff();
        }
        switch (s) {
            case CONNECTED -> {
                state = State.CONNECTED;
                control = IDLE;
                resend = true;
                log.info(Texts.get("agent.connected"));
            }
            case ABSENT -> {
                control = IDLE;
                if (open) {
                    state = State.WAITING;
                }
                if (before == State.CONNECTED) {
                    log.info(Texts.get("agent.lost"));
                }
            }
            case PAIRING -> {
                control = IDLE;
                state = State.PAIRING;
                log.info(Texts.get("agent.pairing"));
            }
            case REJECTED -> {
                state = State.REJECTED;
                log.warn(Texts.get("agent.rejected"));
            }
            case BLOCKED -> {
                // O aviso vem do próprio canal (RF-145).
                control = IDLE;
                state = State.BLOCKED;
            }
            case INCOMPATIBLE -> {
                state = State.INCOMPATIBLE;
                log.warn(Texts.get("agent.incompatible", Version.full()));
            }
        }
    }

    private void handle(Message m) {
        switch (m) {
            case Message.Control c -> {
                control = c;
                // Os dados enviados também atrasam o mouse (RF-120), e o reenvio fica mais
                // rápido (Anexo A.9).
                endpoint.control(c.active());
                positionDue = true;
                if (!c.active()) {
                    returnGlow(0); // o brilho de retorno só vale durante o controle
                }
            }
            case Message.Place p -> place(p);
            case Message.GlowStyle g -> glowStyle(g);
            case Message.GlowSpot g -> glow(g);
            case Message.ReturnGlow g -> returnGlow(g.reach());
            case Message.Arrival a -> arrival(a);
            case Message.ClipboardRules r -> {
                if (clipboard != null) {
                    clipboard.received(endpoint, r);
                }
            }
            case Message.ClipboardText t -> {
                if (clipboard != null) {
                    clipboard.received(endpoint, t);
                }
            }
            case Message.FileRules f -> files(f);
            case Message.FileOffer f -> files(f);
            case Message.FileAnswer f -> files(f);
            case Message.FileData f -> files(f);
            case Message.FileCancel f -> files(f);
            default -> {
                // Mensagens do computador remoto não são esperadas daqui.
            }
        }
    }

    /** Na tela deste computador que contém o ponto; ver PortalStreak. */
    private void arrival(Message.Arrival a) {
        for (Message.ScreenInfo i : screens) {
            Box box = new Box(i.x(), i.y(), i.w(), i.h());
            if (box.contains(a.x(), a.y())) {
                desktop.arrival(a.facing(), box, new Point(a.x(), a.y()), a.rgb());
                return;
            }
        }
    }

    private void files(Message m) {
        if (files != null) {
            files.received(endpoint, m);
        }
    }

    /** O pedido é um dado: o ponto é conferido com as telas existentes (RF-130). */
    private void place(Message.Place p) {
        List<Message.ScreenInfo> current = screens;
        if (current.isEmpty()) {
            return;
        }
        Point best = null;
        double distance = Double.MAX_VALUE;
        for (Message.ScreenInfo s : current) {
            Point q =
                    new Point(
                            Math.clamp(p.x(), s.x(), s.x() + s.w() - 1),
                            Math.clamp(p.y(), s.y(), s.y() + s.h() - 1));
            double d = Math.hypot(q.x() - p.x(), q.y() - p.y());
            if (d < distance) {
                best = q;
                distance = d;
            }
        }
        desktop.moveCursor(best);
        placed = p.id();
        positionDue = true;
    }

    // ---------------------------------------------------------------- brilho na borda (RF-150)

    /** Aparência nova: o brilho aceso muda na hora, sem esperar o próximo ponto (RF-152). */
    private synchronized void glowStyle(Message.GlowStyle g) {
        glowStyle = g;
        ownGlow = null; // o próximo cálculo mostra a aparência nova
        if (glowShown && glowSpot != null && returnReach == 0) {
            glow(glowSpot);
        }
    }

    /**
     * Brilho na borda voltada para o computador local, mais forte no ponto informado: com o
     * controle local, nas telas de chegada (RF-155); durante o controle, na borda de retorno
     * inteira. O ponto é um dado: só a coordenada ao longo da borda é usada, e as telas são as
     * deste computador.
     */
    private synchronized void glow(Message.GlowSpot g) {
        if (returnReach > 0) {
            return; // o brilho de retorno é calculado aqui
        }
        glowSpot = g;
        Message.GlowStyle style = glowStyle;
        ScreenLayout layout = layout(screens);
        if (g.level() == 0 || style == null || layout == null) {
            glowOff();
            return;
        }
        Side facing = style.facing();
        glowShown = true;
        glowTime = System.nanoTime();
        desktop.glow(
                new Glow(
                        facing,
                        control.active() || style.entry() == 0
                                ? layout.returnStrips(facing.opposite())
                                : layout.entryStrips(facing.opposite(), style.entry()),
                        facing.horizontal() ? g.y() : g.x(),
                        g.level() / 255.0),
                style.look());
    }

    /**
     * Pedido do computador local: durante o controle, acender o brilho da borda de retorno a partir
     * do ponteiro deste computador, até {@code reach} pixels dela; 0 deixa de acender (RF-152).
     */
    private synchronized void returnGlow(int reach) {
        boolean was = returnReach > 0;
        returnReach = reach;
        if (was && reach == 0) {
            glowOff();
        }
    }

    /**
     * Brilho da borda de retorno com o ponteiro em {@code p}, calculado aqui: a borda e as telas
     * são as deste computador, as mesmas informadas ao computador local (RF-124).
     */
    private synchronized void ownGlow(Point p) {
        Message.GlowStyle style = glowStyle;
        if (returnReach == 0 || !control.active() || style == null) {
            return;
        }
        ScreenLayout layout = p == null ? null : layout(screens);
        Side remoteSide = style.facing().opposite();
        double strength =
                layout == null
                        ? 0
                        : Glow.stepped(layout.distanceToReturnEdge(remoteSide, p), returnReach);
        if (strength == 0) {
            glowOff();
            return;
        }
        Side facing = style.facing();
        Glow g =
                new Glow(
                        facing,
                        layout.returnStrips(remoteSide),
                        facing.horizontal() ? p.y() : p.x(),
                        strength);
        glowTime = System.nanoTime();
        if (!glowShown || !g.equals(ownGlow)) {
            glowShown = true;
            ownGlow = g;
            desktop.glow(g, style.look());
        }
    }

    private synchronized void expireGlow(long now) {
        if (glowShown && now - glowTime > GLOW_TIMEOUT) {
            glowOff();
        }
    }

    private synchronized void glowOff() {
        ownGlow = null;
        if (glowShown) {
            glowShown = false;
            desktop.glow(null, null);
        }
    }

    /** Telas deste computador como um conjunto; nulo se não formarem um válido (RF-96). */
    private static ScreenLayout layout(List<Message.ScreenInfo> list) {
        List<Screen> screens =
                list.stream()
                        .map(i -> new Screen(new Box(i.x(), i.y(), i.w(), i.h()), i.primary(), 1))
                        .toList();
        return ScreenLayout.problem(screens) == null ? new ScreenLayout(screens) : null;
    }

    private void refresh() {
        List<Message.ScreenInfo> found = desktop.screens();
        if (!found.isEmpty()) {
            screens = found;
        }
        Message.Status status = desktop.status();
        if (state != State.CONNECTED) {
            return;
        }
        if (resend) {
            resend = false;
            sentScreens = null;
            sentStatus = null;
        }
        if (!screens.isEmpty()
                && !screens.equals(sentScreens)
                && endpoint.send(new Message.Screens(screens))) {
            sentScreens = screens;
        }
        if (!status.equals(sentStatus) && endpoint.send(status)) {
            sentStatus = status;
        }
    }

    /**
     * Durante o controle, a posição vai a cada mudança, no máximo a cada 8 ms, e ao menos a cada
     * 100 ms, para que o silêncio indique um problema (RF-129). Fora dele, só as mudanças, a cada
     * 100 ms.
     */
    private void samplePosition(long now) {
        Message.Control c = control;
        if (state != State.CONNECTED || !c.positions() || now < nextSample && !positionDue) {
            return;
        }
        nextSample = now + (c.active() ? 4 : 50) * MILLI;
        Point p = desktop.cursor();
        ownGlow(p);
        boolean available = p != null;
        boolean changed = !Objects.equals(p, lastPosition) || available != lastAvailable;
        long since = now - lastPositionSent;
        if (positionDue
                || changed && since >= (c.active() ? 8 : 100) * MILLI
                || c.active() && since >= 100 * MILLI) {
            positionDue = false;
            Point sent = available ? p : new Point(0, 0);
            if (endpoint.latest(new Message.Position(sent.x(), sent.y(), placed, available))) {
                lastPositionSent = now;
                lastPosition = p;
                lastAvailable = available;
            }
        }
    }
}
