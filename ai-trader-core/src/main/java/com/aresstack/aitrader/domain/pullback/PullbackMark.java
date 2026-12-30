package com.aresstack.aitrader.domain.pullback;

import com.aresstack.aitrader.domain.Listing;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * What the user did with a fall. It belongs to that fall, not to the stock: the next one starts afresh.
 *
 * @param fallDay  the worst day of the fall, which names it together with the ISIN
 * @param price    price when it was marked
 * @param percent  size of the fall when it was marked
 * @param span     over which it was measured
 * @param reason   reason and verdict of that moment in short, so that one remembers
 * @param market   id of the home market, to find the prices again
 */
public record PullbackMark(Kind kind, String isin, String name, String instrumentId, Listing listing, String market, LocalDate fallDay,
                           PullbackSpan span, double percent, double price, LocalDate markedDay, Instant markedAt, String reason, String verdict) {
    public enum Kind {
        /** The detail was open. */
        SEEN("seen", "angesehen"),
        WATCHED("watched", "beobachtet"),
        /** Out of the list until the next fall. */
        DISMISSED("dismissed", "verworfen");

        private final String id;
        private final String label;

        Kind(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public String id() {
            return id;
        }

        public String label() {
            return label;
        }

        public static java.util.Optional<Kind> of(String id) {
            for (Kind kind : values()) if (kind.id.equals(id)) return java.util.Optional.of(kind);
            return java.util.Optional.empty();
        }
    }

    public PullbackMark {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(isin, "isin");
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(fallDay, "fallDay");
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(markedDay, "markedDay");
        Objects.requireNonNull(markedAt, "markedAt");
        name = name == null || name.isBlank() ? isin : name;
        instrumentId = instrumentId == null ? "" : instrumentId;
        market = market == null ? "" : market;
        reason = reason == null ? "" : reason;
        verdict = verdict == null ? "" : verdict;
    }

    /** Whether it speaks of this fall of this stock. */
    public boolean about(String isin, LocalDate worstDay) {
        return this.isin.equalsIgnoreCase(isin) && fallDay.equals(worstDay);
    }

    public PullbackMark as(Kind other) {
        return new PullbackMark(other, isin, name, instrumentId, listing, market, fallDay, span, percent, price, markedDay, markedAt, reason, verdict);
    }
}
