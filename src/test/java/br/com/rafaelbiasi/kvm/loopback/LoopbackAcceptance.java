package br.com.rafaelbiasi.kvm.loopback;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import br.com.rafaelbiasi.kvm.adapter.Ch9329;
import br.com.rafaelbiasi.kvm.adapter.LocalChannel;
import br.com.rafaelbiasi.kvm.config.SettingDefs;
import br.com.rafaelbiasi.kvm.core.ControlState;
import br.com.rafaelbiasi.kvm.core.KeyMap;
import br.com.rafaelbiasi.kvm.core.MotionTimes;
import br.com.rafaelbiasi.kvm.core.Point;
import br.com.rafaelbiasi.kvm.core.RemoteInfo;
import br.com.rafaelbiasi.kvm.core.Report;
import br.com.rafaelbiasi.kvm.core.Screen;
import br.com.rafaelbiasi.kvm.core.ScreenLayout;
import br.com.rafaelbiasi.kvm.core.Side;
import br.com.rafaelbiasi.kvm.files.FileTransfer;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import br.com.rafaelbiasi.kvm.remote.RemoteAgent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Testes de aceitação com o adaptador real em laço: as duas pontas do cabo neste computador. O
 * computador local é este, pela porta serial; o computador remoto também é este, pelo USB do
 * adaptador, com o programa do computador remoto no canal real. Só o que o usuário faria no
 * computador local é simulado, e o computador remoto tem telas virtuais, com o ponteiro movido pelo
 * que o adaptador de fato gerou. Só rodam quando pedidos:
 *
 * <pre>./mvnw test -Dtest=LoopbackAcceptance -Dkvm.laco=true</pre>
 *
 * <p>Durante os testes, o teclado e o mouse deste computador ficam bloqueados ({@link Shield}):
 * nada chega aos programas abertos. Esc cancela; a área de transferência e as configurações da
 * Ponte não são tocadas, e nada é gravado no adaptador. A Ponte precisa estar fechada.
 */
@EnabledIfSystemProperty(named = "kvm.laco", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LoopbackAcceptance {
    private static final ScreenLayout STACKED =
            ScreenLayout.parse("0,0,1920,1080,1,principal;0,1080,1920,1080,1");
    private static final ScreenLayout SECONDARY_RIGHT =
            ScreenLayout.parse("0,0,1920,1080,1,principal;1920,0,1920,1080,1");

    private static Loop loop;

    @BeforeAll
    static void start() throws Exception {
        loop = Loop.start();
    }

    @AfterAll
    static void stop() {
        if (loop != null) {
            loop.close();
        }
    }

    @BeforeEach
    void announce(TestInfo info) {
        loop.shield.check();
        loop.shield.status("Em andamento: " + info.getDisplayName());
        loop.shield.clearKeys();
        loop.shield.clearMouse();
    }

    private static void report(String format, Object... values) {
        System.out.printf("Laço: " + format + "%n", values);
    }

    private static int distance(Point a, Point b) {
        return (int) Math.ceil(a.distance(b));
    }

    /** O ponteiro do computador remoto está onde a aplicação calcula. */
    private static void inStep(Rig r, int tolerance, String where) throws Exception {
        Point real = r.drain();
        Point estimate = r.controller.pointer().position();
        assertTrue(
                distance(real, estimate) <= tolerance,
                where + ": real " + real + ", estimado " + estimate + "\n" + r.logs());
    }

    // ---------------------------------------------------------------- adaptador

    @Test
    @Order(1)
    void adapterAnswersAndReportsThisComputersLocks() throws Exception { // CA-01, Anexo A.4
        try (Rig r = new Rig(loop, false, ScreenLayout.DEFAULT)) {
            r.connect();
            byte[] info = r.link().request(Ch9329.GET_INFO).get(2, TimeUnit.SECONDS);
            assertEquals(1, info[1], "USB reconhecido");
            byte[] config = r.link().request(Ch9329.GET_CONFIG).get(2, TimeUnit.SECONDS);
            assertEquals(loop.baud, Ch9329.baudOf(config), "velocidade gravada no adaptador");
            report(
                    "luzes do adaptador %d, travas deste computador %d",
                    info[2] & 7, Shield.locks());
        }
    }

    @Test
    @Order(2)
    void relativeMovesArriveUnitByUnit() throws Exception { // Anexo A.3, RF-41
        try (Rig r = new Rig(loop, false, ScreenLayout.DEFAULT)) {
            r.connect();
            int[][] moves = {{5, 0}, {0, -7}, {300, -200}, {-127, 127}, {-1, 1}};
            int sx = 0;
            int sy = 0;
            for (int[] m : moves) {
                r.link().send(List.of(new Report.Relative(m[0], m[1], 0, 0, false)));
                sx += m[0];
                sy += m[1];
            }
            int ex = sx;
            int ey = sy;
            List<Shield.Mouse> seen =
                    loop.shield.awaitMouse(
                            l ->
                                    l.stream().mapToInt(Shield.Mouse::x).sum() == ex
                                            && l.stream().mapToInt(Shield.Mouse::y).sum() == ey,
                            3_000);
            assertEquals(ex, seen.stream().mapToInt(Shield.Mouse::x).sum(), "soma de X: " + seen);
            assertEquals(ey, seen.stream().mapToInt(Shield.Mouse::y).sum(), "soma de Y: " + seen);
            assertTrue(seen.stream().noneMatch(Shield.Mouse::absolute), "só relativos: " + seen);
            assertTrue(
                    seen.stream().allMatch(m -> Math.abs(m.x()) <= 127 && Math.abs(m.y()) <= 127),
                    "nenhum passo acima de 127: " + seen);
        }
    }

    @Test
    @Order(3)
    void absolutePositionsLandOnTheirPixel() throws Exception { // Anexo A.3 e A.8
        try (Rig r = new Rig(loop, false, ScreenLayout.DEFAULT)) {
            r.connect();
            Point[] targets = {
                new Point(0, 0), new Point(960, 540), new Point(1919, 1079), new Point(137, 1003)
            };
            List<String> wrong = new ArrayList<>();
            for (Point p : targets) {
                int x = Math.min(4095, p.x() * 4096 / 1920);
                int y = Math.min(4095, p.y() * 4096 / 1080);
                r.link().send(List.of(new Report.Absolute(x, y, 0, 0, false)));
                Point real = r.drain();
                if (distance(real, p) > 1) {
                    wrong.add(p + " chegou em " + real);
                }
            }
            assertEquals(List.of(), wrong);
        }
    }

    // ---------------------------------------------------------------- teclado

    /** Teclas da tabela da aplicação, uma por código, exceto as que a blindagem reserva. */
    private static List<int[]> mappedKeys() {
        Set<Integer> excluded =
                Set.of(
                        0x29, // Esc: reservada ao cancelamento
                        0x46, // Print Screen
                        0x39, // Caps Lock, Num Lock e Scroll Lock: testadas à parte
                        0x53, 0x47, 0x48); // Pause: testada à parte, pelo código virtual
        Set<String> used = new HashSet<>();
        List<int[]> keys = new ArrayList<>();
        for (int ext = 0; ext < 2; ext++) {
            for (int scan = 1; scan < 0x80; scan++) {
                int vk = Native32.MapVirtualKeyW(ext == 1 ? 0xE000 | scan : scan, 3);
                KeyMap.Target t = KeyMap.lookup(vk, scan, ext == 1);
                if (t == null
                        || t.kind() == KeyMap.Kind.MEDIA
                        || t.kind() == KeyMap.Kind.KEY && excluded.contains(t.code())
                        || t.kind() == KeyMap.Kind.MODIFIER && (t.code() & 0x88) != 0
                        || !used.add(t.kind() + ":" + t.code())) {
                    continue;
                }
                keys.add(new int[] {vk, scan, ext});
            }
        }
        keys.add(new int[] {0x13, 0x45, 0}); // Pause
        return keys;
    }

    @Test
    @Order(10)
    void everyMappedKeyArrivesAsTheSamePhysicalKey() throws Exception { // CA-06, Anexo A.5
        try (Rig r = new Rig(loop, false, ScreenLayout.DEFAULT)) {
            r.connect();
            r.cross();
            List<String> wrong = new ArrayList<>();
            List<int[]> keys = mappedKeys();
            for (int[] k : keys) {
                int id = k[1] | (k[2] == 1 ? 0x100 : 0);
                KeyMap.Target sent = KeyMap.lookup(k[0], k[1], k[2] == 1);
                loop.shield.clearKeys();
                r.tap(k[0], k[1], k[2] == 1);
                List<Shield.Key> seen =
                        loop.shield.awaitKeys(l -> l.stream().anyMatch(e -> !e.down()), 1_000);
                // A tecla vista no computador remoto volta ao mesmo código: o Windows pode marcar
                // como estendida uma tecla que não é, como o Shift direito.
                boolean ok =
                        seen.size() == 2
                                && seen.get(0).down()
                                && !seen.get(1).down()
                                && seen.stream()
                                        .allMatch(e ->
                                                sent.equals(
                                                        KeyMap.lookup(
                                                                e.vk(), e.scan(), e.extended())));
                if (!ok) {
                    wrong.add(String.format("%03X (vk %02X): %s", id, k[0], seen));
                }
            }
            report("%d teclas conferidas, %d diferentes", keys.size(), wrong.size());
            assertEquals(List.of(), wrong, "teclas que chegaram diferentes");
        }
    }

    @Test
    @Order(11)
    void shortcutsKeepTheOrderOfModifiers() throws Exception { // CA-07
        try (Rig r = new Rig(loop, false, ScreenLayout.DEFAULT)) {
            r.connect();
            r.cross();
            // Shift+A, AltGr+Q e Ctrl+Shift+End.
            int[][][] cases = {
                {{0xA0, 0x2A, 0}, {0x41, 0x1E, 0}},
                {{0xA5, 0x38, 1}, {0x51, 0x10, 0}},
                {{0xA2, 0x1D, 0}, {0xA0, 0x2A, 0}, {0x23, 0x4F, 1}}
            };
            for (int[][] keys : cases) {
                loop.shield.clearKeys();
                List<String> expected = new ArrayList<>();
                for (int[] k : keys) {
                    r.call(() -> r.local.key(k[0], k[1], k[2] == 1, true));
                    expected.add(new Shield.Key(k[0], k[1], k[2] == 1, true, 0).toString());
                }
                for (int i = keys.length - 1; i >= 0; i--) {
                    int[] k = keys[i];
                    r.call(() -> r.local.key(k[0], k[1], k[2] == 1, false));
                    expected.add(new Shield.Key(k[0], k[1], k[2] == 1, false, 0).toString());
                }
                List<Shield.Key> seen =
                        loop.shield.awaitKeys(l -> l.size() >= expected.size(), 1_500);
                assertEquals(expected, seen.stream().map(Shield.Key::toString).toList());
            }
        }
    }

    // ---------------------------------------------------------------- ponteiro

    @Test
    @Order(20)
    void crossingArrivesWhereTheApplicationExpectsOnEverySide() throws Exception { // CA-03, CA-18
        for (Side side : Side.values()) {
            loop.shield.status("Em andamento: travessia, " + side);
            try (Rig r = new Rig(loop, false, ScreenLayout.DEFAULT, SettingDefs.SIDE, side)) {
                r.connect();
                r.cross();
                inStep(r, 2, "chegada por " + side);
                Point p = r.remote.position();
                assertTrue(
                        LocalSide.MONITOR.distanceToEdge(side.opposite(), p.x(), p.y()) < Rig.STEP,
                        "chega pela borda oposta: " + p);
                r.move(side.dx * 25, side.dy * 25, 8);
                r.move(side.dy * 30, side.dx * 30, 5);
                inStep(r, 2, "depois de andar pelo computador remoto, " + side);
                r.comeBack();
                assertEquals(ControlState.LOCAL, r.controller.state());
                assertFalse(r.local.hidden(), "ponteiro local visível");
                Point c = r.local.cursorNow();
                int inset = LocalSide.MONITOR.distanceToEdge(side, c.x(), c.y());
                assertTrue(inset >= 12 && inset < 12 + Rig.STEP, "volta junto à borda: " + c);
            }
        }
    }

    @Test
    @Order(21)
    void buttonsAndWheelArriveAtThePointer() throws Exception { // CA-06
        try (Rig r = new Rig(loop, false, ScreenLayout.DEFAULT)) {
            r.connect();
            r.cross();
            r.move(-30, 10, 10);
            r.drain();
            loop.shield.clearMouse();
            r.remote.clearClicks();
            for (int b : new int[] {1, 2, 4}) {
                r.call(() -> r.controller.onButton(b, true));
                r.call(() -> r.controller.onButton(b, false));
            }
            r.call(() -> r.controller.onWheel(120));
            r.call(() -> r.controller.onWheel(-120));
            int[] expected = {
                Shield.LEFT_DOWN,
                Shield.LEFT_UP,
                Shield.RIGHT_DOWN,
                Shield.RIGHT_UP,
                Shield.MIDDLE_DOWN,
                Shield.MIDDLE_UP,
                Shield.WHEEL,
                Shield.WHEEL
            };
            List<Shield.Mouse> seen =
                    loop.shield.awaitMouse(
                            l -> l.stream().filter(m -> m.buttons() != 0).count() >= 8, 2_000);
            List<Shield.Mouse> pressed = seen.stream().filter(m -> m.buttons() != 0).toList();
            assertArrayEquals(
                    expected,
                    pressed.stream().mapToInt(Shield.Mouse::buttons).toArray(),
                    "" + seen);
            assertTrue(pressed.get(6).wheel() > 0, "roda para cima");
            assertTrue(pressed.get(7).wheel() < 0, "roda para baixo");
            Point estimate = r.controller.pointer().position();
            for (VirtualRemote.Click c : r.remote.clicks()) {
                assertTrue(
                        distance(c.at(), estimate) <= 2,
                        "clique em " + c.at() + ", ponteiro estimado em " + estimate);
            }
        }
    }

    @Test
    @Order(22)
    void longMotionDoesNotFallBehind() throws Exception { // CA-15, RQ-03
        try (Rig r = new Rig(loop, false, ScreenLayout.DEFAULT)) {
            r.connect();
            r.cross();
            r.move(-200, 0, 2);
            long end = System.nanoTime() + 6_000_000_000L;
            int moves = 0;
            int maxPending = 0;
            double angle = 0;
            int lastX = 0;
            int lastY = 0;
            while (System.nanoTime() < end) {
                angle += 0.05;
                int x = (int) Math.round(Math.cos(angle) * 250);
                int y = (int) Math.round(Math.sin(angle) * 250);
                int dx = x - lastX;
                int dy = y - lastY;
                lastX = x;
                lastY = y;
                r.call(() -> r.local.move(dx, dy));
                moves++;
                maxPending = Math.max(maxPending, r.link().pending());
                Thread.sleep(2);
            }
            long stop = System.nanoTime();
            Point estimate = r.controller.pointer().position();
            r.await(() -> distance(r.remote.position(), estimate) <= 2, 1_000, "ponteiro parado");
            long catchUp = (System.nanoTime() - stop) / 1_000_000;
            report(
                    "%d movimentos em 6 s, fila máxima %d, alcançou em %d ms",
                    moves, maxPending, catchUp);
            assertTrue(catchUp < 200, "o ponteiro remoto alcança em " + catchUp + " ms");
            assertEquals(ControlState.REMOTE, r.controller.state());
        }
    }

    @Test
    @Order(23)
    void secondScreenIsReachedByRelativeMoves() throws Exception { // CA-31, Anexo A.8
        try (Rig r = new Rig(loop, false, STACKED)) {
            r.connect();
            r.cross();
            r.move(-20, 0, 10);
            r.move(0, 20, 45); // passa à tela de baixo
            inStep(r, 2, "na segunda tela");
            assertTrue(r.remote.position().y() >= 1080, "na segunda tela: " + r.remote.position());
            r.remote.clearClicks();
            r.call(() -> r.controller.onButton(1, true));
            r.call(() -> r.controller.onButton(1, false));
            inStep(r, 2, "depois do clique na segunda tela");
            List<VirtualRemote.Click> clicks = r.remote.clicks();
            assertEquals(1, clicks.size());
            assertTrue(
                    distance(clicks.getFirst().at(), r.controller.pointer().position()) <= 2,
                    "clique onde o ponteiro está: " + clicks);
            r.move(0, -20, 45); // volta à principal
            inStep(r, 2, "de volta à tela principal");
            r.comeBack();
        }
    }

    // ---------------------------------------------------------------- devolução do controle

    @Test
    @Order(30)
    void emergencyReleasesEverythingHeld() throws Exception { // CA-11
        try (Rig r = new Rig(loop, false, ScreenLayout.DEFAULT)) {
            r.connect();
            r.cross();
            r.call(() -> r.local.key(0x41, 0x1E, false, true));
            r.call(() -> r.controller.onButton(1, true));
            loop.shield.awaitMouse(
                    l -> l.stream().anyMatch(m -> (m.buttons() & Shield.LEFT_DOWN) != 0), 1_000);
            loop.shield.clearKeys();
            loop.shield.clearMouse();
            // Ctrl+Alt+Shift+F12, com o A e o botão ainda pressionados.
            r.call(() -> r.local.key(0xA2, 0x1D, false, true));
            r.call(() -> r.local.key(0xA4, 0x38, false, true));
            r.call(() -> r.local.key(0xA0, 0x2A, false, true));
            r.call(() -> r.local.key(0x7B, 0x58, false, true));
            r.await(() -> !r.controller.capturing(), 1_000, "controle devolvido");
            assertFalse(r.controller.armed(), "portais desarmados");
            List<Shield.Key> keys =
                    loop.shield.awaitKeys(
                            l -> l.stream().anyMatch(k -> !k.down() && k.id() == 0x1E), 1_000);
            assertTrue(keys.stream().anyMatch(k -> !k.down() && k.id() == 0x1E), "A solto");
            List<Shield.Mouse> mice =
                    loop.shield.awaitMouse(
                            l -> l.stream().anyMatch(m -> (m.buttons() & Shield.LEFT_UP) != 0),
                            1_000);
            assertTrue(
                    mice.stream().anyMatch(m -> (m.buttons() & Shield.LEFT_UP) != 0),
                    "botão solto: " + mice);
            assertTrue(keys.stream().noneMatch(k -> k.id() == 0x58), "o atalho não vai ao remoto");
            r.call(() -> r.local.key(0x7B, 0x58, false, false));
            r.call(() -> r.local.key(0xA0, 0x2A, false, false));
            r.call(() -> r.local.key(0xA4, 0x38, false, false));
            r.call(() -> r.local.key(0xA2, 0x1D, false, false));
        }
    }

    @Test
    @Order(31)
    void losingTheSerialCableReturnsControlAndReconnects() throws Exception { // CA-12, CA-13
        try (Rig r = new Rig(loop, false, ScreenLayout.DEFAULT)) {
            r.connect();
            r.cross();
            r.call(() -> r.local.key(0x41, 0x1E, false, true));
            loop.shield.awaitKeys(l -> l.stream().anyMatch(k -> k.down() && k.id() == 0x1E), 1_000);
            long t = System.nanoTime();
            loop.plug.unplug();
            try {
                // A falha devolve o controle antes de mudar o estado, em outra thread.
                r.await(
                        () ->
                                !r.controller.capturing()
                                        && r.controller.state() == ControlState.FAILED,
                        1_000,
                        "controle devolvido, com falha");
                long returned = (System.nanoTime() - t) / 1_000_000;
                assertFalse(r.local.hidden(), "ponteiro local visível");
                report("controle devolvido %d ms depois da remoção", returned);
                Thread.sleep(1_500);
            } finally {
                loop.plug.replug();
            }
            loop.shield.clearKeys();
            long back = System.nanoTime();
            r.await(
                    () ->
                            r.controller.state() == ControlState.LOCAL
                                    && r.controller.armed()
                                    && r.link() != null
                                    && r.link().healthy(),
                    8_000,
                    "reconexão com os portais armados");
            report("reconectou %d ms depois de religado", (System.nanoTime() - back) / 1_000_000);
            List<Shield.Key> keys =
                    loop.shield.awaitKeys(
                            l -> l.stream().anyMatch(k -> !k.down() && k.id() == 0x1E), 2_000);
            assertTrue(
                    keys.stream().anyMatch(k -> !k.down() && k.id() == 0x1E),
                    "a tecla presa é solta ao reconectar: " + keys);
            r.call(() -> r.local.key(0x41, 0x1E, false, false));
        }
    }

    @Test
    @Order(32)
    void closingReleasesEverythingHeld() throws Exception { // CA-16
        Rig r = new Rig(loop, false, ScreenLayout.DEFAULT);
        try {
            r.connect();
            r.cross();
            r.call(() -> r.local.key(0x41, 0x1E, false, true));
            r.call(() -> r.controller.onButton(1, true));
            loop.shield.awaitMouse(
                    l -> l.stream().anyMatch(m -> (m.buttons() & Shield.LEFT_DOWN) != 0), 1_000);
            loop.shield.clearKeys();
            loop.shield.clearMouse();
        } finally {
            r.close();
        }
        List<Shield.Key> keys =
                loop.shield.awaitKeys(
                        l -> l.stream().anyMatch(k -> !k.down() && k.id() == 0x1E), 2_000);
        assertTrue(keys.stream().anyMatch(k -> !k.down() && k.id() == 0x1E), "A solto");
        List<Shield.Mouse> mice =
                loop.shield.awaitMouse(
                        l -> l.stream().anyMatch(m -> (m.buttons() & Shield.LEFT_UP) != 0), 2_000);
        assertTrue(
                mice.stream().anyMatch(m -> (m.buttons() & Shield.LEFT_UP) != 0),
                "botão solto: " + mice);
    }

    // ---------------------------------------------------------------- travas

    @Test
    @Order(40)
    void lockKeysChangeOnBothComputers() throws Exception { // CA-39, CA-40, Anexo A.4
        Rig r = new Rig(loop, false, ScreenLayout.DEFAULT);
        int original = -1;
        loop.shield.passLocks(true);
        try {
            r.connect();
            original = r.link().leds();
            r.cross();
            for (int[] k : new int[][] {{0x14, 0x3A, 2}, {0x91, 0x46, 4}}) {
                int before = r.link().leds();
                loop.shield.clearKeys();
                r.tap(k[0], k[1], false);
                int want = before ^ k[2];
                try {
                    r.await(
                            () -> r.link().leds() == want,
                            2_000,
                            "luzes informadas pelo adaptador");
                } catch (AssertionError e) {
                    throw new AssertionError(
                            String.format(
                                    "luzes %d, esperadas %d; GetKeyState %d; teclas vistas %s",
                                    r.link().leds(),
                                    want,
                                    Shield.locks(),
                                    loop.shield.awaitKeys(l -> true, 0)),
                            e);
                }
                r.await(() -> r.local.locks() == want, 2_000, "a mesma trava no computador local");
                assertTrue(r.link().healthy(), "a situação espontânea não derruba a conexão");
                assertEquals(ControlState.REMOTE, r.controller.state());
            }
            r.comeBack();
            // CA-40: Caps Lock mudado só no computador local; na ida, o remoto o acompanha.
            r.call(() -> {
                r.local.toggleLocks(2);
                return null;
            });
            int local = r.local.locks();
            r.cross();
            r.await(() -> r.link().leds() == local, 2_000, "travas iguais na ida");
            r.comeBack();
        } finally {
            if (original >= 0 && r.link() != null) {
                int diff = r.link().leds() ^ original;
                if (diff != 0) {
                    Shield.toggleLocks(diff);
                    int o = original;
                    r.await(() -> r.link().leds() == o, 2_000, "travas restauradas");
                }
            }
            loop.shield.passLocks(false);
            r.close();
        }
    }

    // ---------------------------------------------------------------- canal

    @Test
    @Order(50)
    void channelPairsWithTheSameCodeAndRemembersIt() throws Exception { // CA-60, CA-47
        try (Rig r = new Rig(loop, true, SECONDARY_RIGHT)) {
            r.connect();
            r.await(
                    () ->
                            r.channel() != null
                                    && r.channel().pairingRequest() != null
                                    && r.agent.pairingRequest() != null,
                    15_000,
                    "pedido de pareamento nos dois lados");
            String local = r.channel().pairingRequest().code();
            String remote = r.agent.pairingRequest().code();
            assertEquals(local, remote, "o mesmo código nos dois computadores");
            r.awaitChannel();
            RemoteInfo info = r.controller.remoteInfo();
            assertEquals(
                    SECONDARY_RIGHT.screens().stream().map(Screen::box).toList(),
                    info.layout().screens().stream().map(Screen::box).toList(),
                    "as telas informadas pelo programa do computador remoto");
            report("canal conectado, código %s, posição real %s", local, r.channel().positions());
        }
        try (Rig r = new Rig(loop, true, SECONDARY_RIGHT)) {
            r.connect();
            long end = System.nanoTime() + 15_000_000_000L;
            while (r.channel() == null
                    || r.channel().status() != LocalChannel.Status.CONNECTED
                    || r.agent.state() != RemoteAgent.State.CONNECTED) {
                loop.shield.check();
                assertNull(r.agent.pairingRequest(), "a segunda conexão não pede pareamento");
                assertTrue(System.nanoTime() < end, "o canal não reconectou\n" + r.logs());
                Thread.sleep(20);
            }
        }
    }

    @Test
    @Order(51)
    void realPositionKeepsTheTwoPointersTogether() throws Exception { // CA-34, CA-50, CA-77
        assumeTrue(loop.baud >= LocalChannel.POSITION_BAUD, "a posição real exige 115200");
        try (Rig r = new Rig(loop, true, SECONDARY_RIGHT)) {
            r.connect();
            r.awaitChannel();
            r.await(() -> r.channel().positions(), 2_000, "posição real disponível");
            // CA-77: o ponteiro do computador remoto estava em outro ponto.
            r.remote.moveCursor(new Point(400, 300));
            Thread.sleep(300);
            r.remote.clearClicks();
            r.cross();
            r.call(() -> r.controller.onButton(1, true));
            r.call(() -> r.controller.onButton(1, false));
            // Com o canal, o clique espera o posicionamento ser atendido.
            r.await(() -> !r.remote.clicks().isEmpty(), 2_000, "clique no computador remoto");
            Point arrival = r.drain();
            List<VirtualRemote.Click> clicks = r.remote.clicks();
            assertEquals(1, clicks.size(), "um clique");
            assertTrue(
                    distance(clicks.getFirst().at(), arrival) <= 2,
                    "clique no ponto de chegada " + arrival + ": " + clicks);
            // CA-34: chegada na borda direita da secundária, voltada para o computador local.
            assertTrue(arrival.x() >= 3800, "chega pela secundária: " + arrival);
            inStep(r, 2, "chegada");
            // CA-50: o mouse do próprio computador remoto move o ponteiro.
            r.remote.nudge(-500, 120);
            Thread.sleep(300);
            r.move(-10, 0, 3);
            inStep(r, 3, "depois do mouse do computador remoto");
            r.comeBack();
        }
    }

    @Test
    @Order(52)
    void glowLightsAndGoesOutOnBothComputers() throws Exception { // CA-70, CA-73
        try (Rig r = new Rig(loop, true, ScreenLayout.DEFAULT, SettingDefs.GLOW_COLOR, 0xFF0000)) {
            r.connect();
            r.awaitChannel();
            r.call(() -> {
                r.local.place(new Point(300, 540));
                return null;
            });
            r.move(-10, 0, 27); // perto da borda esquerda, sem cruzar
            assertFalse(r.controller.capturing());
            r.await(
                    () -> !r.localGlows.isEmpty() && r.localGlows.getLast() != null,
                    2_000,
                    "brilho no computador local");
            assertEquals(Side.LEFT, r.localGlows.getLast().side());
            r.await(
                    () -> {
                        List<VirtualRemote.Shown> g = r.remote.glows();
                        return !g.isEmpty() && g.getLast().glow() != null;
                    },
                    2_000,
                    "brilho no computador remoto");
            VirtualRemote.Shown shown = r.remote.glows().getLast();
            assertEquals(Side.RIGHT, shown.glow().side(), "a borda voltada para o local");
            assertEquals(0xFF0000, shown.look().rgb(), "a mesma cor nos dois");
            r.move(30, 0, 10); // afasta
            r.await(() -> r.localGlows.getLast() == null, 2_000, "brilho local apagado");
            r.await(
                    () -> r.remote.glows().getLast().glow() == null,
                    2_000,
                    "brilho remoto apagado");
        }
    }

    @Test
    @Order(53)
    void clipboardTextTravelsIntactBothWays() throws Exception { // CA-53, CA-55, CA-56
        try (Rig r = new Rig(loop, true, ScreenLayout.DEFAULT, SettingDefs.TRANSFER_CONFIRM, 1)) {
            r.connect();
            r.awaitChannel();
            // As permissões de cada lado chegam logo depois da conexão; antes delas, nada é
            // enviado.
            String both = Texts.get("clipboard.both");
            r.await(
                    () ->
                            both.equals(r.localSync.status().text())
                                    && both.equals(r.remoteSync.status().text()),
                    3_000,
                    "copiar e colar nos dois sentidos");
            String text = "ação, coração e pão / ? \\ | “aspas” 😀👍🏽 中文  fim";
            r.localClipboard.copy(text, false);
            r.await(() -> text.equals(r.remoteClipboard.text()), 5_000, "texto no remoto");
            String back = "de volta: ñ ü ß € 🎉\nsegunda linha";
            r.remoteClipboard.copy(back, false);
            r.await(() -> back.equals(r.localClipboard.text()), 5_000, "texto no local");

            // CA-56: o programa de origem pediu sigilo.
            r.localClipboard.copy("senha-secreta", true);
            Thread.sleep(1_500);
            assertEquals(back, r.remoteClipboard.text(), "a senha não é enviada");

            // CA-55: acima do limite, só com Enviar cópia.
            Random random = new Random(42);
            StringBuilder big = new StringBuilder();
            while (big.length() < 4_000) {
                big.append((char) ('!' + random.nextInt(90)));
            }
            String large = big.toString();
            r.localClipboard.copy(large, false);
            r.await(() -> r.localSync.status().canSend(), 3_000, "envio a pedir");
            Thread.sleep(500);
            assertEquals(back, r.remoteClipboard.text(), "nada sem Enviar cópia");
            long t = System.nanoTime();
            r.localSync.sendWaiting();
            r.await(() -> large.equals(r.remoteClipboard.text()), 15_000, "texto grande");
            report("%d caracteres em %d ms", large.length(), (System.nanoTime() - t) / 1_000_000);

            // Cancelar cópia: nada chega.
            while (big.length() < 40_000) {
                big.append((char) ('!' + random.nextInt(90)));
            }
            String larger = big.toString();
            r.localClipboard.copy(larger, false);
            r.await(() -> r.localSync.status().canSend(), 3_000, "envio a pedir");
            r.localSync.sendWaiting();
            Thread.sleep(300);
            r.localSync.cancel();
            Thread.sleep(3_000);
            assertEquals(large, r.remoteClipboard.text(), "o cancelado não chega");
            assertEquals(LocalChannel.Status.CONNECTED, r.channel().status());
        }
    }

    @Test
    @Order(54)
    void motionIntervalsStayShortWithTheChannel() throws Exception { // CA-46, RF-133
        assumeTrue(loop.baud == 115200, "o critério vale a 115200");
        try (Rig r = new Rig(loop, true, ScreenLayout.DEFAULT)) {
            r.connect();
            r.awaitChannel();
            r.cross();
            MotionTimes.Summary m = circles(r, 6_000);
            report(
                    "%d intervalos, 99%% até %.1f ms, maior %.1f ms",
                    m.count(), m.p99Millis(), m.maxMillis());
            assertTrue(m.p99Millis() < 10, "99% abaixo de 10 ms: " + m);
            assertEquals(LocalChannel.Status.CONNECTED, r.channel().status());
            inStep(r, 2, "depois do movimento");
        }
    }

    /** Move o mouse em círculos, sem parar, e devolve os intervalos entre os movimentos. */
    private static MotionTimes.Summary circles(Rig r, long millis) throws Exception {
        r.link().takeMotionTimes();
        long end = System.nanoTime() + millis * 1_000_000L;
        double angle = 0;
        int lastX = 0;
        int lastY = 0;
        while (System.nanoTime() < end) {
            angle += 0.04;
            int x = (int) Math.round(Math.cos(angle) * 200);
            int y = (int) Math.round(Math.sin(angle) * 200);
            int dx = x - lastX;
            int dy = y - lastY;
            lastX = x;
            lastY = y;
            r.call(() -> r.local.move(dx, dy));
            Thread.sleep(1);
        }
        MotionTimes.Summary m = r.link().takeMotionTimes();
        assertNotNull(m, "intervalos medidos");
        return m;
    }

    @Test
    @Order(55)
    void filesTravelIntactBothWaysWithoutHurtingTheMouse() throws Exception { // CA-87, CA-89
        assumeTrue(loop.baud == 115200, "a vazão é medida a 115200");
        try (Rig r = new Rig(loop, true, ScreenLayout.DEFAULT)) {
            r.connect();
            r.awaitChannel();
            r.await(
                    () -> r.localFiles.status().canSend() && r.remoteFiles.status().canSend(),
                    3_000,
                    "envio de arquivos nos dois sentidos");
            // Pouco compressível, como fotos e PDFs: mede o canal, não a compressão.
            byte[] data = new byte[128 * 1024];
            new Random(7).nextBytes(data);
            double toRemote = sendFile(r, r.localFiles, r.remoteFolder, "para-o-remoto.bin", data);
            double toLocal = sendFile(r, r.remoteFiles, r.localFolder, "para-o-local.bin", data);
            report(
                    "arquivo de %d KB com o controle local: %.1f KB/s para o remoto, %.1f KB/s"
                            + " para o local",
                    data.length / 1024, toRemote, toLocal);

            // Durante o controle, um arquivo a caminho não tira a fluidez do mouse (RF-162).
            Path big = Files.write(loop.directory.resolve("durante-o-controle.bin"), data);
            r.localFiles.send(FileTransfer.prepare(big));
            r.await(() -> r.localFiles.status().percent() > 0, 10_000, "envio começado");
            r.cross();
            MotionTimes.Summary m = circles(r, 4_000);
            report(
                    "com um arquivo a caminho: %d intervalos, 99%% até %.1f ms, maior %.1f ms",
                    m.count(), m.p99Millis(), m.maxMillis());
            assertTrue(m.p99Millis() < 10, "99% abaixo de 10 ms: " + m);
            r.comeBack();
            r.localFiles.cancel();
            r.await(() -> !r.localFiles.status().canCancel(), 10_000, "cancelado");
            assertEquals(LocalChannel.Status.CONNECTED, r.channel().status());
            inStep(r, 2, "depois do arquivo");
        }
    }

    /** Envia e espera o arquivo chegar inteiro; devolve a vazão, em KB/s. */
    private static double sendFile(Rig r, FileTransfer from, Path to, String name, byte[] data)
            throws Exception {
        Path source = Files.write(loop.directory.resolve(name), data);
        FileTransfer.Prepared p = FileTransfer.prepare(source);
        Path target = to.resolve(name);
        long t = System.nanoTime();
        from.send(p);
        r.await(() -> Files.exists(target), 120_000, "arquivo " + name);
        double seconds = (System.nanoTime() - t) / 1e9;
        assertArrayEquals(data, Files.readAllBytes(target), "chegou idêntico");
        return data.length / 1024.0 / seconds;
    }

    @Test
    @Order(60)
    void nothingWasRefusedByTheFilter() {
        assertEquals(List.of(), loop.plug.violations(), "quadros recusados pelo filtro");
    }
}
