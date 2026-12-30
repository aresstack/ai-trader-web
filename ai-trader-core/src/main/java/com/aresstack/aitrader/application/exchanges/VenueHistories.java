package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * The {@link VenueHistory} of the venues the user looks at. Each is read once per trading day and kept while the program runs,
 * so that going back and forth between securities costs nothing.
 */
public final class VenueHistories {
    private static final int KEPT = 200;
    private static final AggregationPeriod PART = AggregationPeriod.ONE_HOUR;
    /** Calendar days: a year and a little more, and twenty trading days with a holiday or two. */
    private static final int YEAR = 370, MONTH = 32;

    private record Read(LocalDate day, VenueHistory history) {
    }

    private final BiFunction<Listing, HistoryRequest, List<Candle>> candles;
    private final Clock clock;
    private final Map<ListingId, Read> kept = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<ListingId, Read> eldest) {
            return size() > KEPT;
        }
    };

    /** @param candles reads the candles of a venue, the oldest first; may wait and may fail */
    public VenueHistories(BiFunction<Listing, HistoryRequest, List<Candle>> candles, Clock clock) {
        this.candles = candles;
        this.clock = clock;
    }

    /** What is known already, without waiting. */
    public Optional<VenueHistory> known(Instrument instrument, Listing listing) {
        LocalDate day = VenueHours.of(instrument, listing).dayAt(clock.instant());
        synchronized (kept) {
            return Optional.ofNullable(kept.get(listing.id())).filter(read -> read.day().equals(day)).map(Read::history);
        }
    }

    /**
     * Reads it where it is not known yet; waits, so call it from a worker.
     *
     * @return what could be read; a part that fails is left out and asked for again the next time
     */
    public VenueHistory load(Instrument instrument, Listing listing) {
        Optional<VenueHistory> known = known(instrument, listing);
        if (known.isPresent()) return known.get();
        VenueHours hours = VenueHours.of(instrument, listing);
        LocalDate day = hours.dayAt(clock.instant());
        List<Candle> days = read(listing, new HistoryRequest(day.minusDays(YEAR), AggregationPeriod.ONE_DAY));
        List<Candle> parts = read(listing, new HistoryRequest(day.minusDays(MONTH), PART));
        VenueHistory history = new VenueHistory(days == null ? Optional.empty() : PriceRange.of(days.stream()
                .map(candle -> new DailyBar(hours.dateOf(candle.time()), candle.open(), candle.high(), candle.low(), candle.close(), candle.volume())).toList(), day.minusDays(1)),
                parts == null ? Optional.empty() : UsualVolume.of(parts, PART, hours.zone(), day));
        if (days != null && parts != null) {
            synchronized (kept) {
                kept.put(listing.id(), new Read(day, history));
            }
        }
        return history;
    }

    private List<Candle> read(Listing listing, HistoryRequest request) {
        try {
            return candles.apply(listing, request);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }
}
