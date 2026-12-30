package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The one connection to a venue's price that all alarms on it share, and what has come through it. Only the desk
 * touches it, under its lock.
 */
final class AlertFeed {
    /** Outside the session, a price this old means that the venue is closed. */
    private static final Duration QUIET = Duration.ofMinutes(10);
    /** An open venue that says nothing for so long is asked another way, and so often again. */
    private static final Duration STILL = Duration.ofMinutes(2), AGAIN = Duration.ofMinutes(1);
    /** Candles are loaded again after this time; in between they grow from the prices. */
    private static final Duration FRESH = Duration.ofMinutes(15);

    final Listing listing;
    final TradingCalendar calendar;
    final Map<AggregationPeriod, Bars> bars = new EnumMap<>(AggregationPeriod.class);
    private final Map<AggregationPeriod, Loaded> loaded = new EnumMap<>(AggregationPeriod.class);
    /** Answers to an earlier connection are recognised by its number and ignored. */
    int connection;
    boolean opening;
    Instant opened;
    Subscription subscription;
    Spot spot;
    Instant heard;
    boolean failed;
    int failures;
    Instant retry = Instant.EPOCH;
    /** Candles are being loaded, for the conditions or for the time that was missed. */
    boolean loading;
    int loadFailures;
    Instant loadRetry = Instant.EPOCH;
    boolean historyMissing;
    boolean asking;
    Instant asked = Instant.EPOCH;

    /** @param count so many finished candles were asked for */
    private record Loaded(Instant at, int count) {
    }

    AlertFeed(Listing listing, TradingCalendar calendar) {
        this.listing = listing;
        this.calendar = calendar;
    }

    /** Prices reach it, as far as anyone can tell. */
    boolean alive() {
        return subscription != null && !failed;
    }

    void quote(Spot price, Instant now) {
        heard = now;
        failed = false;
        failures = 0;
        price(price, now);
    }

    /** A price belongs to the candle of the time it was made, not of the time it arrived: in the morning venues still name yesterday's. */
    private void price(Spot price, Instant now) {
        spot = price;
        for (Bars candles : bars.values()) candles.price(made(now), price.price(), BigDecimal.ZERO);
    }

    private Instant made(Instant now) {
        return spot.time() == null || spot.time().isAfter(now) ? now : spot.time();
    }

    /** Candles have come; the price that is known is newer than their last one or falls into it. */
    void candles(AggregationPeriod period, List<Candle> candles, int count, Instant now) {
        Bars fresh = Bars.live(period, calendar, candles, now);
        if (spot != null) fresh.price(made(now), spot.price(), BigDecimal.ZERO);
        bars.put(period, fresh);
        loaded.put(period, new Loaded(now, count));
        loadFailures = 0;
    }

    /** @return whether the trade is newer than what the quotes said */
    boolean trade(MarketDataSnapshot.Quote trade, Instant now) {
        if (trade.time() == null || trade.price().signum() <= 0 || spot != null && !trade.time().isAfter(spot.time())) return false;
        boolean sameDay = spot != null && calendar.dayOf(spot.time()).equals(calendar.dayOf(trade.time()));
        // The day's figures stay true for the same day; those of an earlier day do not.
        price(sameDay ? new Spot(trade.price(), trade.time(), false, spot.previousClose(), spot.open(), spot.high(), spot.low(), spot.dayVolume())
                : Spot.of(trade.price(), trade.time()), now);
        return true;
    }

    /** The venue is open, but its quotes stand still; they may be old ones. */
    boolean still(Instant now) {
        Instant since = heard == null ? opened : heard;
        return alive() && !asking && since != null && calendar.inSession(now) && Duration.between(since, now).compareTo(STILL) > 0
                && Duration.between(asked, now).compareTo(AGAIN) >= 0;
    }

    void failed(Instant now) {
        failed = true;
        failures = Math.min(failures + 1, 6);
        retry = now.plusSeconds(10L << failures);
    }

    void loadFailed(Instant now) {
        loadFailures = Math.min(loadFailures + 1, 6);
        loadRetry = now.plusSeconds(10L << loadFailures);
    }

    /** Whether the candles this alarm looks at are there. */
    boolean has(Alert alert) {
        return bars.keySet().containsAll(AlertHistory.periods(alert).keySet());
    }

    /** Whether it is time to load so many of these candles, for the first time or again. */
    boolean due(AggregationPeriod period, int count, Instant now) {
        Loaded before = loaded.get(period);
        if (before == null || before.count() < count) return true;
        Instant last = before.at();
        if (Duration.between(last, now).compareTo(FRESH) < 0) return false;
        // While nothing is traded the candles stay as they are; only the day that has just closed is worth another look.
        Instant closing = calendar.sessionEnd(calendar.dayOf(now)).plus(Bars.AFTER_CLOSE);
        return calendar.inSession(now) || last.isBefore(closing) && !closing.isAfter(now) || !calendar.dayOf(last).equals(calendar.dayOf(now));
    }

    boolean closed(Instant now) {
        return !calendar.inSession(now) && (spot == null || spot.time() == null || Duration.between(spot.time(), now).compareTo(QUIET) > 0);
    }
}
