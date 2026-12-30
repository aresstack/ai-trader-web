package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;

/**
 * Candles of one period: the loaded ones and those that have grown since from single prices. Not thread-safe;
 * whoever holds it takes care of that.
 */
final class Bars {
    /** A day counts as finished this long after the session: the closing auction still makes a price then. */
    static final Duration AFTER_CLOSE = Duration.ofMinutes(10);

    private final AggregationPeriod period;
    private final TradingCalendar calendar;
    private final List<Candle> closed = new ArrayList<>();
    /** Loaded candles that had not ended at the start; each takes the place of the one grown here once its time is over. */
    private final Deque<Candle> official = new ArrayDeque<>();
    private Candle running;

    private Bars(AggregationPeriod period, TradingCalendar calendar, List<Candle> loaded, Instant start) {
        this.period = period;
        this.calendar = calendar;
        for (Candle candle : loaded.stream().filter(candle -> candle.time() != null && candle.close() != null)
                .sorted(Comparator.comparing(Candle::time)).toList()) {
            if (!end(candle.time()).isAfter(start)) closed.add(candle);
            else official.add(candle);
        }
    }

    /** Continues from now on; the candle that is running at the moment goes on growing. */
    static Bars live(AggregationPeriod period, TradingCalendar calendar, List<Candle> loaded, Instant now) {
        Bars bars = new Bars(period, calendar, loaded, now);
        bars.running = bars.official.pollLast();
        bars.official.clear();
        return bars;
    }

    /** Goes through the past again from {@code start} on: later candles stay hidden until their time is over. */
    static Bars replay(AggregationPeriod period, TradingCalendar calendar, List<Candle> loaded, Instant start) {
        return new Bars(period, calendar, loaded, start);
    }

    /** Finishes what has ended by then. */
    void until(Instant time) {
        while (!official.isEmpty() && !end(official.peek().time()).isAfter(time)) {
            Candle done = official.poll();
            if (running != null && key(running.time()) <= key(done.time())) running = null;
            closed.add(done);
        }
        if (running != null && !end(running.time()).isAfter(time)) {
            closed.add(running);
            running = null;
        }
    }

    /** One more price; {@code volume} pieces were traded with it, zero when unknown. */
    void price(Instant time, BigDecimal price, BigDecimal volume) {
        until(time);
        long key = key(time);
        // Prices after the close belong to a day that is over; a second candle for it would be a day that never was.
        if (!closed.isEmpty() && key <= key(closed.getLast().time())) return;
        if (running == null || key(running.time()) != key) {
            running = new Candle(start(time), price, price, price, price, volume);
            return;
        }
        running = new Candle(running.time(), running.open(), running.high().max(price), running.low().min(price), price,
                running.volume() == null ? volume : running.volume().add(volume));
    }

    /** The same candles as they would be if the price stood there now. */
    Bars at(Instant now, BigDecimal price) {
        Bars then = new Bars(period, calendar, List.of(), now);
        then.closed.addAll(closed);
        then.running = running;
        then.price(now, price, BigDecimal.ZERO);
        return then;
    }

    /** Oldest first, the running one last. */
    List<Candle> candles() {
        if (running == null) return List.copyOf(closed);
        List<Candle> all = new ArrayList<>(closed.size() + 1);
        all.addAll(closed);
        all.add(running);
        return List.copyOf(all);
    }

    boolean running() {
        return running != null;
    }

    /** Numbers the intervals, so that two times can be asked whether they fall into the same one. */
    private long key(Instant time) {
        return period == AggregationPeriod.ONE_DAY ? calendar.dayOf(time).toEpochDay() : Math.floorDiv(time.getEpochSecond(), period.length().toSeconds());
    }

    private Instant start(Instant time) {
        return period == AggregationPeriod.ONE_DAY ? calendar.dayOf(time).atStartOfDay(calendar.zone()).toInstant()
                : Instant.ofEpochSecond(key(time) * period.length().toSeconds());
    }

    private Instant end(Instant start) {
        return end(period, calendar, start);
    }

    /** When a candle that began then is finished. */
    static Instant end(AggregationPeriod period, TradingCalendar calendar, Instant start) {
        if (period != AggregationPeriod.ONE_DAY) return start.plus(period.length());
        LocalDate day = calendar.dayOf(start);
        return calendar.sessionEnd(day).plus(AFTER_CLOSE);
    }
}
