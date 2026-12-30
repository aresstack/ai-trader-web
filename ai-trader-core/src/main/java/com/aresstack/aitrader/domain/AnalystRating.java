package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;

/**
 * One analyst's call as the provider published it.
 *
 * @param house             bank or research house
 * @param date              publication date, null when not shown
 * @param recommendation    normalised call; {@link Recommendation#OTHER} keeps the raw text
 * @param rawRecommendation the provider's wording, e.g. "Overweight"
 * @param previous          the previous call when the provider shows a change, otherwise null
 * @param targetPrice       price target, null when not shown
 */
public record AnalystRating(String house, LocalDate date, Recommendation recommendation, String rawRecommendation,
                            Recommendation previous, BigDecimal targetPrice, String currency, String note) {
    /** Buy, hold and sell in the usual sense; everything else keeps its raw wording. */
    public enum Recommendation {
        BUY, HOLD, SELL, OTHER;

        /** Map common German and English wordings; unknown ones stay OTHER. */
        public static Recommendation parse(String text) {
            if (text == null) return OTHER;
            String lower = text.strip().toLowerCase(Locale.ROOT);
            if (lower.isEmpty()) return OTHER;
            // Sell first: "Verkaufen" and "Verkauf" contain "kauf".
            if (lower.contains("verkauf") || lower.contains("sell") || lower.contains("underweight") || lower.contains("underperform")
                    || lower.contains("untergewichten") || lower.contains("reduzieren") || lower.contains("reduce")) return SELL;
            if (lower.contains("kauf") || lower.contains("buy") || lower.contains("overweight") || lower.contains("outperform")
                    || lower.contains("übergewichten") || lower.contains("akkumulieren") || lower.contains("accumulate")
                    || lower.contains("aufstocken") || lower.contains("add")) return BUY;
            if (lower.contains("halt") || lower.contains("hold") || lower.contains("neutral") || lower.contains("equal")
                    || lower.contains("gleichgewichten")
                    || lower.contains("market-perform") || lower.contains("market perform") || lower.contains("sector perform")) return HOLD;
            return OTHER;
        }
    }

    public AnalystRating {
        house = house == null ? "" : house;
        recommendation = recommendation == null ? Recommendation.parse(rawRecommendation) : recommendation;
        rawRecommendation = rawRecommendation == null ? "" : rawRecommendation;
        currency = currency == null ? "" : currency;
        note = note == null ? "" : note;
    }
}
