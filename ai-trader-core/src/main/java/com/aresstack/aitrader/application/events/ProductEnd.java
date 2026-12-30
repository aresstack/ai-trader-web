package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * The day on which a warrant, knock-out or certificate of the user ends, as a date of the calendar. No source of dates
 * lists it: it follows from the terms of the product, and it concerns nobody but the user. So it is made whenever the
 * calendar is read and never stored in it.
 */
public final class ProductEnd {
    /** Between the figures of a large company and those of a small one: the user's own money ends there. */
    private static final double SCORE = 118;

    private ProductEnd() {
    }

    /**
     * @param name   as the user sees the product in the depot or the watchlist
     * @param id     its ISIN, or the broker's identifier where no ISIN is known
     * @param day    the last day that counts for whoever holds it
     * @param own    how it became the user's
     * @param readAt when its terms were read
     */
    public static CalendarItem of(String name, String id, LocalDate day, OwnValue own, Instant readAt) {
        EventSubject product = Isin.valid(id) ? EventSubject.company("", id, name) : EventSubject.company(id, "", name);
        EventTiming timing = EventTiming.on(day, MarketPhase.UNKNOWN, MarketSession.BERLIN);
        EventSource source = EventSource.of("Bedingungen des Scheins", readAt);
        CalendarEntry entry = new CalendarEntry("end|" + product.display(), EventKind.EXPIRY, product, timing, EventStatus.CONFIRMED, source, "",
                List.of(source), "", "", EventDetails.NONE, timing, null, 0, readAt);
        return new CalendarItem(entry.id(), CalendarItem.Group.PRODUCT_END, GermanMoment.of(timing).orElseThrow(), name, CalendarItem.Size.MEDIUM, SCORE,
                own, List.of(entry), null, "");
    }
}
