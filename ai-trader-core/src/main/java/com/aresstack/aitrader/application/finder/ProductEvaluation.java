package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.finder.FinderRows.Row;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductNames;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Turns products read from a finder into answers for an expectation, best first. Asks nobody, so a target
 * can be moved and everything worked out again.
 */
final class ProductEvaluation {
    /** A volatility this far below that of the neighbours means that the row was misread, not that the product is cheap. */
    private static final double IMPLAUSIBLE = 0.6;
    private static final int ENOUGH = 5;

    private final DerivativeAnalysis derivatives;
    private final UnderlyingReader currencies;
    private final Clock clock;

    ProductEvaluation(DerivativeAnalysis derivatives, UnderlyingReader currencies, Clock clock) {
        this.derivatives = derivatives;
        this.currencies = currencies;
        this.clock = clock;
    }

    /**
     * What applies to every product on an underlying.
     *
     * @param volatility annual volatility of the underlying as a fraction
     * @param perEuro    units of the levels' currency for one euro; unavailable for levels in euro
     * @param points     whether the levels are those of an index, which has points and not a price
     */
    record Conditions(double volatility, Sourced<BigDecimal> perEuro, boolean points) {
    }

    /** @param others products of other issuers a warrant's volatility is compared with; may be empty */
    List<FittingProduct> evaluate(ProductFamily family, List<Row> rows, List<Row> others, Conditions market, Expectation expectation, FittingProducts.Limits limits) {
        LocalDate today = LocalDate.now(clock);
        List<FittingProduct> products = new ArrayList<>();
        List<ProductAnswer> answers = new ArrayList<>();
        List<String> pages = new ArrayList<>();
        for (Row row : rows) {
            answer(row, market, expectation).filter(answer -> within(answer, limits, today)).ifPresent(answer -> {
                answers.add(answer);
                pages.add(row.page());
            });
        }
        List<ProductAnswer> compared = new ArrayList<>(answers);
        for (Row row : others) {
            if (rows.stream().anyMatch(own -> own.terms().product().sameInstrument(row.terms().product()))) continue;
            answer(row, market, expectation).ifPresent(compared::add);
        }
        double usual = median(compared.stream().flatMap(answer -> answer.impliedVolatility().stream()).map(BigDecimal::doubleValue).toList()).orElse(0);
        for (int i = 0; i < answers.size(); i++) {
            ProductAnswer answer = answers.get(i);
            if (family == ProductFamily.WARRANT && compared.size() >= ENOUGH
                    && answer.impliedVolatility().map(BigDecimal::doubleValue).filter(own -> own < IMPLAUSIBLE * usual).isPresent()) continue;
            ProductRules.Setting setting = new ProductRules.Setting(today, expectation.days(), OptionalDouble.of(market.volatility()),
                    family == ProductFamily.WARRANT ? peers(answer, compared, today) : OptionalDouble.empty());
            products.add(new FittingProduct(family, answer, ProductRules.check(answer, setting), pages.get(i)));
        }
        products.sort(FittingProduct.BEST_FIRST);
        return products;
    }

    /** The annual volatility warrants near the price contain, which says more about the coming weeks than the past; empty without enough of them. */
    static OptionalDouble expected(List<FittingProduct> warrants, LocalDate today) {
        return median(warrants.stream().map(FittingProduct::answer).filter(answer -> answer.terms().strike() != null && answer.terms().valuationDate() != null)
                .filter(answer -> Math.abs(answer.terms().strike().doubleValue() / answer.underlyingPrice().doubleValue() - 1) < 0.12)
                .filter(answer -> ChronoUnit.DAYS.between(today, answer.terms().valuationDate()) >= 25)
                .flatMap(answer -> answer.impliedVolatility().stream()).map(BigDecimal::doubleValue).toList());
    }

    private static boolean within(ProductAnswer answer, FittingProducts.Limits limits, LocalDate today) {
        LocalDate end = answer.terms().valuationDate();
        if (end != null && end.isBefore(today)) return false;
        if (limits.endsAfter() != null && end != null && !end.isAfter(limits.endsAfter())) return false;
        if (limits.highestLeverage() != null && Math.abs(answer.leverage().doubleValue()) > limits.highestLeverage()) return false;
        return limits.barrierDistance() == null || answer.barrierDistance().isEmpty() || answer.barrierDistance().get().doubleValue() >= limits.barrierDistance();
    }

    /** What warrants of other issuers with about the same strike and last day contain; empty without two of them. */
    private static OptionalDouble peers(ProductAnswer answer, List<ProductAnswer> all, LocalDate today) {
        DerivativeTerms own = answer.terms();
        if (own.strike() == null || own.valuationDate() == null) return OptionalDouble.empty();
        long days = ChronoUnit.DAYS.between(today, own.valuationDate());
        List<Double> volatilities = all.stream().filter(other -> !other.terms().issuer().equalsIgnoreCase(own.issuer())).filter(other -> {
            DerivativeTerms terms = other.terms();
            return terms.strike() != null && terms.valuationDate() != null && Math.abs(terms.strike().doubleValue() / own.strike().doubleValue() - 1) <= 0.03
                    && Math.abs(ChronoUnit.DAYS.between(own.valuationDate(), terms.valuationDate())) <= Math.max(20, days * 0.15);
        }).flatMap(other -> other.impliedVolatility().stream()).map(BigDecimal::doubleValue).toList();
        return volatilities.size() < 2 ? OptionalDouble.empty() : median(volatilities);
    }

    private Optional<ProductAnswer> answer(Row row, Conditions market, Expectation expectation) {
        MarketInputs inputs = inputs(row.price(), market);
        DerivativeTerms terms = derivatives.complete(row.terms(), row.bid().add(row.ask()).divide(BigDecimal.valueOf(2)), inputs);
        return derivatives.answer(terms.named(market.points() ? ProductNames.of(terms, "") : ProductNames.of(terms)), row.bid(), row.ask(), inputs, paidIn(terms.settlementCurrency(), expectation), new ArrayList<>());
    }

    /** Stake and loss in the currency the product trades in. */
    private Expectation paidIn(String currency, Expectation expectation) {
        String own = expectation.stake().currency();
        if (currency.isBlank() || currency.equals(own)) return expectation;
        BigDecimal stake = currencies.convert(expectation.stake().amount(), own, currency);
        BigDecimal loss = currencies.convert(expectation.lossLimit().amount(), own, currency);
        return stake == null || loss == null ? expectation : expectation.withMoney(new Money(stake, currency), new Money(loss, currency));
    }

    MarketInputs inputs(Sourced<BigDecimal> price, Conditions market) {
        Instant now = clock.instant();
        return new MarketInputs(price, Sourced.of(BigDecimal.valueOf(market.volatility()), now, "Schwankung des Basiswerts", DataQuality.MODEL), null, market.perEuro(), now);
    }

    private static OptionalDouble median(List<Double> values) {
        if (values.isEmpty()) return OptionalDouble.empty();
        List<Double> sorted = values.stream().sorted().toList();
        int middle = sorted.size() / 2;
        return OptionalDouble.of(sorted.size() % 2 == 1 ? sorted.get(middle) : (sorted.get(middle - 1) + sorted.get(middle)) / 2);
    }
}
