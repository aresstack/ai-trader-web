package com.aresstack.aitrader.application.trading.desk;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.data.Bar;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.ReviewCosts;
import com.aresstack.aitrader.domain.trading.strategy.ReviewRequest;
import com.aresstack.aitrader.domain.trading.strategy.SellRules;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.TryOut;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The past of one security, read once: its daily prices, what trading it costs and the calendar of
 * its venue. The strategies are then checked against it as often as a setting changes.
 *
 * @param listing  where the prices come from
 * @param from     first day the check is about; the bars before it only warm the rules up
 * @param daily    empty when no source has prices for the security
 * @param stake    what is put into one purchase; the costs are those of this amount
 * @param costs    of buying and selling the security itself
 * @param warrants of buying and selling a warrant on it, see {@link TypicalCosts#warrant}
 */
public record PastOfSecurity(Instrument instrument, Listing listing, LocalDate from, LocalDate today, BarSeries daily,
                             TradingCalendar calendar, Money stake, ReviewCosts costs, ReviewCosts warrants) {
    /** Bars before the period, so that every rule knows its averages on the first day. */
    private static final int WARM_UP_MONTHS = 6;

    /**
     * Blocking; call from a worker.
     *
     * @param venue the listing the user looks at; {@code null} takes the first known one
     * @param years how far back the check goes
     * @param stake what is put into one purchase, for the costs
     * @param kept  prices the application has collected, for the time without a connection; may be {@code null}
     * @throws IllegalStateException when no venue is known for the security
     */
    public static PastOfSecurity read(TradingDesk desk, Instrument instrument, Listing venue, int years, Money stake, DailyHistory kept) {
        Listing listing = venue != null ? venue : desk.data().listings(InstrumentRef.of(instrument)).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("Für " + instrument.name() + " ist kein Handelsplatz bekannt."));
        TradingCalendar calendar = desk.data().calendar(listing.exchangeId());
        Instant now = desk.environment().clock().instant();
        LocalDate today = LocalDate.ofInstant(now, calendar == null ? ZoneId.of("Europe/Berlin") : calendar.zone());
        LocalDate from = today.minusYears(years);
        BarSeries daily = PastBars.daily(desk.data(), listing, from.minusMonths(WARM_UP_MONTHS), today);
        if (daily.isEmpty() && kept != null) {
            Optional<DailySeries> stored = stored(kept, instrument);
            if (stored.isPresent()) {
                daily = series(stored.get(), today);
                listing = daily.listing();
            }
        }
        return new PastOfSecurity(instrument, listing, from, today, daily, calendar, stake, costs(desk, listing, daily, stake, now),
                TypicalCosts.warrant(desk.costs(), stake, now));
    }

    private static ReviewCosts costs(TradingDesk desk, Listing listing, BarSeries daily, Money stake, Instant now) {
        if (daily.isEmpty()) return ReviewCosts.NONE;
        BigDecimal price = daily.bars().get(daily.bars().size() - 1).candle().close();
        String currency = listing.currency().isBlank() ? "EUR" : listing.currency();
        if (!currency.equals("EUR")) {
            BigDecimal perEuro = desk.data().fxRate("EUR", currency).known().filter(rate -> rate.signum() > 0).orElse(BigDecimal.ONE);
            price = price.divide(perEuro, 6, java.math.RoundingMode.HALF_UP);
        }
        return TypicalCosts.review(desk.costs(), DirectTrading.names(listing, ""), price, stake, now);
    }

    /** Check all buying strategies; blocking, call from a worker. */
    public StrategyReview check(TradingDesk desk, Optional<TradePlan> plan, Map<String, StrategySpec> specs) {
        return check(desk, plan, specs, SellRules.OWN, false);
    }

    /**
     * The same with rules for selling of the user's own.
     *
     * @param warrant whether every purchase is made with a typical warrant instead of the security itself
     */
    public StrategyReview check(TradingDesk desk, Optional<TradePlan> plan, Map<String, StrategySpec> specs, SellRules rules, boolean warrant) {
        return desk.strategies().review(request(desk, plan, specs, rules, warrant));
    }

    /** One buying strategy closely; blocking as well. The rest as in {@link #check(TradingDesk, Optional, Map, SellRules, boolean)}. */
    public TryOut tryOut(TradingDesk desk, Optional<TradePlan> plan, Map<String, StrategySpec> specs, String strategyId, SellRules rules, boolean warrant) {
        return desk.strategies().tryOut(request(desk, plan, specs, rules, warrant), strategyId);
    }

    private ReviewRequest request(TradingDesk desk, Optional<TradePlan> plan, Map<String, StrategySpec> specs, SellRules rules, boolean warrant) {
        return new ReviewRequest(daily, from, calendar, desk.environment().clock().instant(), costs, plan, specs, rules,
                warrant ? Optional.of(warrants) : Optional.empty());
    }

    private static Optional<DailySeries> stored(DailyHistory kept, Instrument instrument) {
        if (instrument.isin().isBlank()) return Optional.empty();
        for (HomeMarket market : List.of(HomeMarket.US, HomeMarket.GERMANY)) {
            Optional<DailySeries> series = kept.stored(instrument.isin(), market).filter(found -> !found.bars().isEmpty());
            if (series.isPresent()) return series;
        }
        return Optional.empty();
    }

    /** Collected prices as a series of finished bars; what was collected yesterday is no longer fresh. */
    private static BarSeries series(DailySeries stored, LocalDate today) {
        ZoneId zone = stored.listing().currency().equalsIgnoreCase("USD") ? HomeMarket.US.zone() : HomeMarket.GERMANY.zone();
        List<Bar> bars = new ArrayList<>();
        for (DailyBar bar : stored.bars()) {
            if (!bar.session().isBefore(today)) break;
            bars.add(Bar.closed(new Candle(bar.session().atStartOfDay(zone).toInstant(), bar.open(), bar.high(), bar.low(), bar.close(),
                    bar.volume() == null ? BigDecimal.ZERO : bar.volume())));
        }
        return new BarSeries(stored.listing(), AggregationPeriod.ONE_DAY, zone, bars, "gespeicherte Tageskurse", DataQuality.STALE, stored.checkedAt(), false);
    }
}
