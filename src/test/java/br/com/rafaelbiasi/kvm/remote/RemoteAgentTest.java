package br.com.rafaelbiasi.kvm.remote;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.channel.TestKeys;
import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Point;
import br.com.rafaelbiasi.kvm.core.Side;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * O programa do computador remoto, com o adaptador e o sistema simulados e a ponta local do canal.
 */
class RemoteAgentTest {
    private static final List<Message.ScreenInfo> SCREENS =
            List.of(
                    new Message.ScreenInfo(0, 0, 1920, 1080, 100, true, "DISPLAY1", ""),
                    new Message.ScreenInfo(1920, 0, 2560, 1440, 150, false, "DISPLAY2", ""));
    private static final Message.Status STATUS =
            new Message.Status("Windows 11", 10, true, false, false, false);

    private final BlockingQueue<byte[]> toAgent = new LinkedBlockingQueue<>();
    private final BlockingQueue<byte[]> fromAgent = new LinkedBlockingQueue<>();
    private final List<Point> moved = new CopyOnWriteArrayList<>();
    private final List<Message> received = new CopyOnWriteArrayList<>();
    private volatile Point cursor = new Point(100, 100);

    /** Brilho mostrado, com a cor; nulo se apagado. */
    private volatile Glow glow;

    private volatile Glow.Look glowLook;

    /** Chegadas destacadas: a borda, a tela e o ponto. */
    private final List<List<Object>> arrivals = new CopyOnWriteArrayList<>();

    private volatile boolean running = true;

    private final RemoteAgent.Port port =
            new RemoteAgent.Port() {
                @Override
                public void open() {}

                @Override
                public byte[] read() throws java.io.IOException {
                    try {
                        return toAgent.poll(20, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException e) {
                        throw new java.io.IOException("interrompido");
                    }
                }

                @Override
                public void write(byte[] data) {
                    fromAgent.add(data);
                }

                @Override
                public void close() {}

                @Override
                public String description() {
                    return "adaptador simulado";
                }
            };

    private final RemoteAgent.Desktop desktop =
            new RemoteAgent.Desktop() {
                @Override
                public List<Message.ScreenInfo> screens() {
                    return SCREENS;
                }

                @Override
                public Message.Status status() {
                    return STATUS;
                }

                @Override
                public Point cursor() {
                    return cursor;
                }

                @Override
                public void moveCursor(Point p) {
                    moved.add(p);
                    cursor = p;
                }

                @Override
                public void glow(Glow g, Glow.Look look) {
                    glow = g;
                    glowLook = look;
                }

                @Override
                public void arrival(Side facing, Box screen, Point at, int rgb) {
                    arrivals.add(List.of(facing, screen, at, rgb));
                }
            };

    private final Endpoint local =
            new Endpoint(
                    Endpoint.ROLE_LOCAL,
                    Endpoint.FEATURE_SCREENS
                            | Endpoint.FEATURE_POSITION
                            | Endpoint.FEATURE_GLOW
                            | Endpoint.FEATURE_RETURN_GLOW,
                    3_000_000_000L,
                    TestKeys.of(Endpoint.ROLE_LOCAL),
                    new Endpoint.Listener() {
                        @Override
                        public void stateChanged(Endpoint.State state, int features) {}

                        @Override
                        public void received(Message message) {
                            received.add(message);
                        }
                    });
    private final RemoteAgent agent =
            new RemoteAgent(
                    port,
                    desktop,
                    new EventLog(),
                    3_000_000_000L,
                    TestKeys.of(Endpoint.ROLE_REMOTE));
    private Thread pump;

    @BeforeEach
    void start() {
        agent.start();
        pump =
                Thread.ofPlatform()
                        .daemon()
                        .start(() -> {
                            while (running) {
                                long now = System.nanoTime();
                                for (byte[] s; (s = fromAgent.poll()) != null; ) {
                                    local.receive(s, now);
                                }
                                for (byte[] s; (s = local.next(now, 63)) != null; ) {
                                    toAgent.add(s);
                                }
                                try {
                                    Thread.sleep(1);
                                } catch (InterruptedException e) {
                                    return;
                                }
                            }
                        });
        until(() ->
                agent.state() == RemoteAgent.State.CONNECTED
                        && local.state() == Endpoint.State.CONNECTED);
    }

    @AfterEach
    void stop() {
        running = false;
        agent.stop();
    }

    private static void until(BooleanSupplier condition) {
        long end = System.nanoTime() + 5_000_000_000L;
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, "tempo esgotado");
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
    }

    private List<Message.Position> positions() {
        return received.stream()
                .filter(Message.Position.class::isInstance)
                .map(Message.Position.class::cast)
                .toList();
    }

    @Test
    void screensAndSettingsAreSentOnConnection() { // RF-123
        until(() -> received.contains(new Message.Screens(SCREENS)) && received.contains(STATUS));
    }

    @Test
    void positionsAreSentOnlyWhenAsked() throws Exception { // RF-122, RF-127
        Thread.sleep(300);
        assertTrue(positions().isEmpty());
        local.send(new Message.Control(true, true, 16));
        until(() -> !positions().isEmpty());
        cursor = new Point(500, 600);
        until(() -> positions().getLast().equals(new Message.Position(500, 600, 0, true)));
        assertEquals(RemoteAgent.State.CONNECTED, agent.state());
        assertTrue(agent.controlActive());
    }

    @Test
    void unavailablePositionIsReported() { // RF-129
        local.send(new Message.Control(true, true, 16));
        cursor = null;
        until(() -> !positions().isEmpty() && !positions().getLast().available());
    }

    @Test
    void placeIsLimitedToTheExistingScreens() { // RF-130
        until(() -> !agent.screens().isEmpty());
        local.send(new Message.Control(true, true, 16));
        local.send(new Message.Place(7, 99_999, 500));
        until(() -> !moved.isEmpty());
        assertEquals(new Point(1920 + 2560 - 1, 500), moved.getFirst());
        until(() -> !positions().isEmpty() && positions().getLast().placeId() == 7);
    }

    @Test
    void glowLightsTheReturnEdgeStrongestAtTheInformedPoint() { // RF-150, RF-152
        until(() -> !agent.screens().isEmpty());
        // A tela da direita tem a borda voltada para o computador local; a da esquerda fica atrás.
        local.send(new Message.GlowStyle(Side.RIGHT, new Glow.Look(0x112233, 40, 30)));
        until(() -> {
            local.latest(new Message.GlowSpot(4479, 700, 255));
            return glow != null;
        });
        assertEquals(Side.RIGHT, glow.side());
        assertEquals(List.of(new Glow.Strip(1920 + 2560 - 1, 0, 1440)), glow.strips());
        assertEquals(700, glow.spot());
        assertEquals(1.0, glow.strength());
        assertEquals(new Glow.Look(0x112233, 40, 30), glowLook);
        local.latest(new Message.GlowSpot(0, 0, 0));
        until(() -> glow == null);
    }

    @Test
    void arrivalShowsOnTheScreenWithThePoint() {
        until(() -> !agent.screens().isEmpty());
        local.send(new Message.Arrival(Side.RIGHT, 99_999, 700, 0xFF8A1E)); // fora das telas
        local.send(new Message.Arrival(Side.RIGHT, 4479, 700, 0xFF8A1E));
        until(() -> !arrivals.isEmpty());
        assertEquals(
                List.of(
                        List.of(
                                Side.RIGHT,
                                new Box(1920, 0, 2560, 1440),
                                new Point(4479, 700),
                                0xFF8A1E)),
                arrivals);
    }

    @Test
    void glowLightsOnlyTheEntryScreens() { // RF-155, RF-150
        until(() -> !agent.screens().isEmpty());
        // Só a tela da esquerda, atrás da outra, é de chegada: brilha a borda dela.
        local.send(new Message.GlowStyle(Side.RIGHT, new Glow.Look(0x112233, 40, 30), 0b01));
        until(() -> {
            local.latest(new Message.GlowSpot(1919, 700, 255));
            return glow != null;
        });
        assertEquals(List.of(new Glow.Strip(1919, 0, 1080)), glow.strips());
    }

    @Test
    void aNewLookChangesTheLitGlowAtOnce() { // RF-152
        until(() -> !agent.screens().isEmpty());
        local.send(new Message.GlowStyle(Side.RIGHT, new Glow.Look(0x112233, 40, 30)));
        until(() -> {
            local.latest(new Message.GlowSpot(4479, 700, 255));
            return glow != null;
        });
        Glow.Look changed = new Glow.Look(0xFF0000, 90, 60);
        local.send(new Message.GlowStyle(Side.RIGHT, changed));
        until(() -> changed.equals(glowLook));
        assertEquals(700, glow.spot(), "no mesmo ponto, sem um ponto novo");
    }

    @Test
    void glowGoesOutByItselfWhenTheLocalComputerStopsRepeatingIt() { // RF-150
        until(() -> !agent.screens().isEmpty());
        local.send(new Message.GlowStyle(Side.RIGHT, new Glow.Look(0x3AA0FF, 75, 12)));
        until(() -> {
            local.latest(new Message.GlowSpot(4479, 100, 128));
            return glow != null;
        });
        long shown = System.nanoTime();
        until(() -> glow == null);
        assertTrue(System.nanoTime() - shown >= 400_000_000L);
    }

    /** Controle em uso, com o brilho de retorno calculado aqui, até 64 px da borda (RF-152). */
    private void glowItself() {
        until(() -> !agent.screens().isEmpty());
        local.send(new Message.Control(true, true, 16));
        local.send(new Message.GlowStyle(Side.RIGHT, new Glow.Look(0x112233, 40, 30)));
        local.send(new Message.ReturnGlow(64));
    }

    @Test
    void duringControlTheReturnEdgeGlowsFromThisComputersOwnPointer() { // RF-152, CA-46
        cursor = new Point(4479 - 16, 700);
        glowItself();
        until(() -> glow != null);
        assertEquals(new Glow(Side.RIGHT, List.of(new Glow.Strip(4479, 0, 1440)), 700, 0.75), glow);
        assertEquals(new Glow.Look(0x112233, 40, 30), glowLook);
        cursor = new Point(4479, 300);
        until(() -> glow != null && glow.spot() == 300 && glow.strength() == 1.0);
        cursor = new Point(4479 - 100, 300);
        until(() -> glow == null);
        cursor = new Point(4479 - 8, 900);
        until(() -> glow != null && glow.spot() == 900);
        local.send(new Message.ReturnGlow(0));
        until(() -> glow == null);
    }

    @Test
    void ownReturnGlowStaysLitWithoutRepetitionAndIgnoresSpots() throws Exception { // RF-152
        cursor = new Point(4479, 700);
        glowItself();
        until(() -> glow != null);
        local.latest(new Message.GlowSpot(4479, 100, 255));
        Thread.sleep(700); // mais que os 0,5 s em que um ponto se apaga sozinho
        assertNotNull(glow);
        assertEquals(700, glow.spot(), "o ponto informado não vale");
    }

    @Test
    void ownReturnGlowGoesOutWhenControlEnds() { // RF-150, RF-152
        cursor = new Point(4479, 700);
        glowItself();
        until(() -> glow != null);
        local.send(new Message.Control(false, false, 16));
        until(() -> glow == null);
    }
}
