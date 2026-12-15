package io.tallygarden.ledger;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class OverviewDrawerTest {
    private final OverviewDrawer cash = new OverviewDrawer(200, 560);
    private final OverviewDrawer paper = new OverviewDrawer(0, 360);

    @Test public void normalDeckKeepsItsSizeWhenThereIsEnoughRoom() {
        assertEquals(200, OverviewDrawer.cashTravel(600, 400));
        assertEquals(72, OverviewDrawer.cashTravel(400, 400));
        assertEquals(54, OverviewDrawer.cashTravel(300, 400));
    }

    @Test public void dragAndFlickCanRevealCashOrBringTheDrawerBack() {
        assertEquals(0, cash.settle(70, 0));
        assertEquals(0, cash.settle(180, 800));
        assertEquals(200, cash.settle(120, 0));
        assertEquals(200, cash.settle(50, -1200));
        assertEquals(200, cash.settle(420, 800));
        assertEquals(560, cash.settle(320, -800));
        assertEquals(0, cash.tap(200));
        assertEquals(200, cash.tap(0));
        assertEquals(200, cash.tap(560));
    }

    @Test public void cashUsesLogicalStopsAcrossResizeAndModeSwitch() {
        OverviewDrawer taller = new OverviewDrawer(280, 640);
        assertEquals(0, taller.restore(cash.save(0)));
        assertEquals(280, taller.restore(cash.save(200)));
        assertEquals(640, taller.restore(cash.save(560)));
        assertEquals(0, paper.restore(cash.save(0)));
        assertEquals(0, paper.restore(cash.save(200)));
        assertEquals(360, paper.restore(cash.save(560)));
        assertEquals(580, paper.restore(cash.save(780)));
        assertEquals(200, cash.restore(paper.save(0)));
        assertEquals(780, cash.restore(paper.save(580)));
    }

    @Test public void paperKeepsItsOriginalTwoStops() {
        assertEquals(360, paper.tap(0));
        assertEquals(0, paper.tap(360));
        assertEquals(360, paper.settle(190, 0));
        assertEquals(0, paper.settle(170, 0));
        assertEquals(360, paper.settle(60, -1200));
        assertEquals(0, paper.settle(290, 1200));
    }
}
