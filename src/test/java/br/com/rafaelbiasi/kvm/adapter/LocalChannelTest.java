package br.com.rafaelbiasi.kvm.adapter;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.base.EventLog;
import br.com.rafaelbiasi.kvm.channel.Endpoint;
import br.com.rafaelbiasi.kvm.channel.EndpointTest;
import br.com.rafaelbiasi.kvm.channel.Message;
import br.com.rafaelbiasi.kvm.channel.TestKeys;
import br.com.rafaelbiasi.kvm.core.Glow;
import br.com.rafaelbiasi.kvm.core.Point;
import br.com.rafaelbiasi.kvm.core.RemoteInfo;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class LocalChannelTest {
    private static final Message.Status STATUS =
            new Message.Status("Windows 11", 10, true, false, false, false);
    private static final long MILLI = 1_000_000L;

    private static Message.Screens two() {
        return new Message.Screens(
                List.of(
                        new Message.ScreenInfo(0, 0, 1920, 1080, 100, true, "DISPLAY1", ""),
                        new Message.ScreenInfo(
                                1920,
                                -360,
                                2560,
                                1440,
                                150,
                                false,
                                "DISPLAY2",
                                "Monitor (ABC0001)")));
    }

    @Test
    void informedScreensBecomeTheLayout() { // RF-123, RF-124
        RemoteInfo info = LocalChannel.info(two(), STATUS, true);
        assertEquals(
                ScreenLayout.parse("0,0,1920,1080,1,principal;1920,-360,2560,1440,1"),
                info.layout());
        assertEquals("DISPLAY2, Monitor (ABC0001), escala 150%", info.names().get(1));
        assertTrue(info.acceleration());
    }

    @Test
    void pointerSpeedGivesPixelsPerUnit() {
        assertEquals(1.0, RemoteInfo.pixelsPerUnit(10));
        assertEquals(3.5, RemoteInfo.pixelsPerUnit(20));
        Message.Status slow = new Message.Status("Windows", 6, false, false, false, false);
        assertEquals(0.5, LocalChannel.info(two(), slow, true).layout().primary().pixelsPerUnit());
    }

    @Test
    void invalidScreensKeepTheConfiguredOnes() {
        Message.Screens apart =
                new Message.Screens(
                        List.of(
                                new Message.ScreenInfo(0, 0, 1920, 1080, 100, true, "DISPLAY1", ""),
                                new Message.ScreenInfo(
                                        5000, 0, 1920, 1080, 100, false, "DISPLAY2", "")));
        assertNull(LocalChannel.info(apart, STATUS, true).layout());
    }

    /** Ponta local ligada a uma ponta remota simulada, com relógio próprio. */
    private static final class Pair {
        final List<RemoteInfo> infos = new ArrayList<>();
        final List<Point> positions = new ArrayList<>();
        final EventLog log = new EventLog();
        final LocalChannel channel;
        final EndpointTest.Side remote = new EndpointTest.Side(Endpoint.ROLE_REMOTE);
        long now = System.nanoTime();

        Pair(int baud) {
            channel =
                    new LocalChannel(
                            log,
                            new LocalChannel.Listener() {
                                @Override
                                public void changed(LocalChannel ch, RemoteInfo info) {
                                    infos.add(info);
                                }

                                @Override
                                public void position(
                                        LocalChannel ch, Point p, int placeId, boolean available) {
                                    positions.add(p);
                                }
                            },
                            baud,
                            16,
                            3_000 * MILLI,
                            TestKeys.of(Endpoint.ROLE_LOCAL),
                            null);
        }

        void run(long millis) {
            for (long i = 0; i < millis; i++) {
                now += MILLI;
                for (byte[] s; (s = channel.outgoing(now)) != null; ) {
                    remote.endpoint.receive(s, now);
                }
                for (byte[] s; (s = remote.endpoint.next(now, 63)) != null; ) {
                    channel.received(s);
                }
            }
        }
    }

    @Test
    void realPositionRequiresTheHighestSpeed() { // RF-122
        Pair slow = new Pair(9600);
        slow.run(1500);
        slow.remote.endpoint.send(two());
        slow.remote.endpoint.send(STATUS);
        slow.run(100);
        assertFalse(slow.infos.getLast().positions());
        assertTrue(slow.log.text().contains("115200"));
        Message.Control control = (Message.Control) slow.remote.messages.getFirst();
        assertFalse(control.positions());
    }

    @Test
    void controlIsReportedWithTheBlockLimit() { // RF-119, RF-120
        Pair p = new Pair(115200);
        p.run(1500);
        p.channel.controlActive(true);
        p.run(50);
        assertEquals(new Message.Control(true, true, 16), p.remote.messages.getLast());
    }

    @Test
    void returnGlowGoesOnceAfterTheLookAndOnlyIfTheProgramKnowsIt() { // RF-152
        br.com.rafaelbiasi.kvm.core.Side right = br.com.rafaelbiasi.kvm.core.Side.RIGHT;
        Glow.Look look = new Glow.Look(0x3AA0FF, 75, 12);
        Pair old = new Pair(115200);
        old.run(1500);
        assertFalse(old.channel.returnGlow(right, look, 64), "programa sem o recurso");

        Pair p = new Pair(115200);
        p.remote.endpoint =
                new Endpoint(
                        Endpoint.ROLE_REMOTE,
                        Endpoint.FEATURE_SCREENS
                                | Endpoint.FEATURE_POSITION
                                | Endpoint.FEATURE_GLOW
                                | Endpoint.FEATURE_RETURN_GLOW,
                        3_000 * MILLI,
                        TestKeys.of(Endpoint.ROLE_REMOTE),
                        p.remote);
        p.run(1500);
        assertTrue(p.channel.returnGlow(right, look, 64));
        assertTrue(p.channel.returnGlow(right, look, 64));
        p.run(50);
        p.channel.returnGlow(right, look, 0);
        p.run(50);
        List<Message> glow =
                p.remote.messages.stream()
                        .filter(m ->
                                m instanceof Message.GlowStyle || m instanceof Message.ReturnGlow)
                        .toList();
        assertEquals(
                List.of(
                        new Message.GlowStyle(right, look),
                        new Message.ReturnGlow(64),
                        new Message.ReturnGlow(0)),
                glow);
    }

    /** Telas de chegada que o computador remoto recebe com a aparência do brilho. */
    private static int entrySent(int features) {
        Pair p = new Pair(115200);
        p.remote.endpoint =
                new Endpoint(
                        Endpoint.ROLE_REMOTE,
                        features,
                        3_000 * MILLI,
                        TestKeys.of(Endpoint.ROLE_REMOTE),
                        p.remote);
        p.run(1500);
        p.channel.glow(
                br.com.rafaelbiasi.kvm.core.Side.RIGHT,
                new Glow.Look(0x3AA0FF, 75, 12),
                0b10,
                new Point(1919, 1600),
                200);
        p.run(50);
        return p.remote.messages.stream()
                .filter(Message.GlowStyle.class::isInstance)
                .map(m -> ((Message.GlowStyle) m).entry())
                .findFirst()
                .orElseThrow();
    }

    /** O que o computador remoto recebe ao pedir uma chegada destacada. */
    private static List<Message> arrivalSent(int features) {
        Pair p = new Pair(115200);
        p.remote.endpoint =
                new Endpoint(
                        Endpoint.ROLE_REMOTE,
                        features,
                        3_000 * MILLI,
                        TestKeys.of(Endpoint.ROLE_REMOTE),
                        p.remote);
        p.run(1500);
        p.channel.arrival(br.com.rafaelbiasi.kvm.core.Side.RIGHT, new Point(1919, 500), 0xFF8A1E);
        p.run(50);
        return p.remote.messages.stream().filter(Message.Arrival.class::isInstance).toList();
    }

    @Test
    void arrivalGoesOnlyIfTheProgramKnowsIt() {
        int glow = Endpoint.FEATURE_SCREENS | Endpoint.FEATURE_GLOW;
        assertEquals(List.of(), arrivalSent(glow), "programa anterior: nada vai");
        assertEquals(
                List.of(
                        new Message.Arrival(
                                br.com.rafaelbiasi.kvm.core.Side.RIGHT, 1919, 500, 0xFF8A1E)),
                arrivalSent(glow | Endpoint.FEATURE_ARRIVAL));
    }

    @Test
    void entryScreensGoWithTheGlowOnlyIfTheProgramKnowsThem() { // RF-155, RF-112
        int glow = Endpoint.FEATURE_SCREENS | Endpoint.FEATURE_GLOW;
        assertEquals(0, entrySent(glow), "programa anterior: a mensagem de antes");
        assertEquals(0b10, entrySent(glow | Endpoint.FEATURE_ENTRY_SCREENS));
    }

    @Test
    void losingTheProgramIsReportedButIsNotAFailure() { // seção 1.1
        Pair p = new Pair(115200);
        p.run(1500);
        p.remote.endpoint.send(two());
        p.remote.endpoint.send(STATUS);
        p.run(100);
        assertNotNull(p.infos.getLast());
        p.remote.endpoint =
                new Endpoint(
                        Endpoint.ROLE_REMOTE,
                        0,
                        3_000 * MILLI,
                        TestKeys.of(Endpoint.ROLE_REMOTE),
                        p.remote); // encerrado à força
        p.now += 4_000 * MILLI;
        p.channel.outgoing(p.now);
        assertNull(p.infos.getLast());
        assertFalse(p.log.text().contains("FALHA"));
    }
}
