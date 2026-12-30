package com.aresstack.aitrader.analysis.statistics;

import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.domain.statistics.SpanRisk;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fluctuation and beta over several spans, by the same rules as the figures of the last year. */
class SpanMeasureTest {
    private static final int DAYS = 1_400;
    private static final double[] MARKET = Days.noise(1, DAYS, 0.01), OWN = Days.noise(2, DAYS, 0.01);
    private static final PriceHistory INDEX = Days.history("DEMOIX", "Demo-Index", 0, Days.closes(DAYS, day -> MARKET[day]));

    @Test void theYearIsTheOneShownEverywhereElse() {
        PriceHistory share = Days.history("DEMO", Days.closes(DAYS, day -> 1.4 * MARKET[day] + OWN[day]));
        List<SpanRisk> spans = SpanMeasure.of(share, INDEX);
        assertEquals(List.of(5, 20, 60, 250, 750, 1_250), spans.stream().map(SpanRisk::sessions).toList());
        SpanRisk year = spans.get(3);
        assertEquals(VolatilityMeasure.of(share).orElseThrow().spans().getLast().recent(), year.volatility(), 1e-12);
        assertEquals(BetaMeasure.of(share, INDEX).orElseThrow(), year.market());
        assertEquals("Demo-Index", year.market().index());
    }

    @Test void aLongSpanKnowsMoreThanTheLastYear() {
        // Four calm years and a wild one.
        PriceHistory share = Days.history("DEMO", Days.closes(DAYS, day -> (day < DAYS - 250 ? 0.5 : 3) * MARKET[day]));
        List<SpanRisk> spans = SpanMeasure.of(share, INDEX);
        assertTrue(spans.get(3).volatility() > 1.5 * spans.get(5).volatility());
        assertTrue(spans.get(3).market().beta() > 1.5 * spans.get(5).market().beta());
        assertFalse(spans.getFirst().telling());
        assertTrue(spans.get(2).telling());
    }

    @Test void aYoungShareHasTheSpansItsPricesReachBackFor() {
        double[] closes = Days.closes(40, day -> MARKET[day + DAYS - 40]);
        PriceHistory young = Days.history("DEMO", "Demo", DAYS - 40, closes);
        assertEquals(List.of(5, 20), SpanMeasure.of(young, INDEX).stream().map(SpanRisk::sessions).toList());
        assertEquals(1, SpanMeasure.of(young, INDEX).getFirst().market().beta(), 1e-9);
        assertNull(SpanMeasure.of(young, null).getFirst().market());
        assertEquals(List.of(), SpanMeasure.of(Days.history("DEMO", 100, 101, 102), INDEX));
    }
}
