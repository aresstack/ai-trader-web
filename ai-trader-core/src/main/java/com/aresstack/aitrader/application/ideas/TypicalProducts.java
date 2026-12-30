package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.pricing.PricingPoint;
import com.aresstack.aitrader.domain.trading.derivative.pricing.ProductPricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

/**
 * The product one would look for when an idea about a share is followed with a warrant, a knock-out or a
 * certificate. It is calculated and issued by nobody: the program shows with it what such a product does at the
 * target and at the stop, and the search for a real one starts from it.
 *
 * <ul>
 *   <li>Warrant: strike at the price of the share, and a last day well behind the end of the idea, so that the
 *       loss of time value while waiting stays small.</li>
 *   <li>Knock-out: ends as far below the stop as the stop lies below the entry, so that a jump over the stop
 *       does not end it at once, and never within the usual fluctuation.</li>
 *   <li>Certificate: a discount certificate with its cap at the target.</li>
 * </ul>
 *
 * It keeps the {@link ProductRules} the search and the trading school go by.
 */
public final class TypicalProducts {
    /** Trading days the fluctuation is measured over. */
    private static final int MEASURED = 120;
    private static final int LEAST_MEASURED = 40;
    /** Issuers sell fluctuation dearer than it was; without this a calculated warrant would look too good. */
    static final double SURCHARGE = 1.15;
    /** Calendar days a warrant runs on at least after the last day of the idea. */
    private static final int WARRANT_LEFT = 90;
    /** Assumed gap between ask and bid, as a fraction of the price. */
    private static final double WARRANT_SPREAD = 0.015, KNOCK_OUT_SPREAD = 0.01, CERTIFICATE_SPREAD = 0.005;

    /**
     * What a product has to fit.
     *
     * @param currency   currency of the levels
     * @param until      last day of the idea
     * @param volatility yearly fluctuation of the share as a fraction
     * @param euros      euros for one unit of the currency; {@code null} when unknown
     * @param rate       yearly interest as a fraction; zero when unknown
     */
    public record Need(PriceLevels levels, String currency, LocalDate today, LocalDate until, double volatility, Double euros, double rate) {
        /** What an idea needs; empty while the prices are too few to measure how much the share fluctuates. */
        public static Optional<Need> of(IdeaStock stock, PriceLevels levels, Horizon horizon, LocalDate today, IdeaFacts facts) {
            OptionalDouble volatility = TypicalProducts.volatility(stock.bars());
            if (volatility.isEmpty()) return Optional.empty();
            LocalDate until = MarketDays.plus(stock.security().market(), today, horizon.sessions());
            String currency = stock.security().currency();
            OptionalDouble euros = facts.euros(currency);
            return Optional.of(new Need(levels, currency, today, until, volatility.getAsDouble() * SURCHARGE,
                    euros.isPresent() ? euros.getAsDouble() : null, facts.rate(currency, (int) ChronoUnit.DAYS.between(today, until) + WARRANT_LEFT).orElse(0)));
        }

        /** The same with another last day. */
        Need until(LocalDate last) {
            return new Need(levels, currency, today, last, volatility, euros, rate);
        }

        boolean rising() {
            return levels.direction() == IdeaDirection.RISING;
        }
    }

    private TypicalProducts() {
    }

    /** The typical product of every kind that suits this direction. */
    public static List<IdeaProduct> all(Need need) {
        List<IdeaProduct> products = new ArrayList<>();
        for (TraderProfile.Product kind : TraderProfile.Product.values()) of(kind, need).ifPresent(products::add);
        return products;
    }

    /** Empty for a share, for an ETF, and for a certificate when prices are expected to fall. */
    public static Optional<IdeaProduct> of(TraderProfile.Product kind, Need need) {
        return switch (kind) {
            case WARRANT -> Optional.of(warrant(need));
            case KNOCK_OUT -> knockOut(need);
            case CERTIFICATE -> need.rising() ? Optional.of(discount(need)) : Optional.empty();
            case SHARE, ETF -> Optional.empty();
        };
    }

    private static IdeaProduct warrant(Need need) {
        double entry = need.levels().entry().doubleValue();
        long held = ChronoUnit.DAYS.between(need.today(), need.until());
        LocalDate enough = ProductRules.earliestEnd(need.today(), (int) held), left = need.until().plusDays(WARRANT_LEFT);
        LocalDate last = expiry(enough.isAfter(left) ? enough : left);
        // A little in the money: it follows more than half of the move, whatever the fluctuation.
        BigDecimal strike = rounded(entry, 0.025, need.rising() ? RoundingMode.FLOOR : RoundingMode.CEILING);
        return product(TraderProfile.Product.WARRANT, need, need.rising() ? ProductType.CLASSIC_CALL : ProductType.CLASSIC_PUT, strike, null, null, last,
                need.volatility(), WARRANT_SPREAD);
    }

    private static Optional<IdeaProduct> knockOut(Need need) {
        double entry = need.levels().entry().doubleValue(), stop = need.levels().stop().doubleValue();
        double usual = entry * ProductRules.barrierDistance(need.volatility(), (int) ChronoUnit.DAYS.between(need.today(), need.until()));
        double mark = need.rising() ? Math.min(2 * stop - entry, entry - usual) : Math.max(2 * stop - entry, entry + usual);
        BigDecimal barrier = rounded(mark, 0.01, need.rising() ? RoundingMode.FLOOR : RoundingMode.CEILING);
        if (barrier.signum() <= 0) return Optional.empty();
        return Optional.of(product(TraderProfile.Product.KNOCK_OUT, need, need.rising() ? ProductType.TURBO_LONG : ProductType.TURBO_SHORT, barrier, null,
                barrier, null, 0, KNOCK_OUT_SPREAD));
    }

    private static IdeaProduct discount(Need need) {
        BigDecimal cap = rounded(need.levels().target().doubleValue(), 0.03, RoundingMode.HALF_UP);
        return product(TraderProfile.Product.CERTIFICATE, need, ProductType.DISCOUNT_CERTIFICATE, null, cap, null, expiry(need.until().plusDays(7)),
                need.volatility(), CERTIFICATE_SPREAD);
    }

    private static IdeaProduct product(TraderProfile.Product kind, Need need, ProductType type, BigDecimal strike, BigDecimal cap, BigDecimal barrier,
                                       LocalDate last, double volatility, double spreadShare) {
        double entry = need.levels().entry().doubleValue();
        double years = last == null ? 0 : ChronoUnit.DAYS.between(need.today(), last) / 365.0;
        // As many pieces per share as issuers make of it: one, ten or a hundred, so that a piece does not cost mere cents.
        BigDecimal ratio = type == ProductType.DISCOUNT_CERTIFICATE ? BigDecimal.ONE : new BigDecimal("0.01");
        DerivativeTerms terms;
        double middle;
        while (true) {
            terms = new DerivativeTerms(new InstrumentRef("typisch", "", "", type.label()), type, Optional.empty(), need.currency(),
                    need.euros() == null ? need.currency() : "EUR", strike, cap, barrier, ratio, last, last, null, false, false, "", Set.of(), "", null);
            middle = ProductPricing.value(terms, new PricingPoint(entry, 0, volatility, need.rate(), years, false, need.today()), years).orElseThrow()
                    * (need.euros() == null ? 1 : need.euros());
            if (middle >= ProductRules.LOWEST_PRICE.doubleValue() || ratio.compareTo(BigDecimal.ONE) >= 0) break;
            ratio = ratio.movePointRight(1);
        }
        double spread = Math.max(0.01, middle * spreadShare);
        return new IdeaProduct(kind, terms, need.euros(), volatility, need.rate(), need.today(), entry, middle + spread / 2, spread, need.until(), 0, 0)
                .aimedAt(need.levels());
    }

    /**
     * How much a share fluctuates in a year, measured over its last months, as a fraction; empty with too few days.
     */
    static OptionalDouble volatility(List<DailyBar> bars) {
        int from = Math.max(1, bars.size() - MEASURED);
        int count = bars.size() - from;
        if (count < LEAST_MEASURED) return OptionalDouble.empty();
        double sum = 0, squares = 0;
        for (int i = from; i < bars.size(); i++) {
            double change = Math.log(bars.get(i).close().doubleValue() / bars.get(i - 1).close().doubleValue());
            sum += change;
            squares += change * change;
        }
        double variance = Math.max(0, squares / count - sum / count * sum / count);
        return OptionalDouble.of(Math.max(0.10, Math.min(2, Math.sqrt(variance * 252))));
    }

    /** The first usual last trading day on or after a day: the third Friday of March, June, September or December. */
    static LocalDate expiry(LocalDate from) {
        LocalDate month = from.withDayOfMonth(1);
        while (true) {
            if (month.getMonthValue() % 3 == 0) {
                LocalDate friday = month.with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.FRIDAY));
                if (!friday.isBefore(from)) return friday;
            }
            month = month.plusMonths(1);
        }
    }

    /** A price as issuers choose them: a multiple of 1, 2 or 5, in steps of about the given share of the price. */
    static BigDecimal rounded(double price, double step, RoundingMode mode) {
        if (!(price > 0)) return BigDecimal.ZERO;
        double wanted = price * step;
        BigDecimal size = BigDecimal.ONE.scaleByPowerOfTen((int) Math.floor(Math.log10(wanted)));
        for (int factor : new int[] {5, 2}) {
            BigDecimal larger = size.multiply(BigDecimal.valueOf(factor));
            if (larger.doubleValue() <= wanted) {
                size = larger;
                break;
            }
        }
        BigDecimal steps = BigDecimal.valueOf(price).divide(size, 0, mode);
        BigDecimal result = steps.multiply(size).stripTrailingZeros();
        return result.scale() < 0 ? result.setScale(0) : result;
    }
}
