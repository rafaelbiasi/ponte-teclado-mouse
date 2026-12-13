package br.com.rafaelbiasi.kvm.adapter;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.base.Version;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.channel.Pairing;
import br.com.rafaelbiasi.kvm.clipboard.ClipboardSync;
import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Point;
import br.com.rafaelbiasi.kvm.core.RemoteChannel;
import br.com.rafaelbiasi.kvm.core.RemoteInfo;
import br.com.rafaelbiasi.kvm.core.Screen;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import br.com.rafaelbiasi.kvm.core.Side;
import br.com.rafaelbiasi.kvm.files.FileTransfer;
import br.com.rafaelbiasi.kvm.i18n.Labeled;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import java.util.ArrayList;
import java.util.List;

/**
 * Ponta do canal no computador local, ligada a uma conexão com o adaptador. Recebe os dados pela
 * thread da conexão e entrega as informações do computador remoto ao ouvinte, que não pode esperar.
 */
public final class LocalChannel implements AdapterLink.DataChannel, RemoteChannel {
    public enum Status implements Labeled {
        ABSENT,
        WAITING,
        CONNECTED,
        PAIRING,
        REJECTED,
        INCOMPATIBLE,
        BLOCKED,
        REFUSED,
        CLOSED
    }

    /** Chamado pela thread da conexão. */
    public interface Listener {
        /** {@code info} nulo: o programa do computador remoto não está mais disponível. */
        void changed(LocalChannel channel, RemoteInfo info);

        void position(LocalChannel channel, Point p, int placeId, boolean available);
    }

    /** A posição real exige esta velocidade (RF-122). */
    public static final int POSITION_BAUD = 115200;

    private final EventLog log;
    private final Listener listener;
    private final int baud;
    private final int block;
    private final ClipboardSync clipboard;
    private final FileTransfer files;
    private final Endpoint endpoint;

    private volatile Status status = Status.ABSENT;
    private volatile boolean control;
    private volatile Message.Screens screens;
    private volatile Message.Status remoteStatus;
    private volatile RemoteInfo info;

    /** Borda e cor do brilho já enviadas nesta conexão (RF-150). */
    private volatile Message.GlowStyle glowStyle;

    /** Telas de chegada do último brilho pedido (RF-155). */
    private volatile int glowEntry;

    /** Alcance do brilho de retorno já informado nesta conexão; 0 sem ele (RF-152). */
    private volatile int returnReach;

    private boolean slowWarned;
    private boolean invalidWarned;
    private int nextPlace;

    /**
     * {@code block}: maior bloco durante o controle (RF-119). {@code pairing}: identidade deste
     * computador e a do pareado (RF-142). {@code clipboard}: nulo sem a área de transferência.
     */
    public LocalChannel(
            EventLog log,
            Listener listener,
            int baud,
            int block,
            long absenceNanos,
            Pairing pairing,
            ClipboardSync clipboard) {
        this(log, listener, baud, block, absenceNanos, pairing, clipboard, null);
    }

    /** {@code files}: nulo sem o envio de arquivos (RF-158). */
    public LocalChannel(
            EventLog log,
            Listener listener,
            int baud,
            int block,
            long absenceNanos,
            Pairing pairing,
            ClipboardSync clipboard,
            FileTransfer files) {
        this.log = log;
        this.listener = listener;
        this.baud = baud;
        this.block = block;
        this.clipboard = clipboard;
        this.files = files;
        endpoint =
                new Endpoint(
                        Endpoint.ROLE_LOCAL,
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
                            public void stateChanged(Endpoint.State state, int features) {
                                LocalChannel.this.stateChanged(state, features);
                            }

                            @Override
                            public void received(Message message) {
                                LocalChannel.this.received(message);
                            }

                            @Override
                            public void warning(String text) {
                                log.warn(text);
                            }
                        });
    }

    public Status status() {
        return status;
    }

    public RemoteInfo info() {
        return info;
    }

    /** Pareamento em andamento, ou nulo (RF-142). */
    public Endpoint.PairingRequest pairingRequest() {
        return endpoint.pairingRequest();
    }

    /** Resposta do usuário ao código mostrado. */
    public void confirmPairing(String code, boolean accept) {
        endpoint.confirmPairing(code, accept);
    }

    /** A posição real pode ser usada nesta conexão. */
    public boolean positions() {
        return (endpoint.features() & Endpoint.FEATURE_POSITION) != 0 && baud >= POSITION_BAUD;
    }

    // ---------------------------------------------------------------- protocolo

    private void stateChanged(Endpoint.State state, int features) {
        Status before = status;
        if (clipboard != null) {
            if (state == Endpoint.State.CONNECTED) {
                clipboard.connected(endpoint, features);
            } else {
                clipboard.disconnected(endpoint);
            }
        }
        if (files != null) {
            if (state == Endpoint.State.CONNECTED) {
                files.connected(endpoint, features);
            } else {
                files.disconnected(endpoint);
            }
        }
        switch (state) {
            case CONNECTED -> {
                status = Status.WAITING;
                screens = null;
                remoteStatus = null;
                glowStyle = null;
                returnReach = 0;
                log.info(Texts.get("channel.found"));
                endpoint.control(control);
                sendControl();
                if ((endpoint.features() & Endpoint.FEATURE_POSITION) != 0
                        && baud < POSITION_BAUD
                        && !slowWarned) {
                    slowWarned = true;
                    log.warn(Texts.get("channel.slow", POSITION_BAUD));
                }
            }
            case ABSENT -> {
                status = Status.ABSENT;
                if (before == Status.CONNECTED || before == Status.WAITING) {
                    log.info(Texts.get("channel.lost"));
                }
                lose();
            }
            case PAIRING -> {
                status = Status.PAIRING;
                log.info(Texts.get("channel.pairing"));
                lose();
            }
            case REJECTED -> {
                status = Status.REJECTED;
                log.warn(Texts.get("channel.rejected"));
                lose();
            }
            case BLOCKED -> {
                // O aviso vem do próprio canal (RF-145).
                status = Status.BLOCKED;
                lose();
            }
            case INCOMPATIBLE -> {
                status = Status.INCOMPATIBLE;
                log.warn(Texts.get("channel.incompatible", Version.full()));
                lose();
            }
        }
    }

    private void received(Message m) {
        switch (m) {
            case Message.Screens s -> {
                screens = s;
                publish();
            }
            case Message.Status s -> {
                remoteStatus = s;
                publish();
            }
            case Message.Position p -> {
                if (info != null) {
                    listener.position(this, new Point(p.x(), p.y()), p.placeId(), p.available());
                }
            }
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
                // Mensagens do computador local não são esperadas daqui.
            }
        }
        if (endpoint.invalid() > 0 && !invalidWarned) {
            invalidWarned = true;
            log.warn(Texts.get("channel.invalid"));
        }
    }

    private void files(Message m) {
        if (files != null) {
            files.received(endpoint, m);
        }
    }

    private void publish() {
        Message.Screens s = screens;
        Message.Status st = remoteStatus;
        if (s == null || st == null || status == Status.CLOSED) {
            return;
        }
        RemoteInfo next = info(s, st, positions());
        if (!next.equals(info)) {
            boolean first = info == null;
            info = next;
            status = Status.CONNECTED;
            if (first) {
                log.info(Texts.get("channel.remote", describe(next)));
            }
            listener.changed(this, next);
        }
    }

    static RemoteInfo info(Message.Screens s, Message.Status st, boolean positions) {
        double ppu = Math.clamp(RemoteInfo.pixelsPerUnit(st.speed()), 0.1, 10);
        List<Screen> list = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Message.ScreenInfo i : s.screens()) {
            list.add(new Screen(new Box(i.x(), i.y(), i.w(), i.h()), i.primary(), ppu));
            names.add(
                    i.name()
                            + (i.monitor().isEmpty() ? "" : ", " + i.monitor())
                            + Texts.get("channel.scale", i.scale()));
        }
        ScreenLayout layout = ScreenLayout.problem(list) == null ? new ScreenLayout(list) : null;
        return new RemoteInfo(
                layout,
                names,
                st.system(),
                st.speed(),
                st.acceleration(),
                st.ease(),
                st.locked(),
                st.absoluteAll(),
                positions);
    }

    /** Resumo para a interface. */
    public static String describe(RemoteInfo i) {
        int count = i.names().size();
        return Texts.get(
                "channel.describe",
                i.system().isEmpty() ? Texts.get("channel.unknownSystem") : i.system(),
                Texts.get(count == 1 ? "channel.oneScreen" : "channel.screens", count),
                i.locked() ? Texts.get("channel.locked") : "",
                Texts.get(i.positions() ? "channel.realPosition" : "channel.estimatedPosition"));
    }

    private void lose() {
        boolean had = info != null;
        info = null;
        screens = null;
        remoteStatus = null;
        if (had
                || status == Status.INCOMPATIBLE
                || status == Status.REFUSED
                || status == Status.CLOSED) {
            listener.changed(this, null);
        }
    }

    private void sendControl() {
        endpoint.send(new Message.Control(control, positions(), block));
    }

    // ---------------------------------------------------------------- AdapterLink.DataChannel

    @Override
    public void received(byte[] data) {
        endpoint.receive(data, System.nanoTime());
    }

    @Override
    public byte[] outgoing(long now) {
        // Durante o controle, blocos pequenos, para não atrasar o mouse (RF-119).
        return endpoint.next(now, control ? block : Ch9329.MAX_CHANNEL_DATA);
    }

    @Override
    public boolean active() {
        return endpoint.state() == Endpoint.State.CONNECTED;
    }

    @Override
    public void refused(String reason) {
        status = Status.REFUSED;
        if (clipboard != null) {
            clipboard.disconnected(endpoint);
        }
        if (files != null) {
            files.disconnected(endpoint);
        }
        log.warn(Texts.get("channel.refused", reason));
        lose();
    }

    @Override
    public void closed() {
        status = Status.CLOSED;
        if (clipboard != null) {
            clipboard.disconnected(endpoint);
        }
        if (files != null) {
            files.disconnected(endpoint);
        }
        lose();
    }

    // ---------------------------------------------------------------- RemoteChannel

    @Override
    public int place(Point p) {
        nextPlace = nextPlace % 255 + 1;
        endpoint.send(new Message.Place(nextPlace, p.x(), p.y()));
        return nextPlace;
    }

    @Override
    public void controlActive(boolean active) {
        if (control != active) {
            control = active;
            // Os dados do computador local também atrasam o mouse (RF-120), e o reenvio fica mais
            // rápido (Anexo A.9).
            endpoint.control(active);
            sendControl();
        }
    }

    @Override
    public void glow(Side facing, Glow.Look look, int entry, Point spot, int level) {
        if ((endpoint.features() & Endpoint.FEATURE_GLOW) == 0) {
            return;
        }
        glowEntry = entry;
        if (level > 0) {
            sendStyle(facing, look);
        }
        endpoint.latest(new Message.GlowSpot(spot.x(), spot.y(), level));
    }

    @Override
    public boolean returnGlow(Side facing, Glow.Look look, int reach) {
        if ((endpoint.features() & Endpoint.FEATURE_RETURN_GLOW) == 0) {
            return false;
        }
        if (reach > 0) {
            sendStyle(facing, look); // antes do alcance, na mesma sequência
        }
        if (reach != returnReach && endpoint.send(new Message.ReturnGlow(reach))) {
            returnReach = reach;
        }
        return true;
    }

    @Override
    public void arrival(Side facing, Point at, int rgb) {
        if ((endpoint.features() & Endpoint.FEATURE_ARRIVAL) != 0) {
            endpoint.send(new Message.Arrival(facing, at.x(), at.y(), rgb));
        }
    }

    /**
     * As telas de chegada vão junto, se o computador remoto as conhece (RF-112 e RF-155); sem elas,
     * ele acende a borda de retorno inteira.
     */
    private void sendStyle(Side facing, Glow.Look look) {
        int entry =
                (endpoint.features() & Endpoint.FEATURE_ENTRY_SCREENS) != 0
                        ? glowEntry & 0xFFFF
                        : 0;
        Message.GlowStyle style = new Message.GlowStyle(facing, look, entry);
        if (!style.equals(glowStyle) && endpoint.send(style)) {
            glowStyle = style;
        }
    }
}
