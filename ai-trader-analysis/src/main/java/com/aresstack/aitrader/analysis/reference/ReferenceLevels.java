package com.aresstack.aitrader.analysis.reference;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The technical reference values of one instrument, computed deterministically from its daily
 * candles and independent of any UI: moving averages with the last golden or death cross,
 * the 52-week range, the highest price of the available history, year-to-date performance,
 * RSI, ATR, ADX, relative volume and support/resistance zones. Figures that cannot be
 * computed from the data are absent, never estimated.
 *
 * @param tradingDays   number of daily candles the figures rest on
 * @param from          first and {@code to} last date of the history used
 * @param current       last close
 * @param averages      simple moving averages by period, only those the history is long enough for
 * @param lastCross     the most recent crossing of the 50- and 200-day lines, if both exist and crossed
 * @param historicHigh  highest high of the available history; honest about its span via {@code from}
 * @param ytdPercent    change since the last close of the previous year, or since the first close of this year
 * @param relativeVolume last day's volume relative to the 20-day average, 1 = usual
 */
public record ReferenceLevels(Instant computedAt, int tradingDays, LocalDate from, LocalDate to, double current,
                              Map<Integer, Double> averages, TrendCross lastCross, Double high52, Double low52,
                              Double historicHigh, LocalDate historicHighDate, Double ytdPercent, Double rsi, Double atr,
                              Double adx, Double relativeVolume, List<PriceZone> zones) {
    /** A crossing of the 50- and 200-day lines: golden when the 50 went above, death when below. */
    public record TrendCross(Kind kind, LocalDate date) {
        public enum Kind { GOLDEN, DEATH }
    }

    public ReferenceLevels {
        averages = averages == null ? Map.of() : Map.copyOf(averages);
        zones = zones == null ? List.of() : List.copyOf(zones);
    }

    public Optional<Double> average(int period) {
        return Optional.ofNullable(averages.get(period));
    }

    public List<PriceZone> supports() {
        return zones.stream().filter(zone -> zone.kind() == PriceZone.Kind.SUPPORT).toList();
    }

    public List<PriceZone> resistances() {
        return zones.stream().filter(zone -> zone.kind() == PriceZone.Kind.RESISTANCE).toList();
    }

    /** Years of history behind the figures, rounded down. */
    public int yearsOfHistory() {
        return from == null || to == null ? 0 : (int) java.time.temporal.ChronoUnit.YEARS.between(from, to);
    }
}
