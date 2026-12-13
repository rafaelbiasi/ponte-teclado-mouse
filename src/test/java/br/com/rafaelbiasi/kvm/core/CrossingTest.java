package br.com.rafaelbiasi.kvm.core;

import static br.com.rafaelbiasi.kvm.core.Crossing.Stage.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/**
 * Etapas da travessia sem o {@link Controller} (RF-31 e RF-57). As regras de quando cada passagem
 * acontece estão em {@link ControllerTest}.
 */
class CrossingTest {
    private final Crossing crossing = new Crossing();

    private void atReturnEdgeWithSomethingPressed() {
        crossing.ready();
        crossing.entering(new Point(10, 20));
        crossing.away();
        crossing.pending();
    }

    @Test
    void thePortalWorksOnlyAfterMovingAwayFromTheEdge() { // RF-31
        assertEquals(LOCAL_NEAR, crossing.stage());
        assertFalse(crossing.portalReady());
        crossing.ready();
        assertTrue(crossing.portalReady());
        crossing.notReady();
        assertEquals(LOCAL_NEAR, crossing.stage());
    }

    @Test
    void theReturnEdgeWorksOnlyAfterMovingAwayFromItSinceTheCrossing() { // RF-57
        crossing.ready();
        crossing.entering(new Point(10, 20));
        assertEquals(REMOTE_ARRIVED, crossing.stage());
        assertFalse(crossing.portalReady(), "o portal não funciona no computador remoto");
        assertFalse(crossing.returnEdgeWorks());
        crossing.pending();
        assertFalse(crossing.returnPending(), "sem afastamento, não há volta a esperar");
        crossing.away();
        assertTrue(crossing.returnEdgeWorks());
        assertEquals(new Point(10, 20), crossing.lastLocal());
    }

    @Test
    void aPendingReturnCanBeDroppedOrRecentered() { // RF-57, RF-104
        atReturnEdgeWithSomethingPressed();
        assertTrue(crossing.returnPending());
        assertTrue(crossing.returnEdgeWorks());
        crossing.dropped();
        assertEquals(REMOTE_AWAY, crossing.stage());
        crossing.pending();
        crossing.push(true, 5);
        crossing.recentered();
        assertEquals(REMOTE_AWAY, crossing.stage());
        assertEquals(1, crossing.push(true, 1), "o empurrão recomeça");
    }

    @Test
    void notReadyChangesNothingDuringRemoteControl() {
        atReturnEdgeWithSomethingPressed();
        crossing.notReady();
        assertEquals(RETURN_PENDING, crossing.stage());
    }

    @Test
    void leavingGoesBackToTheEdgeOfThePortal() {
        atReturnEdgeWithSomethingPressed();
        crossing.push(true, 3);
        crossing.left();
        assertEquals(LOCAL_NEAR, crossing.stage());
        assertFalse(crossing.returnPending());
        assertEquals(1, crossing.push(true, 1));
    }

    @Test
    void pushesAddUpOnlyWhileTheyCount() { // RF-57
        assertEquals(2, crossing.push(true, 2));
        assertEquals(5, crossing.push(true, 3));
        assertEquals(0, crossing.push(false, 4));
        assertEquals(4, crossing.push(true, 4));
    }

    @Test
    void theReleaseHintIsShownAndDroppedOnce() {
        assertFalse(crossing.dropReleaseHint());
        assertTrue(crossing.showReleaseHint());
        assertFalse(crossing.showReleaseHint(), "já à mostra");
        assertTrue(crossing.dropReleaseHint());
        assertTrue(crossing.showReleaseHint());
        crossing.entering(new Point(0, 0));
        assertFalse(crossing.dropReleaseHint(), "a ida tira a orientação");
    }

    @Test
    void fractionsOfAPixelAreKeptForTheNextMove() {
        assertNull(crossing.scaled(1, 0, 0.5));
        assertEquals(new Point(1, 0), crossing.scaled(1, 0, 0.5));
        assertEquals(new Point(-1, 3), crossing.scaled(-1, 2, 1.5));
        assertEquals(new Point(1, 0), crossing.scaled(3, 0, 0.5), "sobrou -0,5 em x");
        crossing.entering(new Point(0, 0));
        assertNull(crossing.scaled(1, 1, 0.5), "a ida recomeça as frações");
    }
}
