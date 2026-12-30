package com.aresstack.aitrader.domain;

import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;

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

    /** Compute the consensus AiTrader-side from single ratings; price targets in another currency than most of them are left out. */
    public static AnalystConsensus derive(List<AnalystRating> ratings) {
        return derive(ratings, (target, currency) -> Optional.empty());
    }

    /**
     * Compute the consensus AiTrader-side from single ratings. Houses name their price targets in pence, euros or
     * dollars for the same share, and an average over those is no price at all; so they are brought into the currency
     * most of them are in.
     *
     * @param exchange an amount in another currency; empty without a rate, that target is left out then
     */
    public static AnalystConsensus derive(List<AnalystRating> ratings, BiFunction<Money, String, Optional<Money>> exchange) {
        Objects.requireNonNull(ratings, "ratings");
        String currency = common(ratings);
        int buy = 0;
        int hold = 0;
        int sell = 0;
        BigDecimal sum = BigDecimal.ZERO;
        BigDecimal high = null;
        BigDecimal low = null;
        int targets = 0;
        LocalDate latest = null;
        for (AnalystRating rating : ratings) {
            switch (rating.recommendation()) {
                case BUY -> buy++;
                case HOLD -> hold++;
                case SELL -> sell++;
                case OTHER -> { }
            }
            BigDecimal target = target(rating, currency, exchange);
            if (target != null) {
                sum = sum.add(target);
                targets++;
                high = high == null || target.compareTo(high) > 0 ? target : high;
                low = low == null || target.compareTo(low) < 0 ? target : low;
            }
            if (rating.date() != null && (latest == null || rating.date().isAfter(latest))) latest = rating.date();
        }
        BigDecimal average = targets == 0 ? null : sum.divide(BigDecimal.valueOf(targets), 2, RoundingMode.HALF_UP);
        return new AnalystConsensus(buy, hold, sell, ratings.isEmpty() ? null : ratings.size(), average, high, low, currency, latest, true);
    }

    /** The currency most of the targets are in, of equally frequent ones the first; empty when none is named. */
    private static String common(List<AnalystRating> ratings) {
        Map<String, Integer> named = new LinkedHashMap<>();
        for (AnalystRating rating : ratings) {
            if (rating.targetPrice() != null && !rating.currency().isBlank()) named.merge(rating.currency(), 1, Integer::sum);
        }
        return named.entrySet().stream().reduce((first, second) -> second.getValue() > first.getValue() ? second : first).map(Map.Entry::getKey).orElse("");
    }

    /** The target in the common currency, where the rating names none as it stands; null without one or without a rate. */
    private static BigDecimal target(AnalystRating rating, String currency, BiFunction<Money, String, Optional<Money>> exchange) {
        if (rating.targetPrice() == null || rating.currency().isBlank() || rating.currency().equals(currency)) return rating.targetPrice();
        return exchange.apply(new Money(rating.targetPrice(), rating.currency()), currency)
                .map(money -> money.amount().setScale(2, RoundingMode.HALF_UP)).orElse(null);
    }
}
