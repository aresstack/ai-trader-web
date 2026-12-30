package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.statistics.VolatilityComparison;
import com.aresstack.aitrader.domain.statistics.VolatilityComparison.Level;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.Valuation;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

/**
 * Whether a product is dear or cheap for what its underlying usually does. Whoever buys a warrant buys fluctuation: with
 * more of it in the price than there usually was he pays dearly. Whoever buys a discount or bonus certificate sells it,
 * and the same makes his product cheap.
 *
 * @param explanation the figures behind it, and what they mean for whoever buys this product
 */
public record PriceVerdict(Level level, String explanation) {
    /** Below this part of the price nobody notices whether there is more or less fluctuation in it. */
    private static final double NOTICED = 0.01;

    public PriceVerdict {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(explanation, "explanation");
    }

    /**
     * @param usual what the underlying did; {@code null} while unknown
     * @return empty for a product whose price contains no fluctuation, for one without a last day and as long as the past
     *         of the underlying is not known
     */
    public static Optional<PriceVerdict> of(ProductAnswer answer, VolatilityProfile usual, LocalDate today) {
        LocalDate end = answer.terms().valuationDate();
        if (usual == null || end == null || answer.impliedVolatility().isEmpty()) return Optional.empty();
        return usual.compare(answer.impliedVolatility().get().doubleValue(), (int) ChronoUnit.DAYS.between(today, end)).map(comparison -> of(answer, comparison));
    }

    private static PriceVerdict of(ProductAnswer answer, VolatilityComparison comparison) {
        if (comparison.level() == Level.USUAL) return new PriceVerdict(Level.USUAL, comparison.explanation());
        // What one point more of fluctuation does to the price of a piece.
        double point = answer.greeks().map(Valuation.Greeks::vega).map(Number::doubleValue).orElse(1.0);
        double price = answer.ask() == null ? 0 : answer.ask().doubleValue();
        double effect = price <= 0 ? point : point * (comparison.implied() - comparison.span().usual()) * 100 / price;
        if (Math.abs(effect) < NOTICED) return new PriceVerdict(Level.USUAL, comparison.explanation() + " Für dieses Produkt macht das kaum einen Unterschied.");
        if (point > 0) return new PriceVerdict(comparison.level(), comparison.explanation());
        return new PriceVerdict(comparison.level() == Level.DEAR ? Level.CHEAP : Level.DEAR,
                comparison.explanation() + " Dieses Produkt wird durch viel Schwankung billiger, durch wenig teurer.");
    }

    /** One word, e.g. for a column. */
    public String label() {
        return level.label();
    }
}
