package com.aresstack.aitrader.application.volatility;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.stream.Collectors;

/**
 * Reads from the prices of warrants how much fluctuation they count on. A single one says little, because every issuer
 * adds something of his own; the middle of several with a strike near the price does.
 */
public final class WarrantVolatility {
    /** Fewer warrants say more about their issuers than about the share. */
    static final int FEWEST = 3;
    /** Further from the price the volatility in the prices rises for reasons of its own. */
    private static final double NEAR = 0.12;
    /** On its last days a warrant's price hardly depends on the fluctuation any more. */
    private static final int SHORTEST_DAYS = 25;
    private static final double LOWEST = 0.03, HIGHEST = 3;
    /** What counts as comparable with one product. */
    private static final double LIKE_STRIKE = 0.05, LIKE_TERM = 0.35;

    /** One warrant with what its price contains. */
    record Reading(String key, String issuer, double strike, double moneyness, long days, double volatility) {
    }

    private WarrantVolatility() {
    }

    static List<Reading> readings(List<FittingProduct> warrants, LocalDate today) {
        return warrants.stream().map(FittingProduct::answer).flatMap(answer -> reading(answer, today).stream()).toList();
    }

    private static Optional<Reading> reading(ProductAnswer answer, LocalDate today) {
        DerivativeTerms terms = answer.terms();
        double price = answer.underlyingPrice().doubleValue();
        if (terms.strike() == null || terms.valuationDate() == null || answer.impliedVolatility().isEmpty() || !(price > 0)) return Optional.empty();
        double volatility = answer.impliedVolatility().get().doubleValue();
        long days = ChronoUnit.DAYS.between(today, terms.valuationDate());
        if (volatility < LOWEST || volatility > HIGHEST || days < SHORTEST_DAYS) return Optional.empty();
        double strike = terms.strike().doubleValue();
        return Optional.of(new Reading(terms.product().key(), terms.issuer().strip(), strike, strike / price - 1, days, volatility));
    }

    /** What the market expects for the underlying; empty with too few warrants near the price. */
    static Optional<ExpectedVolatility> expected(List<Reading> readings, Instant at) {
        List<Reading> near = readings.stream().filter(reading -> Math.abs(reading.moneyness()) <= NEAR).toList();
        if (near.size() < FEWEST) return Optional.empty();
        // An issuer with a hundred warrants counts as much as one with two.
        Map<String, List<Double>> issuers = near.stream().collect(Collectors.groupingBy(Reading::issuer,
                Collectors.mapping(Reading::volatility, Collectors.toList())));
        List<Double> voices = issuers.size() >= FEWEST ? issuers.values().stream().map(WarrantVolatility::median).toList()
                : near.stream().map(Reading::volatility).toList();
        int days = (int) Math.round(median(near.stream().map(reading -> (double) reading.days()).toList()));
        return Optional.of(new ExpectedVolatility(ExpectedVolatility.Basis.WARRANTS, median(voices), days, near.size(), issuers.size(), "", at));
    }

    /** What warrants with about the same strike and last day contain; empty without enough of them. */
    static OptionalDouble like(String key, double strike, long days, List<Reading> readings) {
        List<Double> alike = readings.stream().filter(reading -> !reading.key().equals(key)).filter(reading -> Math.abs(reading.strike() / strike - 1) <= LIKE_STRIKE
                && Math.abs(reading.days() - days) <= Math.max(20, days * LIKE_TERM)).map(Reading::volatility).toList();
        return alike.size() < FEWEST ? OptionalDouble.empty() : OptionalDouble.of(median(alike));
    }

    private static double median(List<Double> values) {
        List<Double> sorted = values.stream().sorted().toList();
        int middle = sorted.size() / 2;
        return sorted.size() % 2 == 1 ? sorted.get(middle) : (sorted.get(middle - 1) + sorted.get(middle)) / 2;
    }
}
