package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.finder.Opinion.Level;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpinionTest {
    private static final TraderProfile PROFILE = TraderProfile.standard();
    private static final BigDecimal NOW = new BigDecimal("190.50");

    @Test
    void whatNobodySaidIsWhatTheUserUsuallyTrades() {
        Expectation usual = Opinion.usual(View.RISES).at(PROFILE, NOW, 0.3);
        assertEquals(UsualExpectation.of(PROFILE, NOW, 0.3, View.RISES), usual);
        Expectation longer = Opinion.usual(View.RISES).withDays(180).at(PROFILE, NOW, 0.3);
        assertEquals(180, longer.days());
        assertTrue(longer.target().compareTo(usual.target()) > 0, "more time, more distance");
        assertEquals(PROFILE.stakePerTrade(), longer.stake());
        assertEquals(PROFILE.lossPerTrade(), longer.maxLoss());
    }

    @Test
    void aDistanceCountsFromThePresentPriceAndAPriceStaysAPrice() {
        Opinion tenPercent = Opinion.usual(View.RISES).aimingAt(Level.away(BigDecimal.TEN), NOW).withDays(90);
        assertEquals("209.55", tenPercent.at(PROFILE, NOW, 0.3).target().toPlainString());
        assertEquals("110.00", tenPercent.at(PROFILE, new BigDecimal("100"), 0.3).target().toPlainString());
        Opinion price = Opinion.usual(View.RISES).aimingAt(Level.at(new BigDecimal("212")), NOW).withStop(Level.away(new BigDecimal("-5")));
        assertEquals("212", price.at(PROFILE, NOW, 0.3).target().toPlainString());
        assertEquals("180.98", price.at(PROFILE, NOW, 0.3).stop().toPlainString());
        assertNull(price.withStop(Level.NONE).at(PROFILE, NOW, 0.3).stop());
    }

    @Test
    void whereTheTargetLiesSaysWhetherTheShareRises() {
        Opinion falls = Opinion.usual(View.RISES).withStop(Level.away(new BigDecimal("-5"))).aimingAt(Level.at(new BigDecimal("170")), NOW);
        assertEquals(View.FALLS, falls.view());
        assertEquals(Level.away(new BigDecimal("5")), falls.stop(), "the stop changes sides as well");
        assertEquals(View.SIDEWAYS, falls.aimingAt(Level.at(NOW), NOW).view());
        assertNull(falls.aimingAt(Level.at(NOW), NOW).target());
        assertEquals(View.RISES, falls.aimingAt(Level.away(BigDecimal.ONE), NOW).view());
    }

    @Test
    void theOtherDirectionMirrorsDistancesAndForgetsPrices() {
        Opinion percent = Opinion.usual(View.RISES).aimingAt(Level.away(BigDecimal.TEN), NOW).withView(View.FALLS);
        assertEquals(Level.away(new BigDecimal("-10")), percent.target());
        Opinion price = Opinion.usual(View.RISES).aimingAt(Level.at(new BigDecimal("212")), NOW).withStop(Level.NONE).withView(View.FALLS);
        assertNull(price.target());
        assertSame(Level.NONE, price.stop(), "no stop stays no stop");
        assertTrue(price.at(PROFILE, NOW, 0.3).target().compareTo(NOW) < 0);
        assertNull(percent.withView(View.SIDEWAYS).target());
        assertEquals(NOW, percent.withView(View.SIDEWAYS).at(PROFILE, NOW, 0.3).target());
    }

    @Test
    void aLevelThePriceHasPassedCountsAsLeftOpen() {
        Opinion old = Opinion.usual(View.RISES).aimingAt(Level.at(new BigDecimal("212")), NOW).withStop(Level.at(new BigDecimal("180")));
        Expectation above = old.at(PROFILE, new BigDecimal("215"), 0.3);
        assertTrue(above.target().compareTo(new BigDecimal("215")) > 0);
        assertEquals("180", above.stop().toPlainString());
        Expectation below = old.at(PROFILE, new BigDecimal("178"), 0.3);
        assertEquals("212", below.target().toPlainString());
        assertTrue(below.stop().compareTo(new BigDecimal("178")) < 0);
    }

    @Test
    void whoeverSaidEverythingIsTakenAtTheirWord() {
        // An idea may buy later at another price, so its stop may lie above the present one.
        Expectation said = new Expectation(View.RISES, new BigDecimal("220"), 30, Money.eur("1000"), Money.eur("50"), new BigDecimal("195"));
        Opinion opinion = Opinion.of(said);
        assertEquals(Optional.of(said), opinion.exact());
        assertEquals(said, opinion.at(PROFILE, NOW, 0.3));
        Expectation quiet = new Expectation(View.SIDEWAYS, new BigDecimal("188"), 30, Money.eur("1000"), null);
        assertEquals(quiet, Opinion.of(quiet).at(PROFILE, NOW, 0.3));
        assertTrue(Opinion.usual(View.RISES).exact().isEmpty());
        assertTrue(opinion.withStop(null).exact().isEmpty());
    }

    @Test
    void pricesAreConvertedAndDistancesAreNot() {
        Opinion opinion = Opinion.usual(View.RISES).aimingAt(Level.at(new BigDecimal("212")), NOW).withStop(Level.away(new BigDecimal("-5")));
        Opinion converted = opinion.converted(price -> price.multiply(new BigDecimal("2"))).orElseThrow();
        assertEquals("424", converted.target().price().toPlainString());
        assertEquals(opinion.stop(), converted.stop());
        assertTrue(opinion.converted(price -> null).isEmpty());
        assertEquals(Opinion.usual(View.FALLS), Opinion.usual(View.FALLS).converted(price -> null).orElseThrow());
    }
}
