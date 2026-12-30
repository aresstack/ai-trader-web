package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Locale;

/**
 * One analyst's call as the provider published it.
 *
 * @param house             bank or research house
 * @param date              publication date, null when not shown
 * @param recommendation    normalised call; {@link Recommendation#OTHER} keeps the raw text
 * @param rawRecommendation the provider's wording, e.g. "Overweight"
 * @param previous          the previous call as far as the provider names it, otherwise null
 * @param targetPrice       price target, null when not shown
 * @param note              the headline of the call as published, or another remark of the provider
 * @param ratingTrend       which way the call went; known without {@code previous} when a headline only says "lowers"
 * @param previousTarget    the price target before this call, null when the provider does not name it
 * @param targetTrend       which way the price target went; known without {@code previousTarget} likewise
 * @param time              time of day of the publication, null when not shown
 * @param link              the provider's page about this very call without anything of a session, or empty
 */
public record AnalystRating(String house, LocalDate date, Recommendation recommendation, String rawRecommendation,
                            Recommendation previous, BigDecimal targetPrice, String currency, String note,
                            Trend ratingTrend, BigDecimal previousTarget, Trend targetTrend, LocalTime time, String link) {
    /** A call of which only the outcome is known; the trends follow from what was before, where that is given. */
    public AnalystRating(String house, LocalDate date, Recommendation recommendation, String rawRecommendation,
                         Recommendation previous, BigDecimal targetPrice, String currency, String note) {
        this(house, date, recommendation, rawRecommendation, previous, targetPrice, currency, note, null, null, null, null, "");
    }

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
                    || lower.contains("untergewichten") || lower.contains("reduzieren") || lower.contains("reduce")
                    || lower.matches("negativ|negative")) return SELL;
            if (lower.contains("kauf") || lower.contains("buy") || lower.contains("overweight") || lower.contains("outperform")
                    || lower.contains("übergewichten") || lower.contains("akkumulieren") || lower.contains("accumulate")
                    || lower.contains("aufstocken") || lower.contains("add") || lower.matches("positiv|positive")) return BUY;
            // "Market-perform", "sector perform" and "peer perform" are left once the two extremes are out.
            if (lower.contains("halt") || lower.contains("hold") || lower.contains("neutral") || lower.contains("equal")
                    || lower.contains("gewichten") || lower.contains("market weight") || lower.contains("perform")
                    || lower.matches("in[- ]?line")) return HOLD;
            return OTHER;
        }

        /** The call in the user's words; empty for a wording that is none of the three. */
        public String label() {
            return switch (this) {
                case BUY -> "Kaufen";
                case HOLD -> "Halten";
                case SELL -> "Verkaufen";
                case OTHER -> "";
            };
        }

        /** From one call to the next; unknown when one of them is none of the three. */
        public static Trend between(Recommendation before, Recommendation now) {
            if (before == null || now == null || before == OTHER || now == OTHER) return Trend.UNKNOWN;
            // Declared from the best call to the worst.
            return before == now ? Trend.SAME : now.ordinal() < before.ordinal() ? Trend.UP : Trend.DOWN;
        }
    }

    public AnalystRating {
        house = house == null ? "" : house;
        recommendation = recommendation == null ? Recommendation.parse(rawRecommendation) : recommendation;
        rawRecommendation = rawRecommendation == null ? "" : rawRecommendation;
        currency = currency == null ? "" : currency;
        note = note == null ? "" : note;
        link = link == null ? "" : link;
        if (ratingTrend == null || ratingTrend == Trend.UNKNOWN) ratingTrend = Recommendation.between(previous, recommendation);
        if (targetTrend == null || targetTrend == Trend.UNKNOWN) targetTrend = Trend.between(previousTarget, targetPrice);
        // What was left as it was has the same value before.
        if (ratingTrend == Trend.SAME && previous == null && recommendation != Recommendation.OTHER) previous = recommendation;
        if (targetTrend == Trend.SAME && previousTarget == null) previousTarget = targetPrice;
    }
}
