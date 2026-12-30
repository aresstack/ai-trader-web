package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Turns a provider quote into a {@link QuoteSnapshot} whose fields each say where they come
 * from, how old they are and how far they can be trusted.
 *
 * <ul>
 * <li>{@code asOf} is the provider's time of that very field; bid, ask and last have their own.</li>
 * <li>{@code delay} is the known delay: zero for real time, unknown ({@code null}) for a delayed
 * venue, because the provider does not name the duration.</li>
 * <li>Quality: the provider's "realtime" is {@link DataQuality#LIVE}, "delayed" is
 * {@link DataQuality#DELAYED}; any other marker is treated as delayed and named in the note.</li>
 * <li>{@link DataQuality#STALE}: the stream is interrupted, or bid/ask are older than the
 * freshness window. What a delayed venue sends is late by its very nature, so there the window
 * begins only after the usual delay. The last trade does not age by itself; its age is in
 * {@code asOf}.</li>
 * </ul>
 */
public final class QuoteReading {
    public static final Duration DEFAULT_FRESHNESS = Duration.ofMinutes(5);
    /** How long exchanges hold back the prices they do not hand out in real time. */
    public static final Duration USUAL_DELAY = Duration.ofMinutes(15);
    static final String INTERRUPTED = "Kursstrom unterbrochen; letzter bekannter Wert.";

    private final String source;
    private final Clock clock;
    private final Duration freshness;
    private final DataQuality fixed;

    /**
     * @param freshness how old bid and ask may be before they stop counting as fresh; at a delayed venue on top of the usual delay
     * @param fixed     quality for every delivered value that the provider does not mark as
     *                  delayed, e.g. {@link DataQuality#FIXTURE} for demo data; {@code null} reads
     *                  the marker
     */
    public QuoteReading(String source, Clock clock, Duration freshness, DataQuality fixed) {
        this.source = Objects.requireNonNull(source, "source");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.freshness = freshness == null ? DEFAULT_FRESHNESS : freshness;
        this.fixed = fixed;
    }

    public String source() {
        return source;
    }

    /** @param streamCurrent false when the value is the last one of an interrupted stream */
    public QuoteSnapshot of(MarketDataSnapshot snapshot, boolean streamCurrent) {
        Base base = base(snapshot.quality());
        Instant now = clock.instant();
        return new QuoteSnapshot(snapshot.listing(),
                price(snapshot.bid(), base, streamCurrent, now, true),
                price(snapshot.ask(), base, streamCurrent, now, true),
                price(snapshot.last(), base, streamCurrent, now, false),
                size(snapshot.bid(), base, streamCurrent, now, true),
                size(snapshot.ask(), base, streamCurrent, now, true));
    }

    public QuoteSnapshot unavailable(Listing listing, String reason) {
        Sourced<BigDecimal> missing = Sourced.unavailable(source, reason);
        return new QuoteSnapshot(listing, missing, missing, missing, missing, missing);
    }

    /** The quality a provider marker stands for, before ageing. */
    public DataQuality quality(String marker) {
        return base(marker).quality;
    }

    private record Base(DataQuality quality, Duration delay, String note) {
    }

    private Base base(String marker) {
        String value = marker == null ? "" : marker.strip().toLowerCase(java.util.Locale.ROOT);
        // Synthetic data keeps its own label, but a venue it presents as delayed stays delayed.
        if (fixed != null && !value.equals("delayed")) return new Base(fixed, fixed == DataQuality.FIXTURE ? Duration.ZERO : null, "");
        if (value.equals("realtime")) return new Base(DataQuality.LIVE, Duration.ZERO, "");
        if (value.equals("delayed")) return new Base(DataQuality.DELAYED, null, "Verzögerte Kurse; Dauer vom Anbieter nicht genannt.");
        return new Base(DataQuality.DELAYED, null, "Kursqualität „" + value + "“ nicht bekannt; als verzögert behandelt.");
    }

    private Sourced<BigDecimal> price(Optional<MarketDataSnapshot.Quote> quote, Base base, boolean streamCurrent, Instant now, boolean ages) {
        if (quote.isEmpty()) return Sourced.unavailable(source, "Nicht geliefert.");
        return sourced(quote.get().price(), quote.get().time(), base, streamCurrent, now, ages);
    }

    private Sourced<BigDecimal> size(Optional<MarketDataSnapshot.Quote> quote, Base base, boolean streamCurrent, Instant now, boolean ages) {
        if (quote.isEmpty() || quote.get().size() == null) return Sourced.unavailable(source, "Volumen nicht geliefert.");
        return sourced(quote.get().size(), quote.get().time(), base, streamCurrent, now, ages);
    }

    private Sourced<BigDecimal> sourced(BigDecimal value, Instant time, Base base, boolean streamCurrent, Instant now, boolean ages) {
        if (!streamCurrent) return new Sourced<>(value, time, source, DataQuality.STALE, base.delay, INTERRUPTED);
        Duration allowed = base.quality == DataQuality.DELAYED ? freshness.plus(USUAL_DELAY) : freshness;
        if (ages && time != null && Duration.between(time, now).compareTo(allowed) > 0) {
            return new Sourced<>(value, time, source, DataQuality.STALE, base.delay,
                    "Kurszeit älter als " + allowed.toMinutes() + " Minuten.");
        }
        String note = time == null && base.note.isEmpty() ? "Quelle nennt keine Kurszeit." : base.note;
        return new Sourced<>(value, time, source, base.quality, base.delay, note);
    }
}
