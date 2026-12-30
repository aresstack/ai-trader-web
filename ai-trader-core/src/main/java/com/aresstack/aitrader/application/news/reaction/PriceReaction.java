package com.aresstack.aitrader.application.news.reaction;

import com.aresstack.aitrader.domain.Listing;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * What a price made of a report. All moves are in percent and count from the last price before the report. Whether the
 * report caused them nobody can tell; the move until the end of the first trading day says the most, because later days
 * bring reports of their own.
 *
 * @param listing where it was measured
 * @param before  the last price before the report
 * @param price   the newest price
 * @param at      when the newest price was made
 * @param hour    the move in the first hour of trading after the report; null while that hour runs, and where nobody can
 *                tell because only the day of the report is known or only daily prices are left
 * @param day     the move until the end of the first trading day after the report; null while that day runs
 * @param since   the move until the newest price; null as long as nobody has traded since the report
 * @param opens   when trading goes on, as long as nobody has traded since; null otherwise or where it is not known
 * @param line    the prices around the report
 */
public record PriceReaction(Listing listing, double before, double price, Instant at, Double hour, Double day, Double since, Instant opens, Line line) {
    /**
     * @param prices oldest first, one per candle; a night takes no room
     * @param known  position of the last price before the report; from here on the prices know about it
     */
    public record Line(List<Double> prices, int known) {
        public Line {
            prices = List.copyOf(prices);
        }
    }

    public PriceReaction {
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(line, "line");
    }

    /** Whether anybody has traded since the report. */
    public boolean traded() {
        return since != null;
    }

    /** The move on the first trading day after the report, as far as it has gone; null as long as nobody has traded since. */
    public Double first() {
        return day != null ? day : since;
    }
}
