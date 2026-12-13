package br.com.rafaelbiasi.kvm.adapter;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.EventLog;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.core.Controller;
import br.com.rafaelbiasi.kvm.core.MotionTimes;
import br.com.rafaelbiasi.kvm.core.Report;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class AdapterLinkTest {
    /** Adaptador simulado. */
    static final class Fake implements Transport {
        final List<byte[]> received = new CopyOnWriteArrayList<>();
        volatile boolean silent;
        volatile boolean usb = true;
        volatile int refuse = -1;
        volatile int delay;
        volatile boolean closed;

        /** Envia a situação antes de cada resposta, como ao mudar uma luz do teclado. */
        volatile boolean lightsChange;

        /** A resposta deste comando só chega junto com a do seguinte. */
        volatile int late = -1;

        /** Dados enviados ao computador remoto pelo canal. */
        final List<byte[]> channelSent = new CopyOnWriteArrayList<>();

        /**
         * As respostas dos blocos do canal ficam retidas e só chegam, em ordem, antes da resposta
         * do próximo comando de outro tipo.
         */
        volatile boolean holdChannel;

        /** Quantas das próximas respostas de blocos do canal se perdem. */
        volatile int dropChannel;

        private byte[] held = {};

        private byte[] lateReply = {};
        private final java.io.ByteArrayOutputStream incoming = new java.io.ByteArrayOutputStream();

        @Override
        public void open() {}

        @Override
        public void setBaud(int baud) {}

        /** Bytes vindos do adaptador sem pedido, como os dados do canal. */
        synchronized void inject(byte[] bytes) {
            incoming.writeBytes(bytes);
        }

        /** Quadro {@code 87} com dados do computador remoto. */
        void fromRemote(byte[] data) {
            inject(Ch9329.frame(0, 0x87, data));
        }

        @Override
        public void write(byte[] f) {
            received.add(f);
            int command = f[3];
            if (command == Ch9329.CHANNEL_SEND) {
                channelSent.add(Arrays.copyOfRange(f, 5, f.length - 1));
            }
            byte[] reply;
            byte[] data =
                    switch (command) {
                        case Ch9329.GET_INFO ->
                                new byte[] {0x38, (byte) (usb ? 1 : 0), 2, 0, 0, 0, 0, 0};
                        case Ch9329.GET_CONFIG -> Ch9329.withBaud(new byte[50], 9600);
                        default -> new byte[] {0};
                    };
            reply =
                    command == refuse
                            ? Ch9329.frame(0, command | 0xC0, (byte) 0xE5)
                            : Ch9329.frame(0, command | 0x80, data);
            if (lightsChange) {
                reply = join(Ch9329.frame(0, 0x81, new byte[] {0x38, 1, 5, 0, 0, 0, 0, 0}), reply);
            }
            if (command == Ch9329.CHANNEL_SEND && dropChannel > 0) {
                dropChannel--;
            } else if (command == Ch9329.CHANNEL_SEND && holdChannel) {
                held = join(held, reply);
            } else if (command == late) {
                late = -1;
                lateReply = reply;
            } else if (command != Ch9329.CHANNEL_SEND && held.length > 0) {
                inject(join(held, join(lateReply, reply)));
                held = new byte[0];
                lateReply = new byte[0];
            } else {
                inject(join(lateReply, reply));
                lateReply = new byte[0];
            }
        }

        private static byte[] join(byte[] a, byte[] b) {
            byte[] both = Arrays.copyOf(a, a.length + b.length);
            System.arraycopy(b, 0, both, a.length, b.length);
            return both;
        }

        @Override
        public int read(byte[] buffer, int timeout) {
            boolean empty;
            synchronized (this) {
                empty = incoming.size() == 0;
            }
            try {
                Thread.sleep(silent || empty ? timeout : delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return poll(buffer);
        }

        @Override
        public synchronized int poll(byte[] buffer) {
            if (silent) {
                return 0;
            }
            byte[] all = incoming.toByteArray();
            int n = Math.min(all.length, buffer.length);
            System.arraycopy(all, 0, buffer, 0, n);
            incoming.reset();
            incoming.write(all, n, all.length - n);
            return n;
        }

        @Override
        public void discardInput() {}

        @Override
        public void close() {
            closed = true;
        }

        List<byte[]> of(int command) {
            return received.stream().filter(f -> f[3] == command).toList();
        }
    }

    private final Fake fake = new Fake();
    private final CompletableFuture<String> failure = new CompletableFuture<>();
    private final EventLog log = new EventLog();
    private final AdapterLink link =
            new AdapterLink(
                    fake,
                    new AdapterLink.Options(0, 200, 100, 128, 127),
                    Controller.initialReports(new Settings(null)),
                    log,
                    (l, reason) -> failure.complete(reason));

    @AfterEach
    void close() {
        link.close();
    }

    private void connect() throws Exception {
        link.start().ready().get(2, TimeUnit.SECONDS);
    }

    private void drain() throws Exception {
        while (link.pending() > 0) {
            Thread.sleep(5);
        }
        Thread.sleep(50 + fake.delay);
    }

    private static String frame(Report r) {
        return HexFormat.of().formatHex(Ch9329.frame(0, Ch9329.command(r), Ch9329.data(r)));
    }

    @Test
    void framesMatchTheManual() {
        assertEquals("57ab000208000004000000000010", frame(new Report.Keyboard(0, List.of(4))));
        assertEquals("57ab000304020400000f", frame(new Report.Media(4)));
        assertEquals(
                "57ab00040702004001150200" + "67",
                frame(new Report.Absolute(320, 533, 0, 0, false)));
        assertEquals("57ab0005050100fd00000a", frame(new Report.Relative(-3, 0, 0, 0, false)));
        byte[] config = Ch9329.withBaud(new byte[50], 57600);
        assertEquals("0000e100", HexFormat.of().formatHex(config, 3, 7));
        assertEquals(57600, Ch9329.baudOf(config));
    }

    @Test
    void confirmsAdapterUsbAndNeutralState() throws Exception { // RF-03
        connect();
        assertTrue(link.healthy());
        assertEquals(
                List.of(1, 2, 3, 5, 4),
                fake.received.subList(0, 5).stream().map(f -> (int) f[3]).toList());
        assertEquals(2, link.leds());
    }

    @Test
    void silentDeviceReceivesOnlyTheStatusQuery() { // RF-11
        fake.silent = true;
        assertThrows(ExecutionException.class, this::connect);
        link.finished().join();
        assertEquals(
                List.of(Ch9329.GET_INFO), fake.received.stream().map(f -> (int) f[3]).toList());
    }

    @Test
    void missingUsbIsReported() { // CA-02
        fake.usb = false;
        ExecutionException e = assertThrows(ExecutionException.class, this::connect);
        assertEquals(AdapterException.Cause.NO_USB, ((AdapterException) e.getCause()).cause);
        assertFalse(link.send(List.of(Report.Keyboard.NEUTRAL)));
    }

    @Test
    void silenceIsAFailureAndQueueIsDiscarded() throws Exception { // RF-73, RF-75
        connect();
        fake.silent = true;
        link.send(List.of(new Report.Keyboard(0, List.of(4)), new Report.Keyboard(0, List.of(5))));
        assertNotNull(failure.get(2, TimeUnit.SECONDS));
        link.finished().get(2, TimeUnit.SECONDS);
        assertTrue(fake.of(Ch9329.KEYBOARD).stream().noneMatch(f -> f[7] == 5));
        assertTrue(fake.closed);
    }

    @Test
    void refusedMediaIsNotAFailure() throws Exception { // RF-47
        fake.refuse = Ch9329.MEDIA;
        connect();
        link.send(List.of(new Report.Media(1)));
        drain();
        assertTrue(link.healthy());
        assertFalse(failure.isDone());
    }

    @Test
    void lockLightChangeIsNotAFailure() throws Exception { // RF-49, A.4
        connect();
        fake.lightsChange = true;
        link.send(List.of(new Report.Keyboard(0, List.of(0x53)), Report.Keyboard.NEUTRAL));
        drain();
        Thread.sleep(150);
        assertTrue(link.healthy());
        assertFalse(failure.isDone());
        assertEquals(5, link.leds());
    }

    @Test
    void overflowIsAFailure() throws Exception { // RF-73
        connect();
        fake.delay = 50;
        for (int i = 0; i < 200; i++) {
            link.send(List.of(new Report.Keyboard(i & 1, List.of())));
        }
        assertTrue(failure.get(2, TimeUnit.SECONDS).contains("128"));
    }

    @Test
    void measuresMotionIntervalsOnlyWhileTheMouseKeepsMoving() throws Exception { // RF-133
        connect();
        for (int burst = 0; burst < 2; burst++) {
            long end = System.nanoTime() + 600_000_000L;
            while (System.nanoTime() < end) {
                link.send(List.of(new Report.Relative(1, 0, 0, 0, true)));
                Thread.yield();
            }
            drain();
            Thread.sleep(300); // o mouse parou: a pausa não é um intervalo entre movimentos
        }
        MotionTimes.Summary s = link.takeMotionTimes();
        assertNotNull(s);
        assertTrue(s.count() >= MotionTimes.MIN_COUNT, s.toString());
        assertTrue(s.maxMillis() < 250, s.toString());
        assertNull(link.takeMotionTimes(), "cada resumo começa do zero");
    }

    @Test
    void motionIsMergedWithoutLosingClicksOrDistance() throws Exception { // RF-41, CA-15
        connect();
        fake.delay = 20;
        int from = fake.of(Ch9329.MOUSE_RELATIVE).size();
        for (int i = 0; i < 300; i++) {
            link.send(List.of(new Report.Relative(3, -1, 0, 0, true)));
        }
        link.send(
                List.of(
                        new Report.Relative(0, 0, 1, 0, false),
                        new Report.Relative(0, 0, 0, 0, false)));
        for (int i = 0; i < 300; i++) {
            link.send(List.of(new Report.Absolute(i, i, 0, 0, true)));
        }
        assertTrue(link.pending() < 6);
        drain();
        int x = 0;
        int y = 0;
        List<Integer> clicks = new ArrayList<>();
        List<byte[]> relative = fake.of(Ch9329.MOUSE_RELATIVE);
        for (byte[] f : relative.subList(from, relative.size())) {
            x += f[7];
            y += f[8];
            if (f[6] != 0) {
                clicks.add(x);
            }
        }
        assertEquals(900, x);
        assertEquals(-300, y);
        assertEquals(List.of(900), clicks, "o clique acontece depois de todo o movimento");
        byte[] last = fake.of(Ch9329.MOUSE_ABSOLUTE).getLast();
        assertEquals(299, last[7] & 0xFF | last[8] << 8);
    }

    @Test
    void closingReleasesButtonsActuallySent() throws Exception { // RF-07, RF-74
        connect();
        link.send(List.of(new Report.Absolute(10, 20, 1, 0, false)));
        drain();
        link.close();
        link.finished().get(2, TimeUnit.SECONDS);
        byte[] last = fake.of(Ch9329.MOUSE_ABSOLUTE).getLast();
        assertEquals(0, last[6]);
        assertEquals(10, last[7]);
        assertFalse(failure.isDone());
    }

    @Test
    void lateReplyDoesNotPreventButtonRelease() throws Exception { // RF-74, RF-76
        connect();
        fake.late = Ch9329.MOUSE_ABSOLUTE;
        link.send(List.of(new Report.Absolute(10, 20, 1, 0, false)));
        assertNotNull(failure.get(2, TimeUnit.SECONDS));
        link.finished().get(2, TimeUnit.SECONDS);
        assertEquals(0, fake.of(Ch9329.MOUSE_ABSOLUTE).getLast()[6]);
        assertEquals(Ch9329.MOUSE_RELATIVE, fake.received.getLast()[3]);
        assertFalse(log.text().contains("Não foi possível confirmar a soltura"));
    }

    @Test
    void refusedKeyReleaseDoesNotPreventButtonRelease() throws Exception { // RF-76
        connect();
        link.send(List.of(new Report.Absolute(10, 20, 1, 0, false)));
        drain();
        fake.refuse = Ch9329.KEYBOARD;
        link.send(List.of(new Report.Keyboard(0, List.of(4))));
        assertNotNull(failure.get(2, TimeUnit.SECONDS));
        link.finished().get(2, TimeUnit.SECONDS);
        assertEquals(0, fake.of(Ch9329.MOUSE_ABSOLUTE).getLast()[6]);
        assertTrue(log.text().contains("Não foi possível confirmar a soltura"));
    }

    @Test
    void readsConfiguration() throws Exception { // RF-18
        connect();
        assertEquals(9600, Ch9329.baudOf(link.request(Ch9329.GET_CONFIG).get(2, TimeUnit.SECONDS)));
    }

    // ---------------------------------------------------------------- canal (seção 4.18)

    /** Canal simulado: guarda o que chega e envia os blocos que receber para enviar. */
    static final class Channel implements AdapterLink.DataChannel {
        final List<byte[]> received = new CopyOnWriteArrayList<>();
        final java.util.concurrent.ConcurrentLinkedQueue<byte[]> toSend =
                new java.util.concurrent.ConcurrentLinkedQueue<>();
        final CompletableFuture<String> refused = new CompletableFuture<>();
        final CompletableFuture<Void> closed = new CompletableFuture<>();

        @Override
        public void received(byte[] data) {
            received.add(data);
        }

        @Override
        public byte[] outgoing(long now) {
            return toSend.poll();
        }

        @Override
        public boolean active() {
            return true;
        }

        @Override
        public void refused(String reason) {
            refused.complete(reason);
        }

        @Override
        public void closed() {
            closed.complete(null);
        }
    }

    private final Channel channel = new Channel();
    private final AdapterLink channelLink =
            new AdapterLink(
                    fake,
                    new AdapterLink.Options(0, 200, 100, 128, 127),
                    Controller.initialReports(new Settings(null)),
                    log,
                    (l, reason) -> failure.complete(reason),
                    channel);

    private void connectWithChannel() throws Exception {
        channelLink.start().ready().get(2, TimeUnit.SECONDS);
    }

    @AfterEach
    void closeChannelLink() {
        channelLink.close();
    }

    @Test
    void channelDataReachesTheChannelBetweenResponses() throws Exception { // RF-116
        connectWithChannel();
        fake.delay = 2;
        for (int i = 0; i < 20; i++) {
            fake.fromRemote(new byte[] {(byte) i, 1, 2, 3});
            channelLink.send(List.of(new Report.Relative(1, 0, 0, 0, true)));
            Thread.sleep(3);
        }
        Thread.sleep(150);
        assertEquals(20, channel.received.size());
        for (int i = 0; i < 20; i++) {
            assertArrayEquals(new byte[] {(byte) i, 1, 2, 3}, channel.received.get(i));
        }
        assertTrue(channelLink.healthy());
    }

    @Test
    void headerInsideChannelDataDoesNotDropTheConnection() throws Exception { // RF-121, Anexo A.9
        connectWithChannel();
        // Resto de um quadro cortado, sem 57 AB, cujo conteúdo parece um cabeçalho com tamanho
        // inválido.
        fake.inject(
                new byte[] {
                    0x00, 0x00, (byte) 0x87, 0x08, 0x57, (byte) 0xAB, 0x00, (byte) 0x81, 0x50, 1, 2
                });
        channelLink.send(List.of(new Report.Keyboard(0, List.of(4)), Report.Keyboard.NEUTRAL));
        drainLink(channelLink);
        // Cabeçalho falso com tamanho plausível: ignorado quando os bytes param de chegar.
        fake.inject(new byte[] {0x57, (byte) 0xAB, 0x00, (byte) 0x82, 0x20, 5, 6});
        channelLink.send(List.of(new Report.Keyboard(0, List.of(5)), Report.Keyboard.NEUTRAL));
        drainLink(channelLink);
        Thread.sleep(300);
        assertTrue(channelLink.healthy());
        assertFalse(failure.isDone(), () -> failure.getNow(""));
    }

    @Test
    void channelSegmentsUseCommand06() throws Exception { // Anexo A.9
        connectWithChannel();
        channel.toSend.add(new byte[] {9, 8, 7});
        Thread.sleep(150);
        assertEquals(1, fake.channelSent.size());
        assertArrayEquals(new byte[] {9, 8, 7}, fake.channelSent.getFirst());
        assertTrue(channelLink.healthy());
    }

    @Test
    void channelKeepsTwoBlocksOnTheWayWithoutWaitingForEachReply() throws Exception { // Anexo A.9
        connectWithChannel();
        fake.holdChannel = true;
        for (int i = 0; i < 5; i++) {
            channel.toSend.add(new byte[] {(byte) i});
        }
        Thread.sleep(100);
        assertEquals(
                AdapterLink.CHANNEL_DEPTH, fake.channelSent.size(), "dois a caminho, não mais");
        // Sem as respostas no prazo, o adaptador é conferido e responde: não é falha.
        Thread.sleep(1_500);
        assertEquals(5, fake.channelSent.size());
        for (int i = 0; i < 5; i++) {
            assertArrayEquals(new byte[] {(byte) i}, fake.channelSent.get(i));
        }
        assertTrue(channelLink.healthy());
        assertFalse(failure.isDone(), () -> failure.getNow(""));
    }

    @Test
    void lostChannelReplyIsNotAFailureWhileTheAdapterAnswers() throws Exception { // RF-121
        connectWithChannel();
        fake.dropChannel = 1;
        for (int i = 0; i < 6; i++) {
            channel.toSend.add(new byte[] {(byte) i});
        }
        Thread.sleep(800);
        assertEquals(6, fake.channelSent.size());
        channelLink.send(List.of(new Report.Keyboard(0, List.of(4)), Report.Keyboard.NEUTRAL));
        drainLink(channelLink);
        assertTrue(channelLink.healthy());
        assertFalse(failure.isDone(), () -> failure.getNow(""));
    }

    @Test
    void repliesOfChannelBlocksComeBeforeTheKeyboardOnes() throws Exception { // RF-118, A.4
        connectWithChannel();
        fake.holdChannel = true;
        for (int i = 0; i < 3; i++) {
            channel.toSend.add(new byte[] {(byte) i});
        }
        long before = channelLink.confirmed();
        List<Report> keys = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            keys.add(new Report.Keyboard(0, List.of(4 + i % 2)));
        }
        channelLink.send(keys);
        drainLink(channelLink);
        assertEquals(before + 20, channelLink.confirmed(), "cada tecla com a própria resposta");
        assertTrue(fake.channelSent.size() >= 1);
        assertTrue(channelLink.healthy());
        assertFalse(failure.isDone(), () -> failure.getNow(""));
    }

    @Test
    void silentAdapterDuringTheChannelIsAFailure() throws Exception { // RF-73
        connectWithChannel();
        fake.silent = true;
        for (int i = 0; i < 4; i++) {
            channel.toSend.add(new byte[] {(byte) i});
        }
        assertNotNull(failure.get(3, TimeUnit.SECONDS));
        assertFalse(channelLink.healthy());
    }

    @Test
    void refusedChannelIsNotAFailure() throws Exception { // RF-121
        fake.refuse = Ch9329.CHANNEL_SEND;
        connectWithChannel();
        channel.toSend.add(new byte[] {1});
        assertNotNull(channel.refused.get(2, TimeUnit.SECONDS));
        channelLink.send(List.of(new Report.Keyboard(0, List.of(4))));
        drainLink(channelLink);
        assertTrue(channelLink.healthy());
        assertFalse(failure.isDone());
    }

    @Test
    void closingTellsTheChannel() throws Exception {
        connectWithChannel();
        channelLink.close();
        channel.closed.get(2, TimeUnit.SECONDS);
    }

    private void drainLink(AdapterLink l) throws Exception {
        while (l.pending() > 0) {
            Thread.sleep(5);
        }
        Thread.sleep(50 + fake.delay);
    }
}
