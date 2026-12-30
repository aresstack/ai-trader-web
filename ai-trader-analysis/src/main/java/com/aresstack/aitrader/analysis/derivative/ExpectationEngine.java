package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Fit;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Outcome;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.Valuation;
import com.aresstack.aitrader.domain.trading.derivative.pricing.OptionMath;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Answer for one product what someone with an {@link Expectation} wants to know: what it brings
 * when they are right, when nothing happens and when they are wrong, from where it gains, what a
 * day costs and how large a purchase may be. Buy at the ask, sell at the modelled bid, fees
 * included where the tariff knows them.
 */
final class ExpectationEngine {
    /** Share of the usual fluctuation someone still expects around their own target. */
    private static final double DOUBT = 0.75;
    private static final double DOUBT_SIDEWAYS = 0.5;
    /** Days a passing day's cost is averaged over, so a weekend does not matter. */
    private static final int DECAY_DAYS = 7;
    private static final int SEARCH_STEPS = 480;

    private final Valuer valuer;
    private final ScenarioEngine fees;

    ExpectationEngine(Valuer valuer, ScenarioEngine fees) {
        this.valuer = valuer;
        this.fees = fees;
    }

    Optional<ProductAnswer> answer(DerivativeTerms terms, BigDecimal bid, BigDecimal ask, MarketInputs inputs, Expectation expectation, List<Finding> findings) {
        Optional<FittedCurve> fitted = FittedCurve.of(valuer, terms, bid, ask, inputs, findings);
        if (fitted.isEmpty()) return Optional.empty();
        ProductCurve curve = fitted.get();
        BigDecimal cost = ask != null && ask.signum() > 0 ? ask : bid;
        BigDecimal sale = bid != null && bid.signum() > 0 ? bid : cost;
        String currency = terms.settlementCurrency().isBlank() ? expectation.stake().currency() : terms.settlementCurrency();
        if (!currency.equalsIgnoreCase(expectation.stake().currency())) {
            findings.add(Finding.blocking(Finding.Codes.FX_MISSING, "Das Produkt handelt in " + currency + ", der Einsatz ist in " + expectation.stake().currency() + "."));
            return Optional.empty();
        }
        boolean endsBefore = curve.days().isPresent() && curve.days().getAsInt() < expectation.days();
        int day = endsBefore ? curve.days().getAsInt() : expectation.days();
        double start = curve.start();
        double bad = worstOf(curve, start, day, expectation, Expectation.BAD_CASE_PERCENT / 100.0);

        BigDecimal most = expectation.stake().amount().divide(cost, 0, RoundingMode.DOWN).max(BigDecimal.ONE);
        String venue = fees.usualVenue(terms, inputs, most, most.multiply(cost), currency);
        BigDecimal quantity = quantity(terms, venue, inputs, expectation, cost, curve.sale(bad, day, 0, touched(curve, bad)), currency);
        Position position = new Position(terms, venue, inputs, curve, cost, quantity, currency, day);
        Outcome atTarget = position.at(expectation.target().doubleValue());
        Outcome unchanged = position.at(start);
        Outcome against5 = position.at(worstOf(curve, start, day, expectation, 0.05));
        Outcome against10 = position.at(bad);

        double days = Math.max(1, Math.min(DECAY_DAYS, day));
        double perDay = (curve.worth(start, 0) - curve.worth(start, (int) days)) / days;
        Fit fit = endsBefore ? Fit.ENDS_BEFORE
                : !atTarget.gain() ? Fit.NO_GAIN
                : position.invested.add(position.buyFee).compareTo(expectation.stake().amount()) > 0
                  || against10.result().negate().compareTo(expectation.lossLimit()) > 0 ? Fit.TOO_LARGE : Fit.SUITABLE;
        Optional<BigDecimal> distance = terms.barrier() == null ? Optional.empty()
                : Optional.of(curve.beyondBarrier(start) ? BigDecimal.ZERO : fraction(Math.abs(start - terms.barrier().doubleValue()) / start));
        Valuation.Greeks greeks = greeks(curve);
        double leverage = curve.price() <= 0 ? 0 : greeks.delta().doubleValue() * start / curve.price();
        Optional<BigDecimal> volatility = curve.volatility().isPresent() && curve.volatilityFitted()
                ? Optional.of(fraction(curve.volatility().getAsDouble())) : Optional.empty();
        if (!position.feesKnown) findings.add(Finding.info(DerivativeCodes.GROSS_ONLY, "Orderkosten sind noch nicht bekannt und nicht abgezogen."));
        return Optional.of(new ProductAnswer(terms, sale, cost, quantity, new Money(position.invested, currency), atTarget, unchanged, against5, against10,
                breakEven(curve, position), money(perDay * quantity.doubleValue(), currency), distance,
                money(curve.spread() * quantity.doubleValue(), currency),
                position.feesKnown ? Optional.of(new Money(position.buyFee.add(position.fee(OrderDraft.Side.SELL, position.invested)), currency)) : Optional.empty(),
                largestLoss(terms, position, currency), BigDecimal.valueOf(leverage).setScale(2, RoundingMode.HALF_UP),
                volatility, curve.volatilityFitted(), Optional.of(greeks), fit, score(position, expectation, inputs), findings));
    }

    /** One purchase and what selling it on the day brings at any price of the underlying. */
    private final class Position {
        final DerivativeTerms terms;
        final String venue;
        final MarketInputs inputs;
        final ProductCurve curve;
        final BigDecimal quantity;
        final String currency;
        final int day;
        final BigDecimal invested;
        final BigDecimal buyFee;
        boolean feesKnown = true;

        Position(DerivativeTerms terms, String venue, MarketInputs inputs, ProductCurve curve, BigDecimal ask, BigDecimal quantity, String currency, int day) {
            this.terms = terms;
            this.venue = venue;
            this.inputs = inputs;
            this.curve = curve;
            this.quantity = quantity;
            this.currency = currency;
            this.day = day;
            this.invested = quantity.multiply(ask);
            this.buyFee = fee(OrderDraft.Side.BUY, invested);
        }

        BigDecimal fee(OrderDraft.Side side, BigDecimal volume) {
            Optional<Money> total = fees.feeQuote(terms, venue, inputs, side, quantity, volume, currency).total();
            if (total.isEmpty() || !total.get().currency().equalsIgnoreCase(currency)) {
                feesKnown = false;
                return BigDecimal.ZERO;
            }
            return total.get().amount();
        }

        /** Gain or loss in money when a piece brings {@code price} on the day. */
        double result(double price, boolean paidOut) {
            BigDecimal proceeds = quantity.multiply(BigDecimal.valueOf(price));
            BigDecimal fee = paidOut || price <= 0 ? BigDecimal.ZERO : fee(OrderDraft.Side.SELL, proceeds);
            return proceeds.subtract(fee).subtract(invested).subtract(buyFee).doubleValue();
        }

        Outcome at(double underlying) {
            boolean touched = touched(curve, underlying);
            double price = curve.sale(underlying, day, 0, touched);
            double result = result(price, curve.settled(day) || touched && terms.type().hasBarrier());
            return new Outcome(BigDecimal.valueOf(underlying).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros(),
                    BigDecimal.valueOf(price).setScale(4, RoundingMode.HALF_UP), money(result, currency),
                    invested.signum() == 0 ? BigDecimal.ZERO : fraction(result / invested.doubleValue()), touched);
        }
    }

    /** Whether going straight from today's price to another one touches the barrier. */
    private static boolean touched(ProductCurve curve, double underlying) {
        return watched(curve.terms()) && (curve.beyondBarrier(underlying) || curve.beyondBarrier(curve.start()));
    }

    /** Whether the barrier counts on the way and not only on the last day. */
    private static boolean watched(DerivativeTerms terms) {
        return terms.barrier() != null && terms.type() != ProductType.EXPRESS_CERTIFICATE && !terms.certificate().barrierAtEnd();
    }

    /** The price a move of {@code share} in the wrong direction leads to; sideways, the worse of both directions. */
    private static double worstOf(ProductCurve curve, double start, int day, Expectation expectation, double share) {
        double down = start * (1 - share);
        double up = start * (1 + share);
        return switch (expectation.view()) {
            case RISES -> down;
            case FALLS -> up;
            case SIDEWAYS -> curve.sale(down, day, 0, touched(curve, down)) <= curve.sale(up, day, 0, touched(curve, up)) ? down : up;
        };
    }

    /** As many whole pieces as the stake buys and the loss limit allows in the bad case, at least one. */
    private BigDecimal quantity(DerivativeTerms terms, String venue, MarketInputs inputs, Expectation expectation, BigDecimal ask, double badSale, String currency) {
        BigDecimal stake = expectation.stake().amount();
        BigDecimal pieces = stake.divide(ask, 0, RoundingMode.DOWN).max(BigDecimal.ONE);
        double lossPerPiece = ask.doubleValue() - badSale;
        for (int round = 0; round < 3; round++) {
            BigDecimal volume = pieces.multiply(ask);
            double buy = amount(fees.feeQuote(terms, venue, inputs, OrderDraft.Side.BUY, pieces, volume, currency).total(), currency);
            double sell = badSale <= 0 ? 0 : amount(fees.feeQuote(terms, venue, inputs, OrderDraft.Side.SELL, pieces, volume, currency).total(), currency);
            double affordable = Math.floor((stake.doubleValue() - buy) / ask.doubleValue());
            double bearable = lossPerPiece <= 1e-12 ? affordable : Math.floor((expectation.lossLimit().amount().doubleValue() - buy - sell) / lossPerPiece);
            BigDecimal next = BigDecimal.valueOf(Math.max(1, Math.min(affordable, bearable))).setScale(0, RoundingMode.DOWN);
            if (next.compareTo(pieces) == 0) break;
            pieces = next;
        }
        return pieces;
    }

    private static double amount(Optional<Money> fee, String currency) {
        return fee.filter(money -> money.currency().equalsIgnoreCase(currency)).map(money -> money.amount().doubleValue()).orElse(0.0);
    }

    /** The price of the underlying on the day from which the purchase no longer loses, seen from the losing side. */
    private static Optional<BigDecimal> breakEven(ProductCurve curve, Position position) {
        double low = curve.start() * 0.2;
        double high = curve.start() * 3;
        boolean rising = curve.terms().type().gainsWhenUnderlyingRises();
        double previous = rising ? low : high;
        if (pays(curve, position, previous)) return Optional.empty();
        for (int i = 1; i <= SEARCH_STEPS; i++) {
            double share = i / (double) SEARCH_STEPS;
            double level = rising ? low * Math.pow(high / low, share) : high * Math.pow(low / high, share);
            if (pays(curve, position, level)) {
                double fails = previous;
                double holds = level;
                for (int j = 0; j < 30; j++) {
                    double middle = (fails + holds) / 2;
                    if (pays(curve, position, middle)) holds = middle; else fails = middle;
                }
                return Optional.of(BigDecimal.valueOf(holds).setScale(curve.start() < 10 ? 4 : 2, RoundingMode.HALF_UP));
            }
            previous = level;
        }
        return Optional.empty();
    }

    private static boolean pays(ProductCurve curve, Position position, double level) {
        boolean touched = touched(curve, level);
        double price = curve.sale(level, position.day, 0, touched);
        return position.result(price, curve.settled(position.day) || touched && curve.terms().type().hasBarrier()) >= 0;
    }

    /** Everything put in, less what the product pays back in any case. */
    private static Money largestLoss(DerivativeTerms terms, Position position, String currency) {
        double kept = 0;
        if (terms.type() == ProductType.CAPITAL_PROTECTION && terms.certificate().nominal() != null) {
            double protection = terms.certificate().protection() == null ? 1 : terms.certificate().protection().doubleValue();
            kept = terms.certificate().nominal().doubleValue() * protection * position.quantity.doubleValue();
        }
        return money(Math.max(0, position.invested.add(position.buyFee).doubleValue() - kept), currency);
    }

    private static Valuation.Greeks greeks(ProductCurve curve) {
        double start = curve.start();
        double step = start * 0.005;
        double now = curve.worth(start, 0);
        double up = curve.worth(start + step, 0);
        double down = curve.worth(start - step, 0);
        double wilder = curve.volatility().isPresent() ? curve.worth(start, 0, 0.01, false) : now;
        return new Valuation.Greeks(Valuer.round((up - down) / (2 * step), 6), Valuer.round((up - 2 * now + down) / (step * step), 8),
                Valuer.round(curve.worth(start, 1) - now, 6), Valuer.round(wilder - now, 6));
    }

    /**
     * Put gain, loss and fluctuation into one number: the average growth of the stake over all
     * prices around the expected one, as somebody who can lose it only once would weigh it. A
     * barrier on the way counts with the chance to touch it.
     */
    private double score(Position position, Expectation expectation, MarketInputs inputs) {
        ProductCurve curve = position.curve;
        double years = position.day / 365.0;
        double usual = inputs.volatility().known().map(BigDecimal::doubleValue).filter(value -> value > 0)
                .orElse(curve.volatility().orElse(FittedCurve.ASSUMED_VOLATILITY));
        double doubt = usual * (expectation.view() == Expectation.View.SIDEWAYS ? DOUBT_SIDEWAYS : DOUBT) * Math.sqrt(years);
        double centre = Math.log(expectation.target().doubleValue()) - doubt * doubt / 2;
        double stake = expectation.stake().amount().doubleValue();
        boolean ends = curve.terms().type().hasBarrier();
        boolean barrier = watched(curve.terms());
        double sum = 0;
        double weights = 0;
        for (double z = -3; z <= 3.0001; z += 0.25) {
            double weight = Math.exp(-z * z / 2);
            double level = Math.exp(centre + doubt * z);
            double chance = barrier ? OptionMath.touchProbability(curve.start(), level, curve.terms().barrier().doubleValue(), usual, years) : 0;
            double held = chance >= 1 ? 0 : growth(position.result(curve.sale(level, position.day, 0, false), curve.settled(position.day)), stake);
            double lost = chance <= 0 ? 0 : growth(position.result(curve.sale(level, position.day, 0, true), ends || curve.settled(position.day)), stake);
            sum += weight * ((1 - chance) * held + chance * lost);
            weights += weight;
        }
        return Math.exp(sum / weights) - 1;
    }

    private static double growth(double result, double stake) {
        return Math.log(Math.max(0.03, 1 + result / stake));
    }

    private static BigDecimal fraction(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP);
    }

    private static Money money(double amount, String currency) {
        return new Money(BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP), currency);
    }

    /** Several answers in the order a reader wants them: what fits first, then by score. */
    static List<ProductAnswer> ranked(List<ProductAnswer> answers) {
        List<ProductAnswer> order = new ArrayList<>(answers);
        order.sort(java.util.Comparator.comparing((ProductAnswer answer) -> answer.fit().ordinal())
                .thenComparing(java.util.Comparator.comparingDouble(ProductAnswer::score).reversed())
                .thenComparing(answer -> answer.terms().product().wkn().toLowerCase(Locale.ROOT)));
        return order;
    }
}
