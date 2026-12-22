package com.aresstack.aitrader.domain.trading.data;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

/**
 * History and live data of one listing joined into one series: ordered by time, duplicates
 * removed, later corrections counted per bar. The series names its interval, the exchange time
 * zone, its origin and how current it is.
 *
 * @param bars     oldest first; at most the last bar is unfinished
 * @param zone     time zone of the venue's trading calendar
 * @param source   short name of the origin
 * @param quality  quality of the newest data in the series
 * @param loadedAt when the series was last brought up to date
 * @param gaps     whether the provider's data is known to have holes inside the series
 */
public record BarSeries(Listing listing, AggregationPeriod period, ZoneId zone, List<Bar> bars, String source,
                        DataQuality quality, Instant loadedAt, boolean gaps) {
    public BarSeries {
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(zone, "zone");
        bars = bars == null ? List.of() : List.copyOf(bars);
        source = source == null ? "" : source;
        Objects.requireNonNull(quality, "quality");
        for (int i = 1; i < bars.size(); i++) {
            if (!bars.get(i).candle().time().isAfter(bars.get(i - 1).candle().time())) {
                throw new IllegalArgumentException("Bars must be strictly ordered by time.");
            }
            if (!bars.get(i - 1).closed()) throw new IllegalArgumentException("Only the last bar may be unfinished.");
        }
    }

    /** A series of finished candles, e.g. from a fixture or a replay. */
    public static BarSeries ofClosed(Listing listing, AggregationPeriod period, ZoneId zone, List<Candle> candles,
                                     String source, DataQuality quality, Instant loadedAt) {
        return new BarSeries(listing, period, zone, candles.stream().map(Bar::closed).toList(), source, quality, loadedAt, false);
    }

    /** The finished candles only: the sole input of every confirmed signal. */
    public List<Candle> closedCandles() {
        return bars.stream().filter(Bar::closed).map(Bar::candle).toList();
    }

    /** All candles including an unfinished last one, for drawing. */
    public List<Candle> candles() {
        return bars.stream().map(Bar::candle).toList();
    }

    /**
     * The series as it was known at a moment: only bars that had closed by then, nothing later.
     * A bar counts as closed at the start of its successor or one nominal interval after its own
     * start, whichever comes first; that is conservative for a daily bar on its own evening.
     * Replays use this to keep the future out.
     */
    public BarSeries until(Instant at) {
        List<Bar> known = new java.util.ArrayList<>();
        for (int i = 0; i < bars.size(); i++) {
            Bar bar = bars.get(i);
            Instant closedAt = bar.candle().time().plus(nominal(period));
            if (i + 1 < bars.size() && bars.get(i + 1).candle().time().isBefore(closedAt)) closedAt = bars.get(i + 1).candle().time();
            if (!bar.closed() || closedAt.isAfter(at)) break;
            known.add(bar);
        }
        return new BarSeries(listing, period, zone, known, source, quality, loadedAt, gaps);
    }

    /** Nominal length of one interval. */
    public static java.time.Duration nominal(AggregationPeriod period) {
        return switch (period) {
            case ONE_SECOND -> java.time.Duration.ofSeconds(1);
            case ONE_MINUTE -> java.time.Duration.ofMinutes(1);
            case FIVE_MINUTES -> java.time.Duration.ofMinutes(5);
            case FIFTEEN_MINUTES -> java.time.Duration.ofMinutes(15);
            case THIRTY_MINUTES -> java.time.Duration.ofMinutes(30);
            case ONE_HOUR -> java.time.Duration.ofHours(1);
            case ONE_DAY -> java.time.Duration.ofDays(1);
        };
    }

    public boolean isEmpty() {
        return bars.isEmpty();
    }
}
