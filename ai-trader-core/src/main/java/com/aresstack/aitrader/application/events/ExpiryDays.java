package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The days on which options and futures expire at the exchanges: the third Friday of every month, a trading
 * day earlier when the exchange is closed then. In March, June, September and December futures on indexes end
 * with them, the "large" expiry day. This needs no provider, only the exchanges' own calendars.
 */
public final class ExpiryDays implements EventCalendarSource {
    public static final String NAME = "Verfallskalender";
    static final String LARGE = "Großer Verfallstag";
    static final String SMALL = "Verfallstag";

    private final TradingCalendar newYork;
    private final TradingCalendar frankfurt;
    private final Clock clock;

    public ExpiryDays(TradingCalendar newYork, TradingCalendar frankfurt, Clock clock) {
        this.newYork = newYork;
        this.frankfurt = frankfurt;
        this.clock = clock;
    }

    @Override public String name() {
        return NAME;
    }

    @Override public EventFeed load(EventQuery query) {
        if (!query.kinds().contains(EventKind.EXPIRY)) return new EventFeed(List.of(), List.of(), List.of(), true, false);
        Instant now = clock.instant();
        EventSource source = new EventSource(NAME, "", now);
        List<MarketEvent> events = new ArrayList<>();
        for (YearMonth month = YearMonth.from(query.from()); !month.isAfter(YearMonth.from(query.to())); month = month.plusMonths(1)) {
            LocalDate america = day(month, newYork);
            LocalDate germany = day(month, frankfurt);
            if (america.equals(germany)) add(events, query, month, america, "USA und Deutschland", source);
            else {
                add(events, query, month, america, EventCountries.USA, source);
                add(events, query, month, germany, EventCountries.GERMANY, source);
            }
        }
        return new EventFeed(events, List.of(new EventCoverage(NAME, Set.of(EventKind.EXPIRY), query.from(), query.to(), now)), List.of(), true, false);
    }

    private static void add(List<MarketEvent> events, EventQuery query, YearMonth month, LocalDate day, String country, EventSource source) {
        if (day.isBefore(query.from()) || day.isAfter(query.to())) return;
        String title = month.getMonthValue() % 3 == 0 ? LARGE : SMALL;
        events.add(new MarketEvent(EventKind.EXPIRY, EventSubject.country(country), EventTiming.on(day, MarketPhase.UNKNOWN, GermanMoment.ZONE),
                EventStatus.CONFIRMED, source, "", new EventDetails.Economic(title, null, null, null)));
    }

    /** The expiry day of a month at an exchange. */
    static LocalDate day(YearMonth month, TradingCalendar calendar) {
        LocalDate day = month.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.FRIDAY));
        while (!calendar.tradingDay(day)) day = day.minusDays(1);
        return day;
    }
}
