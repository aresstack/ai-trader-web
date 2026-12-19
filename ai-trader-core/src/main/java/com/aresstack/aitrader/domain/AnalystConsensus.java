package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Aggregated analyst view. {@code derived} says who did the aggregation: false means the
 * provider published these numbers, true means AiTrader computed them from single ratings.
 * The two must never be mixed up, so both can be shown side by side.
 *
 * @param analystCount number of analysts behind the figures, null when not stated
 */
public record AnalystConsensus(int buy, int hold, int sell, Integer analystCount, BigDecimal averageTarget,
                               BigDecimal highTarget, BigDecimal lowTarget, String currency, LocalDate asOf, boolean derived) {
    public AnalystConsensus {
        currency = currency == null ? "" : currency;
    }

    public int total() {
        return buy + hold + sell;
    }

    /** Compute the consensus AiTrader-side from single ratings; empty when there are none. */
    public static AnalystConsensus derive(List<AnalystRating> ratings) {
        Objects.requireNonNull(ratings, "ratings");
        int buy = 0;
        int hold = 0;
        int sell = 0;
        BigDecimal sum = BigDecimal.ZERO;
        BigDecimal high = null;
        BigDecimal low = null;
        int targets = 0;
        String currency = "";
        LocalDate latest = null;
        for (AnalystRating rating : ratings) {
            switch (rating.recommendation()) {
                case BUY -> buy++;
                case HOLD -> hold++;
                case SELL -> sell++;
                case OTHER -> { }
            }
            if (rating.targetPrice() != null) {
                sum = sum.add(rating.targetPrice());
                targets++;
                high = high == null || rating.targetPrice().compareTo(high) > 0 ? rating.targetPrice() : high;
                low = low == null || rating.targetPrice().compareTo(low) < 0 ? rating.targetPrice() : low;
                if (currency.isEmpty()) currency = rating.currency();
            }
            if (rating.date() != null && (latest == null || rating.date().isAfter(latest))) latest = rating.date();
        }
        BigDecimal average = targets == 0 ? null : sum.divide(BigDecimal.valueOf(targets), 2, RoundingMode.HALF_UP);
        return new AnalystConsensus(buy, hold, sell, ratings.isEmpty() ? null : ratings.size(), average, high, low, currency, latest, true);
    }
}
