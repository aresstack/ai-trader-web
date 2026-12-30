package com.aresstack.aitrader.application.analysts;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.HouseRecord;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * One analyst's rating as a list shows it: next to what is known of its house and to today's price.
 *
 * @param house    {@link HouseRecord#UNKNOWN} when nothing is known of it
 * @param target   the price target in the currency the share is quoted in, so that targets can be compared; null
 *                 without a target or without an exchange rate
 * @param distance from today's price to the target, in percent of the price; null when it cannot be said
 * @param gap      why {@link #distance} cannot be said, in words for the user; empty when it is known or there is no target
 * @param doubt    why the rating says little, in words for the user; empty when nothing speaks against it
 */
public record RatingRow(AnalystRating rating, HouseRecord house, BigDecimal target, Double distance, String gap, String doubt) {
    /** Whether the row steps back behind the others. */
    public boolean pale() {
        return !doubt.isEmpty();
    }

    /**
     * @param houses what is known of a house by its name
     * @param price  today's price of the share; null when unknown
     * @param today  the user's day
     */
    public static List<RatingRow> of(List<AnalystRating> ratings, Function<String, Optional<HouseRecord>> houses, Money price,
                                     CurrencyRates rates, RatingWeight weight, LocalDate today) {
        return ratings.stream().map(rating -> {
            HouseRecord house = houses.apply(rating.house()).orElse(HouseRecord.UNKNOWN);
            String doubt = weight.doubt(rating, house, today);
            if (rating.targetPrice() == null) return new RatingRow(rating, house, null, null, "", doubt);
            if (rating.currency().isBlank()) return new RatingRow(rating, house, null, null, "Die Quelle nennt keine Währung.", doubt);
            if (price == null || price.currency().isBlank()) return new RatingRow(rating, house, rating.targetPrice(), null, "Der aktuelle Kurs ist noch nicht da.", doubt);
            boolean same = CurrencyUnit.same(rating.currency(), price.currency());
            BigDecimal target = same ? rating.targetPrice()
                    : rates.rate(rating.currency(), price.currency()).map((ExchangeRate rate) -> rate.convert(rating.targetPrice())).orElse(null);
            if (target == null) return new RatingRow(rating, house, null, null, rates.missing(rating.currency(), price.currency()), doubt);
            if (price.amount().signum() <= 0) return new RatingRow(rating, house, target, null, "", doubt);
            return new RatingRow(rating, house, target, (target.doubleValue() / price.amount().doubleValue() - 1) * 100, "", doubt);
        }).toList();
    }
}
