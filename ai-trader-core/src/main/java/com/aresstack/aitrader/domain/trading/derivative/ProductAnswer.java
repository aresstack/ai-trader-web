package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * What one product means for an {@link Expectation}, in money for a purchase of a certain size.
 * Every figure is conditional ("if the price stands there on that day"), none is a forecast. The
 * size is chosen so that the stake is not exceeded and the bad case costs no more than the
 * expectation allows; products can therefore be compared at the same risk.
 *
 * @param bid              price a sale brings today, per piece
 * @param ask              price a purchase costs today, per piece
 * @param quantity         pieces bought
 * @param invested         purchase price of all pieces without fees
 * @param atTarget         outcome when the expectation comes true on its day
 * @param unchanged        outcome when the underlying stands where it stands today on that day
 * @param against5         outcome when it goes 5 % the wrong way until that day
 * @param against10        outcome when it goes 10 % the wrong way until that day
 * @param atStop           outcome of a sale at the stop of the expectation, at once or on that day, whichever costs more;
 *                         empty for an expectation without a stop
 * @param breakEven        price of the underlying on that day from which the purchase pays; empty when there is none
 * @param lossPerDay       what a day costs while nothing happens; zero or negative when time works for the holder
 * @param barrierDistance  how far the underlying is from the barrier, as a fraction of its price; empty without one
 * @param spreadCost       what buying and selling at once would cost by the difference between ask and bid
 * @param fees             fees of purchase and sale; empty when the tariff is unknown
 * @param largestLoss      the most this purchase can lose, fees included
 * @param leverage         percent the product moves when the underlying moves by one percent; negative against it
 * @param delta            which part of a move of the underlying the product follows, from 0 to 1 for a warrant as lists
 *                         show it; negative against it, empty for a product without a ratio
 * @param impliedVolatility annual volatility the price contains; empty for a product without
 * @param volatilityCalculated whether that volatility was calculated from the price because the source lists none
 * @param greeks           sensitivities calculated by the model
 * @param fit              whether the product fits the expectation, and otherwise why not
 * @param score            measure for the order of fitting products: gain at the target, loss in the bad case and the
 *                         usual fluctuation on the way in one number; only the comparison between products has a meaning
 */
public record ProductAnswer(DerivativeTerms terms, BigDecimal bid, BigDecimal ask, BigDecimal quantity, Money invested,
                            Outcome atTarget, Outcome unchanged, Outcome against5, Outcome against10, Optional<Outcome> atStop,
                            Optional<BigDecimal> breakEven, Money lossPerDay, Optional<BigDecimal> barrierDistance,
                            Money spreadCost, Optional<Money> fees, Money largestLoss, BigDecimal leverage, Optional<BigDecimal> delta,
                            Optional<BigDecimal> impliedVolatility, boolean volatilityCalculated,
                            Optional<Valuation.Greeks> greeks, Fit fit, double score, List<Finding> findings) {
    /**
     * What a sale brings on the day of the expectation at one price of the underlying.
     *
     * @param price   what one piece brings
     * @param result  gain or loss of the whole purchase after spread and fees
     * @param percent the same as a fraction of the money put in
     * @param ended   whether the product ended at its barrier or lost its bonus there
     */
    public record Outcome(BigDecimal underlying, BigDecimal price, Money result, BigDecimal percent, boolean ended) {
        public boolean gain() {
            return result.signum() > 0;
        }
    }

    /** Whether a product fits an expectation; the first reason against it counts. */
    public enum Fit {
        SUITABLE("passt"),
        /** The payout is determined before the day of the expectation. */
        ENDS_BEFORE("läuft vorher aus"),
        /** Even when the expectation comes true, the purchase makes no gain. */
        NO_GAIN("bringt am Ziel keinen Gewinn"),
        /** One piece costs more than the stake, or risks more than the allowed loss. */
        TOO_LARGE("ein Stück ist zu groß für den Einsatz");

        private final String label;

        Fit(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public ProductAnswer {
        Objects.requireNonNull(terms, "terms");
        Objects.requireNonNull(atTarget, "atTarget");
        atStop = atStop == null ? Optional.empty() : atStop;
        delta = delta == null ? Optional.empty() : delta;
        breakEven = breakEven == null ? Optional.empty() : breakEven;
        barrierDistance = barrierDistance == null ? Optional.empty() : barrierDistance;
        fees = fees == null ? Optional.empty() : fees;
        impliedVolatility = impliedVolatility == null ? Optional.empty() : impliedVolatility;
        greeks = greeks == null ? Optional.empty() : greeks;
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    public boolean suitable() {
        return fit == Fit.SUITABLE;
    }

    /** The case the size is made for: the sale at the stop, or without one the price 10 % the wrong way. */
    public Outcome badCase() {
        return atStop.orElse(against10);
    }

    /** What the bad case costs, as a positive amount; zero when even that case gains. */
    public Money badCaseLoss() {
        return badCase().gain() ? Money.zero(invested.currency()) : badCase().result().negate();
    }

    /** Price of the underlying the answers start from. */
    public BigDecimal underlyingPrice() {
        return unchanged.underlying();
    }

    /** What the purchase gains at the target for every euro the bad case costs; empty when the bad case costs nothing. */
    public OptionalDouble gainPerRisk() {
        Money loss = badCaseLoss();
        return loss.signum() <= 0 ? OptionalDouble.empty() : OptionalDouble.of(atTarget.result().amount().doubleValue() / loss.amount().doubleValue());
    }
}
