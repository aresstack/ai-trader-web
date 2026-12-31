package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * One value of a watchlist with everything the program knows about it at this moment. The sources of hints judge it, the
 * columns read from it, and the advisors are told it. Whatever has not arrived yet is missing, never guessed.
 *
 * @param price   latest market data; null before the first price
 * @param figures what its daily prices say; null while they are read
 * @param next    its next date; null when none is known
 * @param own     what the user has noted down about it
 * @param hints   why it deserves a look, the most urgent first; empty while the sources are asked
 * @param now     the moment, in the user's time zone
 */
public record Watched(WatchlistEntry entry, MarketDataSnapshot price, WatchFigures figures, NextDate next, Personal own,
                      List<WatchHint> hints, ZonedDateTime now) {
    public Watched {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(now, "now");
        own = own == null ? Personal.NOTHING : own;
        hints = hints == null ? List.of() : List.copyOf(hints);
    }

    /** A value about which the user has noted down nothing. */
    public Watched(WatchlistEntry entry, MarketDataSnapshot price, WatchFigures figures, NextDate next, List<WatchHint> hints, ZonedDateTime now) {
        this(entry, price, figures, next, Personal.NOTHING, hints, now);
    }

    /** An entry and its price, nothing else known. */
    public static Watched of(WatchlistEntry entry, MarketDataSnapshot price) {
        return new Watched(entry, price, null, null, List.of(), ZonedDateTime.now());
    }

    public Watched withHints(List<WatchHint> found) {
        return new Watched(entry, price, figures, next, own, found, now);
    }

    /** The same value with a price that has just come; its hints are thought over a little later. */
    public Watched withPrice(MarketDataSnapshot latest, ZonedDateTime moment) {
        return new Watched(entry, latest, figures, next, own, hints, moment);
    }

    /** The same value as if the user had noted this down about it. */
    public Watched noted(Personal other) {
        return new Watched(entry, price, figures, next, other, hints, now);
    }

    /** The same value with hints of these kinds before the others; what needs attention today stays in front. */
    public Watched led(Set<WatchHint.Symbol> kinds) {
        if (kinds.isEmpty() || hints.size() < 2 || hints.getFirst().attention()) return this;
        List<WatchHint> led = new ArrayList<>(hints);
        led.sort(Comparator.comparing(hint -> !kinds.contains(hint.symbol())));
        return withHints(led);
    }

    /** Whether the price is only the last known close, shown until a real one arrives. */
    public boolean remembered() {
        return price != null && WatchFigures.REMEMBERED.equals(price.quality());
    }

    /** The most urgent reason for a look. */
    public Optional<WatchHint> hint() {
        return hints.isEmpty() ? Optional.empty() : Optional.of(hints.getFirst());
    }

    public Optional<NextDate> nextDate() {
        return Optional.ofNullable(next);
    }

    public Optional<BigDecimal> last() {
        return price == null ? Optional.empty() : price.last().map(MarketDataSnapshot.Quote::price);
    }

    /** The change against the close before, in percent. */
    public Optional<BigDecimal> change() {
        return Optional.ofNullable(QuoteColumn.changePercent(price));
    }

    /** The trading day the price belongs to: on a weekend it is Friday, before the opening the day before. */
    public LocalDate session() {
        VenueHours hours = VenueHours.of(null, entry.listing());
        Instant time = price == null ? null : price.last().map(MarketDataSnapshot.Quote::time).orElse(null);
        return time == null ? hours.dayAt(now.toInstant()) : hours.dateOf(time);
    }

    /** Whether the price is one of today, so "today" may be said about it. */
    public boolean today() {
        return !session().isBefore(now.toLocalDate());
    }

    /** Stable key of the security across windows: its ISIN, else its WKN, else the provider's id. */
    public String key() {
        return key(entry);
    }

    public static String key(WatchlistEntry entry) {
        if (!entry.isin().isBlank()) return entry.isin().strip().toUpperCase(Locale.ROOT);
        if (!entry.wkn().isBlank()) return entry.wkn().strip().toUpperCase(Locale.ROOT);
        return entry.listing().instrumentId();
    }

    /** The security as far as the entry knows it, enough to open a window for it. */
    public Instrument instrument() {
        return instrument(entry);
    }

    public static Instrument instrument(WatchlistEntry entry) {
        return new Instrument(entry.listing().instrumentId(), entry.instrumentName(), entry.listing().venue(), entry.listing().currency(),
                entry.isin(), entry.wkn(), entry.listing().priceFactor(), List.of(entry.listing().exchangeId()));
    }

    /** Today's turnover against that of a usual day, e.g. 1.8. */
    BigDecimal volumeRatio() {
        if (figures == null || price == null) return null;
        var ratio = figures.volumeRatio(price.dayVolume().orElse(null));
        return ratio.isEmpty() ? null : BigDecimal.valueOf(ratio.getAsDouble()).setScale(2, RoundingMode.HALF_UP);
    }

    /** The 52 weeks including the prices of this session. */
    public Optional<PriceRange> year() {
        if (figures == null) return Optional.empty();
        return Optional.of(figures.range(session(), price == null ? null : price.low().or(this::last).orElse(null),
                price == null ? null : price.high().or(this::last).orElse(null)));
    }

    /** Where the price stands between the low (0) and the high (100) of the last 52 weeks. */
    BigDecimal yearPosition() {
        BigDecimal shown = last().orElse(figures == null ? null : figures.newest().close());
        if (shown == null) return null;
        return year().map(range -> BigDecimal.valueOf(range.position(shown) * 100).setScale(1, RoundingMode.HALF_UP)).orElse(null);
    }

    /** How it stands to the price its user waits for; empty when he waits for none. */
    public Optional<WishWay> wish() {
        return WishWay.of(this);
    }

    /** The change since the value was added to the list, in percent. */
    public BigDecimal sinceAdded() {
        BigDecimal start = entry.startPrice().orElse(null);
        BigDecimal last = last().orElse(null);
        if (start == null || last == null) return null;
        return last.subtract(start).multiply(BigDecimal.valueOf(100)).divide(start, MathContext.DECIMAL64);
    }
}
