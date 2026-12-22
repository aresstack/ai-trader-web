package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;

import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * The course of the one demo share a pullback screener is meant to find: a rise over more than a
 * year, then nine weaker days and a clear loss on the last one, on heavy volume. Seen from any
 * "today" the pattern ends today, so the demo has a screener hit on every day it is started.
 */
public final class DemoPullback implements DemoMarket.DayShape {
    /** Demo Chemie AG. */
    public static final String INSTRUMENT_ID = "DEMO-C";
    private static final double PEAK = 1.6;
    private static final int SETBACK_DAYS = 10;
    private static final int RISE_DAYS = 300;

    @Override public double factor(LocalDate day, LocalDate today) {
        int back = tradingDaysBetween(day, today);
        if (back >= SETBACK_DAYS) {
            double progress = Math.max(0, 1 - (back - SETBACK_DAYS) / (double) RISE_DAYS);
            return 1 + (PEAK - 1) * progress * progress * progress;
        }
        double setback = PEAK * Math.pow(0.99, SETBACK_DAYS - Math.max(back, 1));
        return back == 0 ? setback * 0.96 : setback;
    }

    @Override public long volume(LocalDate day, LocalDate today) {
        return 3_000_000L + 50_000L * Math.floorMod(day.toEpochDay(), 11);
    }

    /** Trading days after {@code day} up to and including {@code today}; weekends do not count. */
    private static int tradingDaysBetween(LocalDate day, LocalDate today) {
        int count = 0;
        for (LocalDate next = day.plusDays(1); !next.isAfter(today); next = next.plusDays(1)) {
            if (next.getDayOfWeek() != DayOfWeek.SATURDAY && next.getDayOfWeek() != DayOfWeek.SUNDAY) count++;
        }
        return count;
    }
}
