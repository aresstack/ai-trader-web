package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.domain.pullback.PullbackNature;
import com.aresstack.aitrader.domain.pullback.PullbackParts;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DecomposerTest {
    private static final int SIZE = 400;
    private final double[] market = Invented.changes(SIZE, 0.0003, 0.01, 11);
    private final double[] sector = Invented.changes(SIZE, 0, 0.008, 12);

    /** Follows the market with the given strength and the sector fully, plus something of its own. */
    private double[] stock(double beta, double ownSpread, long seed) {
        double[] own = Invented.changes(SIZE, 0, ownSpread, seed);
        for (int i = 0; i < SIZE; i++) own[i] += beta * market[i] + sector[i];
        return own;
    }

    private static PriceBars bars(double[] changes) {
        return PriceBars.of(Invented.bars(100, changes));
    }

    private List<Decomposer.Peer> peers(String name) {
        List<Decomposer.Peer> peers = new ArrayList<>();
        for (int i = 0; i < 6; i++) peers.add(new Decomposer.Peer("Chip " + i, name, bars(stock(1.1, 0.004, 100 + i))));
        for (int i = 0; i < 6; i++) {
            double[] others = Invented.plus(Invented.changes(SIZE, 0, 0.012, 200 + i), 0.8, market);
            peers.add(new Decomposer.Peer("Bank " + i, name.isEmpty() ? "" : "Banken", bars(others)));
        }
        return peers;
    }

    @Test void aFallIsSplitIntoMarketSectorAndCompany() {
        int last = SIZE - 1;
        market[last] = -0.01;
        sector[last] = -0.02;
        double[] changes = stock(1.5, 0.004, 1);
        changes[last] = 1.5 * -0.01 - 0.02 - 0.05;
        PriceBars stock = bars(changes);
        PullbackParts parts = new Decomposer(bars(market), "S&P 500").split(stock, Fall.of(stock, PullbackSpan.TODAY).orElseThrow(), "Halbleiter", peers("Halbleiter"), 0);
        assertEquals(1.33, parts.beta(), 0.15, "measured 1.5, pulled a little towards 1");
        assertEquals(-1.35, parts.market(), 0.2);
        assertEquals(-2, parts.sector(), 0.6);
        assertEquals("Halbleiter", parts.sectorName());
        assertEquals(parts.total(), parts.market() + parts.sector() + parts.company(), 1e-9);
        assertEquals(PullbackNature.MIXED == parts.nature() || PullbackNature.ALONE == parts.nature(), true);
        assertTrue(parts.company() < -4, parts.toString());
    }

    @Test void withoutAKnownSectorTheStocksThatMoveAlikeStandForIt() {
        sector[SIZE - 1] = -0.04;
        PriceBars stock = bars(stock(1, 0.004, 1));
        PullbackParts parts = new Decomposer(bars(market), "S&P 500").split(stock, Fall.of(stock, PullbackSpan.TODAY).orElseThrow(), "", peers(""), 0);
        assertTrue(parts.sectorName().startsWith("ähnliche Werte: Chip"), parts.sectorName());
        assertFalse(parts.sectorName().contains("Bank"));
        assertEquals(PullbackNature.WITH_SECTOR, parts.nature());
    }

    @Test void aStockThatFallsWithItsMarketIsCarriedAlong() {
        market[SIZE - 1] = -0.05;
        PriceBars stock = bars(stock(1.2, 0.004, 1));
        PullbackParts parts = new Decomposer(bars(market), "DAX").split(stock, Fall.of(stock, PullbackSpan.TODAY).orElseThrow(), "Halbleiter", peers("Halbleiter"), 0);
        assertEquals(PullbackNature.WITH_MARKET, parts.nature());
        assertTrue(CaseHistory.withMarket(parts.total(), parts.market()));
    }

    @Test void aDividendIsNotBlamedOnTheCompany() {
        double[] changes = stock(1, 0.001, 1);
        changes[SIZE - 1] = -0.045;
        market[SIZE - 1] = 0;
        PriceBars stock = bars(changes);
        PullbackParts parts = new Decomposer(bars(market), "DAX").split(stock, Fall.of(stock, PullbackSpan.TODAY).orElseThrow(), "", List.of(), -4);
        assertEquals(-0.5, parts.total(), 0.01);
        assertNull(parts.sector());
    }

    @Test void aYoungStockIsTakenToMoveLikeItsMarket() {
        double[] young = new double[30];
        young[29] = -0.03;
        PriceBars stock = bars(young);
        PullbackParts parts = new Decomposer(bars(market), "DAX").split(stock, Fall.of(stock, PullbackSpan.TODAY).orElseThrow(), "", peers(""), 0);
        assertEquals(1, parts.beta());
        assertNull(parts.sector());
    }

    @Test void theAverageOfAllStandsForAMarketWithoutAnIndex() {
        List<PriceBars> members = new ArrayList<>();
        for (int i = 0; i < 40; i++) members.add(bars(Invented.plus(Invented.changes(SIZE, 0, 0.01, 300 + i), 1, market)));
        PriceBars mean = PriceBars.mean(members);
        assertEquals(SIZE - 1, mean.size(), "the first day has no change");
        double expected = bars(market).change(100, 390), found = mean.change(mean.at(members.getFirst().day(100)), mean.at(members.getFirst().day(390)));
        assertEquals(expected, found, 0.05);
    }
}
