package com.aresstack.aitrader.application.ideas;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

/**
 * When a trading day of a home market begins and when its closing price stands. Used to tell a finished day
 * from the running one: a signal rests on finished days only, and an idea is followed from the first day that
 * began after it was written down.
 */
public record MarketHours(ZoneId zone, LocalTime open, LocalTime close) {
    public static final MarketHours NEW_YORK = new MarketHours(ZoneId.of("America/New_York"), LocalTime.of(9, 30), LocalTime.of(16, 0));
    public static final MarketHours XETRA = new MarketHours(ZoneId.of("Europe/Berlin"), LocalTime.of(9, 0), LocalTime.of(17, 30));
    /** The closing auction and the source need a moment until the day's last price stands. */
    private static final Duration SETTLED = Duration.ofMinutes(20);

    /** Hours of a home market by its id; everything that is not American keeps the hours of Xetra. */
    public static MarketHours of(String marketId) {
        return "us".equalsIgnoreCase(marketId) ? NEW_YORK : XETRA;
    }

    public Instant opens(LocalDate session) {
        return session.atTime(open).atZone(zone).toInstant();
    }

    public Instant closes(LocalDate session) {
        return session.atTime(close).atZone(zone).toInstant();
    }

    /** Whether the closing price of that day is final at this moment. */
    public boolean finished(LocalDate session, Instant now) {
        return !closes(session).plus(SETTLED).isAfter(now);
    }

    /** Whether that whole trading day still lay ahead at this moment. */
    public boolean ahead(LocalDate session, Instant now) {
        return opens(session).isAfter(now);
    }
}
