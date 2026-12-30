package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.trading.desk.PastOfSecurity;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * The share a plan is about as it stands now: its past days, its price and what its currency is worth in euro.
 * It is read once; everything a plan proposes is worked out from it.
 *
 * @param listing  venue the prices come from; the prices of the plan are in its currency
 * @param days     finished trading days, oldest first; empty when no source has any
 * @param candles  the same with the day that is still running, for a chart
 * @param calendar trading days of the venue; {@code null} when unknown
 * @param price    last trade, otherwise the last close; {@code null} when neither is known
 * @param euros    euros for one unit of the currency; {@code null} for an index and while no rate is known
 */
public record PlanBasis(Instrument share, Listing listing, List<Candle> days, List<Candle> candles, ZoneId zone, LocalDate today,
                        TradingCalendar calendar, BigDecimal price, Double euros) {
    private static final int YEARS = 2;
    /** Trading days the yearly fluctuation is measured over. */
    private static final int MEASURED = 120;
    private static final int LEAST_MEASURED = 40;
    private static final int TRADING_DAYS_A_YEAR = 252;

    public PlanBasis {
        Objects.requireNonNull(share, "share");
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(today, "today");
        days = List.copyOf(days);
        candles = List.copyOf(candles);
    }

    /**
     * Blocking; call from a worker.
     *
     * @param venue the listing the user looks at; {@code null} takes the first known one
     * @param kept  prices the application has collected, for the time without a connection; may be {@code null}
     * @throws IllegalStateException when no venue is known for the security
     */
    public static PlanBasis read(TradingDesk desk, Instrument share, Listing venue, DailyHistory kept) {
        PastOfSecurity past = PastOfSecurity.read(desk, share, venue, YEARS, TraderProfile.standard().stakePerTrade(), kept);
        List<Candle> candles = past.daily().candles();
        BigDecimal price = price(desk, past.listing()).orElse(candles.isEmpty() ? null : candles.get(candles.size() - 1).close());
        ZoneId zone = past.calendar() == null ? past.daily().zone() : past.calendar().zone();
        return new PlanBasis(share, past.listing(), past.daily().closedCandles(), candles, zone, past.today(), past.calendar(), price,
                share.isIndex() ? null : euros(desk, past.listing().currency()).orElse(null));
    }

    private static Optional<BigDecimal> price(TradingDesk desk, Listing listing) {
        QuoteSnapshot quote = desk.data().quote(listing);
        return positive(quote.last()).or(() -> positive(quote.bid()).flatMap(bid -> positive(quote.ask())
                .map(ask -> bid.add(ask).divide(BigDecimal.TWO, MathContext.DECIMAL64))));
    }

    private static Optional<BigDecimal> positive(Sourced<BigDecimal> value) {
        return value.known().filter(price -> price.signum() > 0);
    }

    /** Euros for one unit of a currency; empty when no rate is known. */
    static Optional<Double> euros(TradingDesk desk, String currency) {
        if (currency.isBlank() || currency.equalsIgnoreCase(TraderProfile.CURRENCY)) return Optional.of(1.0);
        return positive(desk.data().fxRate(TraderProfile.CURRENCY, currency)).map(perEuro -> 1 / perEuro.doubleValue());
    }

    /** Currency of all prices of the plan; empty for the points of an index. */
    public String currency() {
        return share.isIndex() ? "" : listing.currency().isBlank() ? TraderProfile.CURRENCY : listing.currency();
    }

    public PlanMarks marks(int holdingDays) {
        return PlanMarks.of(days, zone, holdingDays);
    }

    /** The last day of a position that is held for some trading days from today. */
    public LocalDate until(int holdingDays) {
        int days = Math.max(1, holdingDays);
        return calendar == null ? today.plusDays(Math.round(days * 7 / 5.0)) : calendar.plusTradingDays(today, days);
    }

    /** Calendar days until a day, at least one. */
    public int daysTo(LocalDate day) {
        return (int) Math.max(1, ChronoUnit.DAYS.between(today, day));
    }

    /** How much the share fluctuates in a year, as a fraction; empty with too few days to tell. */
    public OptionalDouble volatility() {
        int from = Math.max(1, days.size() - MEASURED), count = days.size() - from;
        if (count < LEAST_MEASURED) return OptionalDouble.empty();
        double sum = 0, squares = 0;
        for (int i = from; i < days.size(); i++) {
            double change = Math.log(days.get(i).close().doubleValue() / days.get(i - 1).close().doubleValue());
            sum += change;
            squares += change * change;
        }
        double average = sum / count, variance = Math.max(0, squares / count - average * average);
        return OptionalDouble.of(Math.max(0.05, Math.sqrt(variance * TRADING_DAYS_A_YEAR)));
    }
}
