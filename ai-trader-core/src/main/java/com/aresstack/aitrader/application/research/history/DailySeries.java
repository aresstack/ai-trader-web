package com.aresstack.aitrader.application.research.history;

import com.aresstack.aitrader.domain.Listing;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The daily bars of one security at one listing, oldest first, one bar per trading day.
 *
 * @param symbol      the broker's display symbol; empty when it states none
 * @param listing     the listing the bars were read from
 * @param homeListing true when that listing belongs to the security's home market, so its volume
 *                    is the volume screeners mean; false for a foreign venue
 * @param since       the first day the last complete read asked for; earlier days were never requested
 * @param checkedAt   when the source was last asked for this series
 */
public record DailySeries(String isin, String instrumentId, String symbol, String name, String wkn, Listing listing,
                          boolean homeListing, LocalDate since, List<DailyBar> bars, Instant checkedAt) {
    public DailySeries {
        Objects.requireNonNull(isin, "isin");
        Objects.requireNonNull(instrumentId, "instrumentId");
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(since, "since");
        Objects.requireNonNull(checkedAt, "checkedAt");
        symbol = symbol == null ? "" : symbol.strip();
        name = name == null || name.isBlank() ? isin : name.strip();
        wkn = wkn == null ? "" : wkn.strip();
        bars = bars == null ? List.of() : bars.stream().sorted(Comparator.comparing(DailyBar::session)).toList();
    }

    public Optional<DailyBar> last() {
        return bars.isEmpty() ? Optional.empty() : Optional.of(bars.get(bars.size() - 1));
    }

    /** The newest {@code count} bars, oldest first; all of them when there are fewer. */
    public List<DailyBar> recent(int count) {
        return bars.size() <= count ? bars : bars.subList(bars.size() - count, bars.size());
    }

    /** The same series with its newest {@code count} bars only; {@link #since()} still says how far back it was read. */
    public DailySeries newest(int count) {
        if (bars.size() <= count) return this;
        return new DailySeries(isin, instrumentId, symbol, name, wkn, listing, homeListing, since, List.copyOf(recent(count)), checkedAt);
    }
}
