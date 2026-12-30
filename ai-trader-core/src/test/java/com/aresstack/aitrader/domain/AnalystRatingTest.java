package com.aresstack.aitrader.domain;

import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AnalystRatingTest {
    @Test void germanSellWordingsAreNotReadAsBuy() {
        assertEquals(Recommendation.SELL, Recommendation.parse("Verkaufen"));
        assertEquals(Recommendation.SELL, Recommendation.parse("Verkauf"));
        assertEquals(Recommendation.BUY, Recommendation.parse("Kaufen"));
        assertEquals(Recommendation.BUY, Recommendation.parse("Outperform"));
        assertEquals(Recommendation.SELL, Recommendation.parse("Underperform"));
        assertEquals(Recommendation.HOLD, Recommendation.parse("Halten"));
    }

    @Test void theWordsOfTheAmericanHousesAreKnown() {
        for (String word : new String[]{"Market-Perform", "Sector Perform", "Peer Perform", "In-line", "Equal-weight", "Marktgewichten"}) {
            assertEquals(Recommendation.HOLD, Recommendation.parse(word), word);
        }
        assertEquals(Recommendation.BUY, Recommendation.parse("Sector Outperform"));
        assertEquals(Recommendation.SELL, Recommendation.parse("Untergewichten"));
        assertEquals(Recommendation.BUY, Recommendation.parse("Übergewichten"));
        assertEquals(Recommendation.OTHER, Recommendation.parse("Positive Catalyst Watch"), "a list is no advice");
    }

    @Test void trendsFollowFromWhatWasBefore() {
        AnalystRating raised = new AnalystRating("Bank A", null, null, "Kaufen", Recommendation.HOLD, new BigDecimal("20"), "EUR", "");
        assertEquals(Trend.UP, raised.ratingTrend());
        assertEquals(Trend.UNKNOWN, raised.targetTrend(), "without an old target nothing is claimed");

        AnalystRating kept = new AnalystRating("Bank A", null, null, "Kaufen", null, new BigDecimal("20"), "EUR", "", Trend.SAME, null, Trend.SAME, null, null);
        assertEquals(Recommendation.BUY, kept.previous());
        assertEquals(new BigDecimal("20"), kept.previousTarget());
        assertEquals("", kept.link());

        AnalystRating lowered = new AnalystRating("Bank A", null, null, "Halten", null, new BigDecimal("20"), "EUR", "", Trend.DOWN, new BigDecimal("25"), null, null, null);
        assertEquals(Trend.DOWN, lowered.ratingTrend(), "the direction is known without the word before");
        assertNull(lowered.previous());
        assertEquals(Trend.DOWN, lowered.targetTrend());
    }
}
