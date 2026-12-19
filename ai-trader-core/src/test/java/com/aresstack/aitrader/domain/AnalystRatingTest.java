package com.aresstack.aitrader.domain;

import com.aresstack.aitrader.domain.AnalystRating.Recommendation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AnalystRatingTest {
    @Test void germanSellWordingsAreNotReadAsBuy() {
        assertEquals(Recommendation.SELL, Recommendation.parse("Verkaufen"));
        assertEquals(Recommendation.SELL, Recommendation.parse("Verkauf"));
        assertEquals(Recommendation.BUY, Recommendation.parse("Kaufen"));
        assertEquals(Recommendation.BUY, Recommendation.parse("Outperform"));
        assertEquals(Recommendation.SELL, Recommendation.parse("Underperform"));
        assertEquals(Recommendation.HOLD, Recommendation.parse("Halten"));
    }
}
