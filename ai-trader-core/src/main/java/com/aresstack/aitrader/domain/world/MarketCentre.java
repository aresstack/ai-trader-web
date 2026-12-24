package com.aresstack.aitrader.domain.world;

import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.Objects;

/**
 * A trading place on the globe: where it lies and when its main exchange trades.
 *
 * @param countryCode ISO 3166 alpha-2 code of the country it lies in
 * @param breakStart  start of a midday break in local time; null when the exchange trades through
 * @param breakEnd    end of that break; null exactly when {@code breakStart} is
 */
public record MarketCentre(String id, String city, String exchange, String countryCode, MarketRegion region,
                           GeoPoint location, TradingCalendar calendar, LocalTime breakStart, LocalTime breakEnd) {
    public MarketCentre {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(city, "city");
        Objects.requireNonNull(exchange, "exchange");
        Objects.requireNonNull(countryCode, "countryCode");
        Objects.requireNonNull(region, "region");
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(calendar, "calendar");
        if ((breakStart == null) != (breakEnd == null)) throw new IllegalArgumentException("break needs start and end");
        if (breakStart != null && !breakStart.isBefore(breakEnd)) throw new IllegalArgumentException("break ends before it starts");
    }

    /** Whether the exchange trades, pauses at midday or is closed. */
    public enum Phase { OPEN, BREAK, CLOSED }

    /**
     * The state at one moment.
     *
     * @param nextChange when the phase changes next: the close or the break while open, the end
     *                   of the break, or the next opening while closed
     */
    public record Session(Phase phase, Instant nextChange) {
        public boolean open() {
            return phase == Phase.OPEN;
        }
    }

    public Session sessionAt(Instant instant) {
        ZonedDateTime local = instant.atZone(calendar.zone());
        LocalDate day = local.toLocalDate();
        LocalTime time = local.toLocalTime();
        if (calendar.tradingDay(day)) {
            LocalTime open = calendar.sessionOpen(day);
            LocalTime close = calendar.sessionClose(day);
            if (time.isBefore(open)) return new Session(Phase.CLOSED, at(day, open));
            if (time.isBefore(close)) {
                if (breakStart != null && !time.isBefore(breakStart) && time.isBefore(breakEnd)) {
                    return new Session(Phase.BREAK, at(day, breakEnd));
                }
                boolean breakAhead = breakStart != null && time.isBefore(breakStart);
                return new Session(Phase.OPEN, at(day, breakAhead ? breakStart : close));
            }
        }
        LocalDate next = calendar.plusTradingDays(day.plusDays(1), 0);
        return new Session(Phase.CLOSED, at(next, calendar.sessionOpen(next)));
    }

    /** The wall-clock time at the trading place. */
    public LocalTime localTime(Instant instant) {
        return instant.atZone(calendar.zone()).toLocalTime();
    }

    private Instant at(LocalDate day, LocalTime time) {
        return day.atTime(time).atZone(calendar.zone()).toInstant();
    }
}
