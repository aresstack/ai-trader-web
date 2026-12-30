package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.domain.TimeAndSalesWindow;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * What has just been traded at a venue, as the line above the list says it: over the shortest period that holds enough trades
 * to mean something, who was in a hurry, and whether it is remarkably more than before on the same day.
 *
 * @param from    when the period began, or the first trade of the day it is about
 * @param whole   false when the list begins only with that first trade and older ones of the period are missing
 * @param last    the newest trade in it
 * @param pieces  all pieces together
 * @param value   what they cost, in the currency of the venue
 * @param buyers  the share of the pieces bought in a hurry among those whose side is known, 0 to 1; empty where none is
 * @param pace    how many times as much as before on the same day, per minute; 1 while there is nothing to compare with
 */
public record TradeFlow(Span span, Instant from, boolean whole, Instant last, int trades, BigDecimal pieces, BigDecimal value, OptionalDouble buyers, double pace) {
    /** How far a sum reaches back. */
    public enum Span {
        FIVE_MINUTES(5), QUARTER(15), HOUR(60),
        /** The day so far, or what the list holds of it; a day that is over is always told as a whole. */
        DAY(0);

        private final int minutes;

        Span(int minutes) {
            this.minutes = minutes;
        }

        public int minutes() {
            return minutes;
        }
    }

    /** Trades that make a period worth a sum, and those that let the one shown before stay. */
    private static final int ENOUGH = 8, STILL = 4;
    /** From how many trades and minutes before a period on its pace can be told. */
    private static final int COMPARED = 20, COMPARED_MINUTES = 60;

    /**
     * @param open   whether the venue trades at this moment
     * @param zone   the one whose day is the trading day
     * @param window the time the list covers; a period is never longer
     * @param before the period shown until now, which stays while it still fits; may be null
     */
    public static Optional<TradeFlow> of(TimeAndSalesView view, TimeAndSalesWindow window, Instant now, boolean open, ZoneId zone, Span before) {
        List<TimeAndSalesView.Row> rows = view.rows();
        if (rows.isEmpty() || rows.getFirst().size() == null) return Optional.empty();
        LocalDate day = LocalDate.ofInstant(rows.getFirst().time(), zone);
        List<TimeAndSalesView.Row> today = rows.stream().takeWhile(row -> LocalDate.ofInstant(row.time(), zone).equals(day)).toList();
        boolean running = open && day.equals(LocalDate.ofInstant(now, zone));
        int listed = window == TimeAndSalesWindow.TEN_MINUTES ? 10 : window == TimeAndSalesWindow.SIXTY_MINUTES ? 60 : Integer.MAX_VALUE;
        // Of the time before the first trade of a list that is cut off nothing is known.
        Instant first = today.getLast().time();
        boolean whole = !view.cutOff() || today.size() < rows.size();
        if (running) {
            for (Span span : Span.values()) {
                Instant from = now.minus(Duration.ofMinutes(span.minutes));
                if (span == Span.DAY || span.minutes >= listed || !whole && from.isBefore(first)) break;
                List<TimeAndSalesView.Row> within = since(today, from);
                if (within.size() >= (span == before ? STILL : ENOUGH)) return Optional.of(sum(span, from, true, within, today));
            }
        }
        return Optional.of(sum(Span.DAY, whole && listed < Integer.MAX_VALUE ? view.since() : first, whole, today, today));
    }

    private static List<TimeAndSalesView.Row> since(List<TimeAndSalesView.Row> rows, Instant from) {
        return rows.stream().takeWhile(row -> !row.time().isBefore(from)).toList();
    }

    private static TradeFlow sum(Span span, Instant from, boolean whole, List<TimeAndSalesView.Row> rows, List<TimeAndSalesView.Row> day) {
        BigDecimal pieces = BigDecimal.ZERO, value = BigDecimal.ZERO, bought = BigDecimal.ZERO, sold = BigDecimal.ZERO;
        for (TimeAndSalesView.Row row : rows) {
            pieces = pieces.add(row.size());
            value = value.add(row.value());
            if (row.side() == TradeSide.BUYER) bought = bought.add(row.size());
            if (row.side() == TradeSide.SELLER) sold = sold.add(row.size());
        }
        double told = bought.add(sold).doubleValue();
        return new TradeFlow(span, from, whole, rows.getFirst().time(), rows.size(), pieces, value,
                told > 0 ? OptionalDouble.of(bought.doubleValue() / told) : OptionalDouble.empty(), pace(span, from, pieces, day.subList(rows.size(), day.size())));
    }

    private static double pace(Span span, Instant from, BigDecimal pieces, List<TimeAndSalesView.Row> earlier) {
        if (span == Span.DAY || earlier.size() < COMPARED) return 1;
        double minutes = Duration.between(earlier.getLast().time(), from).toSeconds() / 60.0;
        double usual = earlier.stream().map(TimeAndSalesView.Row::size).reduce(BigDecimal.ZERO, BigDecimal::add).doubleValue() / minutes;
        return minutes < COMPARED_MINUTES || usual <= 0 ? 1 : pieces.doubleValue() / span.minutes / usual;
    }
}
