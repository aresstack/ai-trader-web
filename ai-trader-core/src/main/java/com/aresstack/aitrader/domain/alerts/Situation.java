package com.aresstack.aitrader.domain.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * What a condition gets to see at one moment. The moment may lie in the past: after a restart the program goes
 * through what it missed step by step, and a condition cannot tell the difference.
 */
public interface Situation {
    Instant time();

    /** The time zone of the venue; for what has no price, that of the user. */
    ZoneId zone();

    Alert alert();

    default AlertMemory memory() {
        return alert().memory();
    }

    /** The price now; empty while none has arrived. */
    Optional<Spot> price();

    /** Candles, oldest first; empty while they are not loaded. The last one may still be running, see {@link #running}. */
    List<Candle> bars(AggregationPeriod period);

    /** Whether the last candle of {@link #bars} is still running. */
    boolean running(AggregationPeriod period);

    /** What has happened since the last look, oldest first; only for conditions that need it. */
    List<Happening> happened();

    /**
     * The day the price belongs to. In the morning, before trading begins, venues still name yesterday's price;
     * that is no price of today.
     */
    default LocalDate day() {
        return price().map(Spot::time).orElse(time()).atZone(zone()).toLocalDate();
    }

    /** Close of the trading day before {@link #day}: as the venue names it, else from the daily candles. */
    default Optional<BigDecimal> previousClose() {
        Optional<BigDecimal> named = price().map(Spot::previousClose).filter(close -> close.signum() > 0);
        if (named.isPresent()) return named;
        List<Candle> days = bars(AggregationPeriod.ONE_DAY);
        LocalDate day = day();
        for (int i = days.size() - 1; i >= 0; i--) {
            if (days.get(i).time().atZone(zone()).toLocalDate().isBefore(day)) return Optional.of(days.get(i).close());
        }
        return Optional.empty();
    }
}
