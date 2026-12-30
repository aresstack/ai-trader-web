package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

/**
 * The trading days of a home market, with its holidays and shortened days. They tell a finished day from the
 * running one: a signal rests on finished days only, and an idea is followed from the first day that began after
 * it was written down.
 */
public final class MarketDays {
    /** The closing auction and delayed prices need a while until the day's last price stands. */
    private static final Duration SETTLED = Duration.ofMinutes(30);

    private MarketDays() {
    }

    /** The calendar of a home market by its id; everything that is not American keeps the days of Xetra. */
    public static TradingCalendar of(String marketId) {
        return "us".equalsIgnoreCase(marketId) ? VenueCalendars.newYork() : VenueCalendars.of("ETR");
    }

    /** The day it is at that market. */
    public static LocalDate today(String marketId, Instant now) {
        return of(marketId).dayOf(now);
    }

    /** Whether the closing price of that day is final at this moment. */
    public static boolean finished(String marketId, LocalDate session, Instant now) {
        return !of(marketId).sessionEnd(session).plus(SETTLED).isAfter(now);
    }

    /** Whether that whole trading day still lay ahead at this moment. */
    public static boolean ahead(String marketId, LocalDate session, Instant now) {
        TradingCalendar calendar = of(marketId);
        return session.atTime(calendar.sessionOpen(session)).atZone(calendar.zone()).toInstant().isAfter(now);
    }

    /** That many trading days later. */
    public static LocalDate plus(String marketId, LocalDate day, int sessions) {
        TradingCalendar calendar = of(marketId);
        LocalDate end = day;
        for (int left = sessions; left > 0; ) {
            end = end.plusDays(1);
            if (calendar.tradingDay(end)) left--;
        }
        return end;
    }

    /** Trading days after one day up to and including another; zero when the second is not later. */
    public static int between(String marketId, LocalDate from, LocalDate to) {
        return of(marketId).tradingDaysBetween(from, to);
    }
}
