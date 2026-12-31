package com.aresstack.aitrader.domain.evidence;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * One day a share gave a signal, and what came of buying it at the next open.
 *
 * @param day     the trading day whose close gave the signal
 * @param passed  trading days that have gone by since, at most as many as the share would have been held
 * @param move    percent from that open to the close at the end of the holding time, before costs. While the case still runs
 *                to the newest close, and null on the newest day, because nobody could have bought yet
 * @param warrant percent a {@link TypicalWarrant} would have brought instead; null while the case runs and where none can be
 *                reckoned
 * @param closes  the closes from some weeks before the signal to the end of the holding time, oldest first
 * @param signal  position of the day of the signal in them
 */
public record PastCase(String isin, String name, Situation.Market market, LocalDate day, int passed, Double move, Double warrant,
                       List<Double> closes, int signal) {
    public PastCase {
        Objects.requireNonNull(isin, "isin");
        Objects.requireNonNull(market, "market");
        Objects.requireNonNull(day, "day");
        name = name == null || name.isBlank() ? isin : name.strip();
        closes = List.copyOf(closes);
        if (signal < 0 || signal >= closes.size()) throw new IllegalArgumentException("The day of the signal needs a close.");
    }
}
