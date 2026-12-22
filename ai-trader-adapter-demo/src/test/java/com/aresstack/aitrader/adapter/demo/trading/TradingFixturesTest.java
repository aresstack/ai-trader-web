package com.aresstack.aitrader.adapter.demo.trading;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.n;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pins the numbers of the shared reference case, so no package tests against drifted data. */
class TradingFixturesTest {

    @Test
    void referencePositionCostsTwoThousandTwenty() {
        List<FifoLots.Lot> lots = TradingFixtures.referenceLots();
        assertEquals(1, lots.size());
        assertEquals(0, n("1000").compareTo(lots.get(0).quantity()));
        assertEquals(0, n("2020").compareTo(lots.get(0).cost()));
        assertEquals(0, n("2.02").compareTo(lots.get(0).unitCost()));
    }

    @Test
    void halvesAtTheFirstLimitReachTheThresholdAndTheRestOnlyAtTwoEuro() {
        BigDecimal threshold = n(TradingFixtures.FEE_THRESHOLD);
        assertEquals(0, n("472").compareTo(VolumeOperator.GTE.minimumQuantity(threshold, n("2.12"))));
        assertEquals(0, n("500").compareTo(VolumeOperator.GTE.minimumQuantity(threshold, n("2.00"))));
        assertEquals(0, n("501").compareTo(VolumeOperator.GT.minimumQuantity(threshold, n("2.00"))));
        assertEquals(0, n("521").compareTo(VolumeOperator.GTE.minimumQuantity(threshold, n("1.92"))));
        assertTrue(VolumeOperator.GTE.satisfied(n("500").multiply(n("2.00")), threshold));
        assertFalse(VolumeOperator.GT.satisfied(n("500").multiply(n("2.00")), threshold));
        assertFalse(VolumeOperator.GTE.satisfied(n("500").multiply(n("1.92")), threshold));
    }

    @Test
    void tariffIsValidOnItsBoundaryDaysOnly() {
        FeeRule free = TradingFixtures.tariff().rules().get(0);
        assertTrue(free.validOn(TradingFixtures.TARIFF_FROM));
        assertTrue(free.validOn(TradingFixtures.TARIFF_TO));
        assertFalse(free.validOn(TradingFixtures.TARIFF_FROM.minusDays(1)));
        assertFalse(free.validOn(TradingFixtures.TARIFF_TO.plusDays(1)));
        assertTrue(free.volumeMatches(n("1000")));
        assertFalse(free.volumeMatches(n("999.99")));
    }

    @Test
    void candlesBuildAClosedSeries() {
        BarSeries series = TradingFixtures.series(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY,
                TradingFixtures.candles(TradingFixtures.NOW.minusSeconds(86_400L * 10), AggregationPeriod.ONE_DAY,
                        TradingFixtures.concat(TradingFixtures.flat(3, "100"), new String[][] {{"100", "101", "92", "93"}})));
        assertEquals(4, series.closedCandles().size());
    }
}
