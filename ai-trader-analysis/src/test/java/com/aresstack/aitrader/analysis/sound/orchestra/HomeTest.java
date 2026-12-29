package com.aresstack.aitrader.analysis.sound.orchestra;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HomeTest {
    private static double[] steady(int count) {
        return Courses.closes(Courses.candles(count, 86_400, 0, Courses.rising(100, 0.0005)));
    }

    @Test void aShareThatRunsAsBeforeIsAtHomeAlsoWhileItRises() {
        double[] closes = steady(300);
        Home.Corridor corridor = Home.Corridor.of(closes);
        assertTrue(corridor.holds());
        double last = closes[closes.length - 1];
        assertEquals(Home.State.HOME, corridor.at(last).state());
        assertTrue(Math.abs(corridor.at(last).deviation()) < 1);
        // The corridor rises with the share: the price of 100 days ago would be far below it today.
        assertEquals(Home.State.AWAY, corridor.at(closes[closes.length - 100]).state());
        assertTrue(corridor.at(closes[closes.length - 100]).deviation() < -1);
    }

    @Test void aPriceOutsideTheCorridorIsAwayWhileTheCorridorStillHolds() {
        Home.Corridor corridor = Home.Corridor.of(steady(300));
        double middle = Math.exp(corridor.middle());
        assertEquals(Home.State.AWAY, corridor.at(middle * 0.9).state());
        assertEquals(Home.State.AWAY, corridor.at(middle * 1.1).state());
    }

    @Test void newPricesAreCheckedAgainstTheCorridorBeforeTheyChangeIt() {
        double[] closes = steady(300);
        Home.Corridor before = Home.Corridor.of(closes);
        // Three days far below: the line does not move, the corridor holds, the price is away.
        for (int i = closes.length - 3; i < closes.length; i++) closes[i] *= 0.9;
        Home.Corridor shaken = Home.Corridor.of(closes);
        assertTrue(shaken.holds());
        assertEquals(before.middle(), shaken.middle(), 1e-9);
        assertEquals(before.halfWidth(), shaken.halfWidth(), 1e-9);
    }

    @Test void manyClosesOutsideOnOneSideEndTheCorridor() {
        double[] closes = steady(300);
        // Ten days far above anything the share has traded at: no corridor holds, and nothing is known up there.
        for (int i = closes.length - 10; i < closes.length; i++) closes[i] *= 1.4;
        Home.Corridor broken = Home.Corridor.of(closes);
        assertFalse(broken.holds());
        assertEquals(Home.State.FLOATING, broken.at(closes[closes.length - 1] * 1.2).state());
        // Back where the market traded for months: old ground.
        assertEquals(Home.State.OLD_GROUND, broken.at(closes[150]).state());
    }

    @Test void tooFewPricesTellNothing() {
        assertNull(Home.Corridor.of(steady(30)));
        assertEquals(Home.State.UNKNOWN, Home.Corridor.of(steady(300)).at(0).state());
    }
}
