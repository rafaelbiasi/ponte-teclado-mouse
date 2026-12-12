package br.com.rafaelbiasi.kvm.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ScreenLayoutTest {
    private static final ScreenLayout TWO =
            ScreenLayout.parse("0,0,1920,1080,1,principal;0,1080,1920,1080,1");
    private static final ScreenLayout THREE =
            ScreenLayout.parse("0,0,1920,1080,1,principal;0,1080,1280,800,1;1280,1500,1000,600,1");

    @Test
    void rejectsInvalidArrangements() { // RF-96
        for (String text :
                List.of(
                        "0,0,1920,1080,1",
                        "0,0,1920,1080,1,p;100,0,1920,1080,1",
                        "0,0,1920,1080,1,p;1920,1080,800,600,1",
                        "x")) {
            assertThrows(IllegalArgumentException.class, () -> ScreenLayout.parse(text));
        }
        assertEquals(THREE, ScreenLayout.parse(THREE.format()));
    }

    @Test
    void walkStaysOnScreensAndSlidesAlongEdges() { // RF-98
        ScreenLayout.Walk w = THREE.walk(new Point(1600, 1000), 10, 500, null);
        assertEquals(new Point(1610, 1079), w.end());
        assertEquals(421, w.overflowY());
        Random random = new Random(1);
        Point p = new Point(10, 10);
        for (int i = 0; i < 200_000; i++) {
            p = THREE.walk(p, random.nextInt(-900, 901), random.nextInt(-900, 901), null).end();
            assertNotNull(THREE.at(p.x(), p.y()));
        }
    }

    @Test
    void returnEdgeSkipsScreensWithNeighbourAhead() { // RF-98, computador remoto à esquerda
        assertEquals(new Point(1919, 500), THREE.returnEdge(Side.LEFT, 500 / 2099.0));
        assertEquals(new Point(1279, 1200), THREE.returnEdge(Side.LEFT, 1200 / 2099.0));
        assertEquals(new Point(2279, 1600), THREE.returnEdge(Side.LEFT, 1600 / 2099.0));
        assertTrue(THREE.distanceToReturnEdge(Side.LEFT, new Point(1279, 1600)) > 0);
    }

    /**
     * Executa as mensagens como o Windows do computador remoto faria e compara com a posição
     * estimada.
     */
    @Test
    void relativeMessagesReachTheEstimatedPosition() {
        for (int seed = 0; seed < 100; seed++) {
            Random random = new Random(seed);
            RemotePointer pointer = new RemotePointer(THREE, Side.LEFT, false, ButtonMode.AUTO);
            Point real = play(pointer.neutral(), new Point(0, 0));
            for (int i = 0; i < 400; i++) {
                int action = random.nextInt(20);
                List<Report> sent;
                if (action == 0) {
                    sent = pointer.button(1, pointer.buttons() == 0);
                } else if (action == 1) {
                    sent = pointer.goTo(new Point(random.nextInt(2280), random.nextInt(2100)));
                } else if (action == 2 && pointer.buttons() == 0) {
                    sent = pointer.placeAt(new Point(random.nextInt(2280), random.nextInt(2100)));
                } else {
                    sent = pointer.move(random.nextInt(-60, 61), random.nextInt(-60, 61)).reports();
                }
                real = play(sent, real);
                assertTrue(
                        real.distance(pointer.position()) < 10,
                        "semente "
                                + seed
                                + ", passo "
                                + i
                                + ": "
                                + pointer.position()
                                + " e "
                                + real);
            }
        }
    }

    private static Point play(List<Report> reports, Point p) {
        for (Report r : reports) {
            if (r instanceof Report.Absolute a) {
                p = new Point(Math.ceilDiv(a.x() * 1920, 4096), Math.ceilDiv(a.y() * 1080, 4096));
            } else if (r instanceof Report.Relative d) {
                p = THREE.walk(p, d.dx(), d.dy(), null).end();
            }
        }
        return p;
    }

    @Test
    void absoluteScale() { // CA-20, A.3
        assertEquals(0, RemotePointer.scale(0, 2560));
        assertEquals(4094, RemotePointer.scale(2559, 2560));
        assertEquals(4095, RemotePointer.scale(1080, 1080));
        assertEquals(320, RemotePointer.scale(100, 1280));
    }

    @Test
    void absoluteButtonsStayOnPrimary() { // A.8
        RemotePointer pointer = new RemotePointer(TWO, Side.LEFT, false, ButtonMode.ABSOLUTE);
        pointer.placeAt(new Point(900, 1000));
        pointer.button(1, true);
        pointer.move(0, 500);
        assertEquals(new Point(900, 1079), pointer.position());
        pointer.button(1, false);
        pointer.move(0, 500);
        assertEquals(new Point(900, 1579), pointer.position());
    }

    @Test
    void wholeReachIsAlwaysExact() { // RF-105
        RemotePointer pointer = new RemotePointer(TWO, Side.LEFT, true, ButtonMode.AUTO);
        pointer.move(-100, 1000);
        assertTrue(pointer.exact());
        assertFalse(pointer.needsExtraPush());
    }

    @Test
    void calibrationStoresTheRatio() { // RF-102
        Calibration c = Calibration.of(TWO, 1);
        assertEquals(Side.DOWN, c.direction());
        assertEquals(1080, c.start().y());
        ScreenLayout calibrated = c.apply(540);
        assertEquals(2, calibrated.screens().get(1).pixelsPerUnit(), 0.01);
        assertEquals(List.of(0, 1), Calibration.order(TWO));

        RemotePointer pointer = new RemotePointer(calibrated, Side.LEFT, false, ButtonMode.AUTO);
        pointer.placeAt(new Point(900, 1500));
        List<Report> sent = new ArrayList<>(pointer.move(0, 100).reports());
        assertEquals(List.of(50), sent.stream().map(r -> ((Report.Relative) r).dy()).toList());
    }

    @Test
    void entryScreensComeFromTheNumbersAndFallBackToAll() { // RF-155
        assertEquals(0b111, THREE.entry(List.of()));
        assertEquals(0b010, THREE.entry(List.of(2)));
        assertEquals(0b101, THREE.entry(List.of(1, 3, 9)));
        assertEquals(0b111, THREE.entry(List.of(9)), "sem nenhuma tela, todas");
        assertEquals(0b111, THREE.entryMask(0b1000));
    }

    @Test
    void withAllEntryScreensArrivalAndReturnAreAsBefore() { // RF-155, RF-34, RF-59
        for (Side side : Side.values()) {
            int all = THREE.all();
            assertEquals(THREE.returnStrips(side), THREE.entryStrips(side, all));
            for (int i = 0; i <= 100; i++) {
                double fraction = i / 100.0;
                Point arrival = THREE.entryEdge(side, fraction, all);
                assertEquals(THREE.returnEdge(side, fraction), arrival);
                assertEquals(
                        THREE.fraction(side, arrival), THREE.entryFraction(side, arrival, all));
            }
        }
    }

    @Test
    void arrivalIsOnTheEntryScreensInTheSameProportion() { // RF-155
        assertEquals(List.of(new Glow.Strip(1919, 1080, 2160)), TWO.entryStrips(Side.LEFT, 0b10));
        assertEquals(new Point(1919, 1620), TWO.entryEdge(Side.LEFT, 0.5, 0b10));
        assertEquals(0.5, TWO.entryFraction(Side.LEFT, new Point(1919, 1620), 0b10), 0.001);
        assertEquals(
                0,
                TWO.entryFraction(Side.LEFT, new Point(1919, 100), 0b10),
                "fora da extensão, a extremidade mais próxima");
    }

    @Test
    void entryScreenBehindAnotherArrivesAtItsOwnEdge() { // RF-155
        ScreenLayout sideBySide =
                ScreenLayout.parse("0,0,1920,1080,1,principal;1920,0,2560,1440,1");
        assertEquals(
                List.of(new Glow.Strip(1919, 0, 1080)), sideBySide.entryStrips(Side.LEFT, 0b01));
        assertEquals(new Point(1919, 540), sideBySide.entryEdge(Side.LEFT, 0.5, 0b01));
    }

    @Test
    void arrivalInAGapBetweenEntryScreensGoesToTheNearestOne() { // RF-155
        assertEquals(new Point(2279, 1500), THREE.entryEdge(Side.LEFT, 1300 / 2099.0, 0b101));
        assertEquals(new Point(1919, 1079), THREE.entryEdge(Side.LEFT, 1150 / 2099.0, 0b101));
    }

    @Test
    void returnStripsAreTheEdgesFacingTheLocalComputerWithNoScreenAhead() { // RF-98, RF-150
        ScreenLayout sideBySide =
                ScreenLayout.parse("0,0,1920,1080,1,principal;1920,0,2560,1440,1");
        assertEquals(List.of(new Glow.Strip(4479, 0, 1440)), sideBySide.returnStrips(Side.LEFT));
        // Pela esquerda, a parte da tela maior abaixo da menor também fica sem tela adiante.
        assertEquals(
                List.of(new Glow.Strip(0, 0, 1080), new Glow.Strip(1920, 1080, 1440)),
                sideBySide.returnStrips(Side.RIGHT));

        ScreenLayout stacked = ScreenLayout.parse("0,0,1920,1080,1,principal;0,1080,1920,1080,1");
        assertEquals(
                List.of(new Glow.Strip(1919, 0, 1080), new Glow.Strip(1919, 1080, 2160)),
                stacked.returnStrips(Side.LEFT));

        ScreenLayout partial = ScreenLayout.parse("0,0,1920,1080,1,principal;1920,0,1280,720,1");
        assertEquals(
                List.of(new Glow.Strip(1919, 720, 1080), new Glow.Strip(3199, 0, 720)),
                partial.returnStrips(Side.LEFT));
    }
}
