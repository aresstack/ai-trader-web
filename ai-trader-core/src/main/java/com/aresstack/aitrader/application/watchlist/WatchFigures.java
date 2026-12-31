package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.application.briefing.SessionMove;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * What the daily prices of a watched listing say about it: the last 52 weeks, the last four weeks as a line, and what is
 * usual on an ordinary day. They come from the very listing the list shows, so a price in euros is never held against a
 * range in dollars. The newest trading day is kept apart: today is judged by what was known before today.
 *
 * @param newest   the newest trading day with prices; it may still be running
 * @param before   lowest and highest price of the 52 weeks before that day; null for a value that never traded before
 * @param weeks    the closes of the last four weeks, oldest first, the newest day last
 * @param volume   units traded on a usual day; null when the venue states none
 * @param move     how far the price moves on a usual day, in percent; null while unknown
 * @param patterns chart patterns that were completed on the newest day or shortly before it
 * @param readAt   when the prices were read
 */
public record WatchFigures(DailyBar newest, PriceRange before, List<BigDecimal> weeks, BigDecimal volume, Double move,
                           List<Pattern> patterns, Instant readAt) {
    /** The quality of a price that was remembered from an earlier day, not delivered. */
    static final String REMEMBERED = "remembered";
    /** Four weeks of trading. */
    public static final int WEEKS = 20;
    /** How many days decide what volume is usual. */
    private static final int USUAL_DAYS = 20;
    /** Fewer days say nothing about what is usual. */
    private static final int USUAL_MINIMUM = 8;

    /**
     * A chart pattern found in the daily prices.
     *
     * @param name   what it is called, e.g. "Doppelboden"
     * @param detail what it is said to mean, in one sentence
     * @param day    the day that completed it
     * @param signal under which name it is measured what came of it, see {@link com.aresstack.aitrader.application.evidence.Evidence}
     */
    public record Pattern(String name, String detail, LocalDate day, String signal) {
        public Pattern {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(day, "day");
            detail = detail == null ? "" : detail;
            signal = signal == null ? "" : signal;
        }
    }

    public WatchFigures {
        Objects.requireNonNull(newest, "newest");
        Objects.requireNonNull(readAt, "readAt");
        weeks = weeks == null ? List.of() : List.copyOf(weeks);
        patterns = patterns == null ? List.of() : List.copyOf(patterns);
    }

    /** From daily bars, oldest first; empty without a single one. */
    public static Optional<WatchFigures> of(List<DailyBar> bars, List<Pattern> patterns, Instant readAt) {
        if (bars.isEmpty()) return Optional.empty();
        DailyBar newest = bars.getLast();
        List<DailyBar> earlier = bars.subList(0, bars.size() - 1);
        PriceRange before = PriceRange.of(earlier, newest.session()).orElse(null);
        List<BigDecimal> weeks = bars.subList(Math.max(0, bars.size() - WEEKS), bars.size()).stream().map(DailyBar::close).toList();
        OptionalDouble move = SessionMove.usual(bars);
        return Optional.of(new WatchFigures(newest, before, weeks, usualVolume(earlier),
                move.isPresent() ? move.getAsDouble() : null, patterns, readAt));
    }

    /** The middle one of the last days: a single day full of news does not count as usual. */
    private static BigDecimal usualVolume(List<DailyBar> earlier) {
        List<BigDecimal> volumes = new ArrayList<>();
        for (DailyBar bar : earlier.subList(Math.max(0, earlier.size() - USUAL_DAYS), earlier.size())) {
            if (bar.volume() != null && bar.volume().signum() > 0) volumes.add(bar.volume());
        }
        if (volumes.size() < USUAL_MINIMUM) return null;
        volumes.sort(null);
        return volumes.get(volumes.size() / 2);
    }

    /** The 52 weeks before a trading day: what a price of that day has to beat for a new low or high. */
    public Optional<PriceRange> rangeBefore(LocalDate day) {
        if (!day.isAfter(newest.session())) return Optional.ofNullable(before);
        PriceRange start = before != null ? before
                : new PriceRange(newest.low(), newest.session(), newest.high(), newest.session(), newest.session());
        return Optional.of(start.including(newest.low(), newest.session()).including(newest.high(), newest.session()));
    }

    /** The whole range including the prices of the given day so far; null prices are left out. */
    public PriceRange range(LocalDate day, BigDecimal low, BigDecimal high) {
        LocalDate next = newest.session().plusDays(1);
        PriceRange known = rangeBefore(day.isAfter(newest.session()) ? day : next).orElseThrow();
        return known.including(low, day).including(high, day);
    }

    /** The closes of the last four weeks with a later price at the end; the price replaces the close of its own day. */
    public List<BigDecimal> weeksWith(LocalDate day, BigDecimal price) {
        if (price == null) return weeks;
        List<BigDecimal> line = new ArrayList<>(weeks);
        if (day.isAfter(newest.session())) line.add(price);
        else if (!line.isEmpty()) line.set(line.size() - 1, price);
        return List.copyOf(line);
    }

    /**
     * The newest day as a price, to be shown until the venue delivers one, e.g. before the login. It is as old as that day
     * and says so; {@link Watched#remembered()} tells it from a delivered one.
     */
    public MarketDataSnapshot remembered(Listing listing) {
        Instant close = VenueHours.of(null, listing).endOf(newest.session());
        Instant time = close.isBefore(readAt) ? close : readAt;
        BigDecimal before = weeks.size() < 2 ? null : weeks.get(weeks.size() - 2);
        return new MarketDataSnapshot(listing, REMEMBERED, Optional.of(new MarketDataSnapshot.Quote(newest.close(), null, time)), null, null,
                Optional.ofNullable(before), Optional.ofNullable(newest.open()), Optional.ofNullable(newest.high()), Optional.ofNullable(newest.low()),
                Optional.ofNullable(newest.volume()), readAt);
    }

    /** How often a turnover holds the usual one of a whole day; empty while either is unknown. */
    public OptionalDouble volumeRatio(BigDecimal today) {
        if (today == null || volume == null || volume.signum() <= 0) return OptionalDouble.empty();
        return OptionalDouble.of(today.doubleValue() / volume.doubleValue());
    }
}
