package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Loads the candles of one venue: those the conditions look at, and those that tell what was missed. Blocks. */
final class AlertHistory {
    /** What the missed time brought, and the candles that were loaded for it, with how many were asked for. */
    record Missed(List<AlertReplay.Result> results, Map<AggregationPeriod, List<Candle>> loaded, Map<AggregationPeriod, Integer> counts) {
    }

    private final AlertMarket market;
    private final Listing listing;
    private final TradingCalendar calendar;

    AlertHistory(AlertMarket market, Listing listing, TradingCalendar calendar) {
        this.market = market;
        this.listing = listing;
        this.calendar = calendar;
    }

    /** Candles the conditions of an alarm look at, with how many of them. */
    static Map<AggregationPeriod, Integer> periods(Alert alert) {
        Map<AggregationPeriod, Integer> periods = new EnumMap<>(AggregationPeriod.class);
        for (AlertNeed need : alert.condition().needs()) {
            if (need instanceof AlertNeed.Bars bars) periods.merge(bars.period(), bars.count(), Math::max);
        }
        return periods;
    }

    /** So many finished candles before {@code before}, and everything since. */
    List<Candle> candles(AggregationPeriod period, int count, Instant before) {
        // Nights, weekends and holidays have no candles, so the days are counted generously; intraday the
        // providers keep only so many days, and a longer range would be answered with coarser candles.
        double days = period == AggregationPeriod.ONE_DAY ? count * 1.5 + 10
                : Math.min(period == AggregationPeriod.ONE_HOUR ? 14 : period == AggregationPeriod.FIVE_MINUTES ? 3.9 : 7,
                        count * period.length().toSeconds() / 86_400d * 4.5 + 3);
        Instant from = before.minus((long) (days * 24), ChronoUnit.HOURS);
        HistoricalDataSnapshot history = market.candles(listing, HistoryRequest.from(from, calendar.zone(), period));
        if (history.period() != period) throw new IllegalStateException("Der Kursverlauf kam in anderer Auflösung.");
        return history.candles();
    }

    /** The finest candles providers still have for a time that long ago. */
    static AggregationPeriod finest(Instant from, Instant now) {
        long hours = Duration.between(from, now).toHours();
        return hours < 12 ? AggregationPeriod.ONE_MINUTE : hours < 60 ? AggregationPeriod.FIVE_MINUTES
                : hours < 6 * 24 ? AggregationPeriod.FIFTEEN_MINUTES : hours < 13 * 24 ? AggregationPeriod.ONE_HOUR : AggregationPeriod.ONE_DAY;
    }

    /**
     * Goes through the time since each alarm was last watched. Without any candles for it there are no results:
     * then only the next price tells.
     */
    Missed missed(List<Alert> alerts, Instant now) {
        Instant from = alerts.stream().map(Alert::watchedUntil).min(Instant::compareTo).orElse(now);
        HistoricalDataSnapshot path = path(from, now);
        Map<AggregationPeriod, Integer> needed = new EnumMap<>(AggregationPeriod.class);
        for (Alert alert : alerts) periods(alert).forEach((period, count) -> needed.merge(period, count, Math::max));
        Map<AggregationPeriod, List<Candle>> loaded = new EnumMap<>(AggregationPeriod.class);
        needed.forEach((period, count) -> loaded.put(period, candles(period, count, from)));
        List<AlertReplay.Result> results = new ArrayList<>();
        if (!path.candles().isEmpty()) {
            AlertReplay replay = new AlertReplay(path.period(), path.candles(), loaded, calendar, now);
            for (Alert alert : alerts) results.add(replay.run(alert));
        }
        return new Missed(results, loaded, needed);
    }

    /** A venue without the finest candles is asked for whole days. */
    private HistoricalDataSnapshot path(Instant from, Instant now) {
        AggregationPeriod period = finest(from, now);
        HistoricalDataSnapshot path = market.candles(listing, HistoryRequest.from(from.minus(period.length()), calendar.zone(), period));
        if (!path.candles().isEmpty() || period == AggregationPeriod.ONE_DAY) return path;
        return market.candles(listing, HistoryRequest.from(from.minus(Duration.ofDays(1)), calendar.zone(), AggregationPeriod.ONE_DAY));
    }
}
