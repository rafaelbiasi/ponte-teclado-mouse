package br.com.rafaelbiasi.kvm.channel;

import br.com.rafaelbiasi.kvm.EventLog;
import br.com.rafaelbiasi.kvm.Version;
import br.com.rafaelbiasi.kvm.adapter.AdapterLink;
import br.com.rafaelbiasi.kvm.adapter.Ch9329;
import br.com.rafaelbiasi.kvm.clipboard.ClipboardSync;
import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.Point;
import br.com.rafaelbiasi.kvm.core.RemoteChannel;
import br.com.rafaelbiasi.kvm.core.RemoteInfo;
import br.com.rafaelbiasi.kvm.core.Screen;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * Ponta do canal no computador local, ligada a uma conexão com o adaptador. Recebe os dados pela
 * thread da conexão e entrega as informações do computador remoto ao ouvinte, que não pode esperar.
 */
public final class LocalChannel implements AdapterLink.DataChannel, RemoteChannel {
    public enum Status {
        ABSENT("Ausente"),
        WAITING("Conectado, aguardando as informações"),
        CONNECTED("Conectado"),
        PAIRING("Pareamento: confira o código nos dois computadores"),
        REJECTED(
                "Pareamento recusado; reinicie o programa do computador remoto para tentar de novo"),
        INCOMPATIBLE("Versão incompatível"),
        BLOCKED(
                "Desativado por dados com marca inválida; reconecte o adaptador para tentar de novo"),
        REFUSED("Recusado pelo adaptador"),
        CLOSED("Sem conexão");

        public final String label;

        Status(String label) {
            this.label = label;
        }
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
    private final Endpoint endpoint;

    private volatile Status status = Status.ABSENT;
    private volatile boolean control;
    private volatile Message.Screens screens;
    private volatile Message.Status remoteStatus;
    private volatile RemoteInfo info;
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
        this.log = log;
        this.listener = listener;
        this.baud = baud;
        this.block = block;
        this.clipboard = clipboard;
        endpoint =
                new Endpoint(
                        Endpoint.ROLE_LOCAL,
                        Endpoint.FEATURE_SCREENS
                                | Endpoint.FEATURE_POSITION
                                | (clipboard != null ? Endpoint.FEATURE_CLIPBOARD : 0),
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
        switch (state) {
            case CONNECTED -> {
                status = Status.WAITING;
                screens = null;
                remoteStatus = null;
                log.info("Programa do computador remoto encontrado.");
                endpoint.bulkInterval(control ? Endpoint.CONTROL_BULK_NANOS : 0);
                sendControl();
                if ((endpoint.features() & Endpoint.FEATURE_POSITION) != 0
                        && baud < POSITION_BAUD
                        && !slowWarned) {
                    slowWarned = true;
                    log.warn(
                            "A posição real do ponteiro exige a velocidade "
                                    + POSITION_BAUD
                                    + "; altere-a em Velocidade do adaptador.");
                }
            }
            case ABSENT -> {
                status = Status.ABSENT;
                if (before == Status.CONNECTED || before == Status.WAITING) {
                    log.info(
                            "O programa do computador remoto deixou de responder; teclado e mouse continuam.");
                }
                lose();
            }
            case PAIRING -> {
                status = Status.PAIRING;
                log.info(
                        "O programa do computador remoto pede pareamento: confira se o código é o "
                                + "mesmo nos dois computadores.");
                lose();
            }
            case REJECTED -> {
                status = Status.REJECTED;
                log.warn(
                        "Pareamento recusado: o canal não será usado com o programa que se "
                                + "apresentou. Teclado e mouse continuam funcionando.");
                lose();
            }
            case BLOCKED -> {
                // O aviso vem do próprio canal (RF-145).
                status = Status.BLOCKED;
                lose();
            }
            case INCOMPATIBLE -> {
                status = Status.INCOMPATIBLE;
                log.warn(
                        "O programa do computador remoto tem uma versão incompatível com esta, "
                                + Version.FULL
                                + "; o canal fica desativado. Teclado e mouse continuam funcionando.");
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
            default -> {
                // Mensagens do computador local não são esperadas daqui.
            }
        }
        if (endpoint.invalid() > 0 && !invalidWarned) {
            invalidWarned = true;
            log.warn("Dados inválidos recebidos pelo canal foram descartados.");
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
                log.info("Computador remoto: " + describe(next) + ".");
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
                            + ", escala "
                            + i.scale()
                            + "%");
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
        return (i.system().isEmpty() ? "sistema desconhecido" : i.system())
                + ", "
                + count
                + (count == 1 ? " tela" : " telas")
                + (i.locked() ? ", sessão bloqueada" : "")
                + (i.positions() ? ", posição real" : ", posição estimada");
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
        log.warn(
                "O adaptador não aceita o envio de dados ao computador remoto; o canal não será usado. "
                        + reason);
        lose();
    }

    @Override
    public void closed() {
        status = Status.CLOSED;
        if (clipboard != null) {
            clipboard.disconnected(endpoint);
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
            // Os dados do computador local também atrasam o mouse (RF-120).
            endpoint.bulkInterval(active ? Endpoint.CONTROL_BULK_NANOS : 0);
            sendControl();
        }
    }
}
