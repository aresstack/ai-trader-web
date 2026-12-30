package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Whether a venue trades at a moment, and when that changes: the end of the running session or the next opening.
 * Venues whose hours nobody published here are {@link State#UNKNOWN}; whether they trade shows in the age of their prices.
 *
 * @param changes when an open venue closes or a closed one opens; empty when it is not known
 */
public record VenueSession(State state, Optional<Instant> changes) {
    public enum State { OPEN, CLOSED, UNKNOWN }

    public static final VenueSession UNKNOWN = new VenueSession(State.UNKNOWN, Optional.empty());
    private static final List<String> XETRA = List.of("XTR", "ETR", "XETR", "XETRA");

    public VenueSession {
        changes = changes == null ? Optional.empty() : changes;
    }

    /** @param instrument decides the hours of an index; may be null */
    public static VenueSession at(Instrument instrument, Listing listing, Instant now) {
        if (listing == null) return UNKNOWN;
        // The chart counts Xetra's closing auction as part of the day; whoever wants to buy needs the end of the running trading.
        if (xetra(listing)) return at(VenueCalendars.of("ETR"), now);
        VenueHours hours = VenueHours.of(instrument, listing);
        if (!hours.known()) return UNKNOWN;
        return hours.running(now) ? new VenueSession(State.OPEN, Optional.of(hours.endOf(hours.dateOf(now))))
                : new VenueSession(State.CLOSED, hours.nextOpening(now));
    }

    static boolean xetra(Listing listing) {
        return XETRA.contains(listing.exchangeId().strip().toUpperCase(Locale.ROOT)) || listing.venue().toLowerCase(Locale.ROOT).contains("xetra");
    }

    static VenueSession at(TradingCalendar calendar, Instant now) {
        ZonedDateTime local = now.atZone(calendar.zone());
        LocalDate day = local.toLocalDate();
        if (calendar.inSession(now)) return new VenueSession(State.OPEN, Optional.of(calendar.sessionEnd(day)));
        boolean later = calendar.tradingDay(day) && local.toLocalTime().isBefore(calendar.sessionOpen(day));
        LocalDate next = later ? day : calendar.plusTradingDays(day.plusDays(1), 0);
        return new VenueSession(State.CLOSED, Optional.of(next.atTime(calendar.sessionOpen(next)).atZone(calendar.zone()).toInstant()));
    }

    public boolean closed() {
        return state == State.CLOSED;
    }
}
