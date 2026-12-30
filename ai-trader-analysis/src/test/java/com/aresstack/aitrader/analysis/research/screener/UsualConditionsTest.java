package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorPlacement;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.research.screener.Condition.Comparison;
import com.aresstack.aitrader.analysis.research.screener.Condition.Relation;
import com.aresstack.aitrader.analysis.research.screener.UsualConditions.Line;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UsualConditionsTest {
    private static final MarketFacts MARKET = Shares.demo("2026-12-30T22:00:00Z");

    private static StockSearch search(Condition... conditions) {
        return UsualConditions.ordered(new StockSearch("own", "Eigene", "", List.of(conditions), null, false));
    }

    @Test void everyPickCanBeStoredReadAndJudged() {
        List<Condition> picks = new ArrayList<>();
        for (Measure measure : Measure.values()) picks.add(UsualConditions.of(measure));
        for (IndicatorPlacement placement : IndicatorPlacement.values()) {
            for (IndicatorType type : UsualConditions.indicators(placement)) picks.add(UsualConditions.of(type));
        }
        for (Sector sector : Sector.values()) picks.add(UsualConditions.of(sector));
        picks.add(UsualConditions.pattern());
        for (Condition pick : picks) {
            assertEquals(pick, ConditionText.read(ConditionText.write(pick)), ConditionText.write(pick));
            assertFalse(ConditionText.describe(pick).contains("null"), ConditionText.describe(pick));
            SearchResult result = SearchRun.run(search(pick), MARKET);
            // Profit figures and dates are not known for every company; everything from prices is.
            assertTrue(result.assessed() >= 35, ConditionText.describe(pick) + " judged only " + result.assessed());
        }
    }

    @Test void theLinesOfAnIndicatorHaveNames() {
        assertEquals(List.of("upper", "lower"), UsualConditions.lines(IndicatorType.BOLLINGER).stream().map(Line::key).filter(key -> !key.equals("middle")).toList());
        assertTrue(UsualConditions.lines(IndicatorType.MACD).stream().anyMatch(line -> line.key().equals("signal")));
        for (IndicatorPlacement placement : IndicatorPlacement.values()) {
            for (IndicatorType type : UsualConditions.indicators(placement)) assertFalse(UsualConditions.lines(type).isEmpty(), type.label());
        }
    }

    @Test void hitsAreSortedByWhatWasAskedFor() {
        StockSearch low = search(UsualConditions.of(Measure.PRICE), UsualConditions.of(IndicatorType.RSI));
        assertEquals(Operand.of(IndicatorSpec.of(IndicatorType.RSI)), low.order(), "the price above its average says nothing about the order");
        assertFalse(low.descending(), "the lowest RSI first");
        StockSearch high = search(UsualConditions.of(Measure.DIVIDEND_YIELD));
        assertEquals(Operand.of(Measure.DIVIDEND_YIELD), high.order());
        assertTrue(high.descending());
        assertNull(search(UsualConditions.pattern()).order(), "the newest pattern first");
        assertEquals(Operand.of(Measure.CHANGE), search(UsualConditions.of(Sector.ENERGY)).order());
        assertEquals(Relation.CROSSED_ABOVE, ((Comparison) UsualConditions.of(IndicatorType.MACD)).relation());
    }

    @Test void theMarketKnowsWhenItWasRead() {
        assertTrue(MARKET.dayOver());
        assertTrue(MARKET.readAt().isPresent());
    }
}
