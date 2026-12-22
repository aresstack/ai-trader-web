package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.data.Bar;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Joins the provider's history snapshots of one listing and interval into one {@link BarSeries}:
 * ordered by time, every candle once, corrections counted, and at most the last candle
 * unfinished.
 *
 * <ul>
 * <li>A snapshot replaces the range it covers; candles the provider no longer reports inside
 * that range disappear, older candles outside it stay.</li>
 * <li>Two candles with the same start are one candle; the later delivery wins.</li>
 * <li>A candle that changes after it was finished is a correction: its revision counts up. A
 * candle that changes while it is still forming is not.</li>
 * <li>The last candle is unfinished until its interval has ended by the clock: at the provider's
 * end time for it when given, else at the session end for a daily candle, else one nominal
 * interval after its start.</li>
 * </ul>
 *
 * Not thread-safe; one assembler per listing and request.
 */
public final class BarAssembler {
    private static final class Entry {
        Candle candle;
        int revision;
        boolean finished;
    }

    private final Listing listing;
    private final AggregationPeriod period;
    private final TradingCalendar calendar;
    private final String source;
    private final TreeMap<Instant, Entry> bars = new TreeMap<>();
    private boolean gaps;
    private int duplicates;

    public BarAssembler(Listing listing, AggregationPeriod period, TradingCalendar calendar, String source) {
        this.listing = Objects.requireNonNull(listing, "listing");
        this.period = Objects.requireNonNull(period, "period");
        this.calendar = Objects.requireNonNull(calendar, "calendar");
        this.source = source == null ? "" : source;
    }

    /**
     * Merge a snapshot and return the series as known now.
     *
     * @param quality quality of the newest data, e.g. live or delayed
     */
    public BarSeries accept(HistoricalDataSnapshot snapshot, Instant now, DataQuality quality) {
        TreeMap<Instant, Candle> incoming = new TreeMap<>();
        for (Candle candle : snapshot.candles()) {
            if (candle == null || candle.time() == null) continue;
            if (incoming.put(candle.time(), candle) != null) duplicates++;
        }
        if (!incoming.isEmpty()) {
            Instant first = incoming.firstKey();
            Instant last = incoming.lastKey();
            // Older candles are kept, but what lies between them and this snapshot is unknown.
            if (!bars.isEmpty() && bars.lastKey().isBefore(first)) gaps = true;
            bars.subMap(first, true, last, true).keySet().removeIf(time -> !incoming.containsKey(time));
            bars.tailMap(last, false).clear();
            for (Map.Entry<Instant, Candle> candle : incoming.entrySet()) {
                Entry entry = bars.get(candle.getKey());
                if (entry == null) {
                    entry = new Entry();
                    entry.candle = candle.getValue();
                    bars.put(candle.getKey(), entry);
                } else if (!same(entry.candle, candle.getValue())) {
                    if (entry.finished) entry.revision++;
                    entry.candle = candle.getValue();
                }
            }
        }
        return series(now, quality, snapshot.lastAggregateEndTime());
    }

    /** The series as last assembled, with another quality, e.g. stale after an interruption. */
    public BarSeries current(Instant now, DataQuality quality) {
        return series(now, quality, null);
    }

    /** Candles that arrived more than once inside one snapshot. */
    public int duplicates() {
        return duplicates;
    }

    private BarSeries series(Instant now, DataQuality quality, Instant providerEnd) {
        List<Bar> result = new ArrayList<>(bars.size());
        int index = 0;
        for (Entry entry : bars.values()) {
            boolean last = ++index == bars.size();
            boolean finished = !last || !end(entry.candle.time(), providerEnd).isAfter(now);
            if (finished) entry.finished = true;
            result.add(new Bar(entry.candle, finished, entry.revision));
        }
        return new BarSeries(listing, period, calendar.zone(), result, source, quality, now, gaps);
    }

    private Instant end(Instant start, Instant providerEnd) {
        if (providerEnd != null && providerEnd.isAfter(start)) return providerEnd;
        if (period == AggregationPeriod.ONE_DAY) {
            Instant sessionEnd = calendar.sessionEnd(calendar.dayOf(start));
            if (sessionEnd.isAfter(start)) return sessionEnd;
        }
        return start.plus(BarSeries.nominal(period));
    }

    private static boolean same(Candle a, Candle b) {
        return equal(a.open(), b.open()) && equal(a.high(), b.high()) && equal(a.low(), b.low())
                && equal(a.close(), b.close()) && equal(a.volume(), b.volume());
    }

    private static boolean equal(java.math.BigDecimal a, java.math.BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }
}
