package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventCoverage;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The event calendar of the demo: the quarterly reports of the invented companies ({@link DemoReports}), their
 * dividends and general meetings, an economic calendar with invented figures ({@link DemoEconomy}) and the rarer dates
 * ({@link DemoRareDates}). The dates depend on nothing but the calendar, so a date seen once never moves.
 */
public final class DemoEventCalendar implements EventCalendarSource {
    public static final String NAME = "Demo";
    /** A company names the day of its report about this long ahead; until then it is expected only. */
    private static final int CONFIRMED_DAYS_AHEAD = 24;
    private static final int WEEKS_OF_A_YEAR = 52;

    private final Clock clock;

    public DemoEventCalendar(Clock clock) {
        this.clock = clock;
    }

    @Override public String name() {
        return NAME;
    }

    @Override public EventFeed load(EventQuery query) {
        Instant now = clock.instant();
        LocalDate today = LocalDate.now(clock.withZone(MarketSession.BERLIN));
        LocalDate from = later(query.from(), today.minusDays(400)), to = earlier(query.to(), today.plusDays(300));
        if (to.isBefore(from)) return new EventFeed(List.of(), List.of(), List.of());
        EventSource source = new EventSource(NAME, "", now);
        List<MarketEvent> events = new ArrayList<>();
        Set<EventKind> kinds = query.kinds();
        if (kinds.contains(EventKind.EARNINGS_RELEASE)) reports(events, from, to, today, now, source);
        if (kinds.contains(EventKind.EX_DIVIDEND) || kinds.contains(EventKind.DIVIDEND_PAYMENT) || kinds.contains(EventKind.GENERAL_MEETING)) {
            shareholders(events, kinds, from, to, source);
        }
        if (kinds.contains(EventKind.ECONOMIC_RELEASE)) events.addAll(DemoEconomy.between(from, to, now, source));
        DemoRareDates.between(from, to, source).stream().filter(event -> kinds.contains(event.kind())).forEach(events::add);
        // Expiry days come from the exchanges' calendars, also in the demo.
        Set<EventKind> covered = EnumSet.complementOf(EnumSet.of(EventKind.EXPIRY));
        covered.retainAll(kinds);
        List<EventCoverage> coverage = covered.isEmpty() ? List.of() : List.of(new EventCoverage(NAME, covered, from, to, now));
        return new EventFeed(events, coverage, List.of("Erfundene Termine und Zahlen der Demo."));
    }

    private static LocalDate later(LocalDate one, LocalDate two) {
        return one.isAfter(two) ? one : two;
    }

    private static LocalDate earlier(LocalDate one, LocalDate two) {
        return one.isBefore(two) ? one : two;
    }

    private static void reports(List<MarketEvent> events, LocalDate from, LocalDate to, LocalDate today, Instant now, EventSource source) {
        for (DemoReports.Report report : DemoReports.between(from, to)) {
            EventStatus status = report.day().isAfter(today.plusDays(CONFIRMED_DAYS_AHEAD)) ? EventStatus.ESTIMATED : EventStatus.CONFIRMED;
            events.add(MarketEvent.earnings(report.subject(), report.timing(), status, source).withDetails(report.knownAt(now)));
        }
    }

    // ── Dividends and general meetings ──────────────────────────

    /** American shares pay every quarter, those of Demo Xetra once a year on the day after the general meeting. */
    private static void shareholders(List<MarketEvent> events, Set<EventKind> kinds, LocalDate from, LocalDate to, EventSource source) {
        int index = 0;
        for (DemoUsCompanies.Share share : DemoUsCompanies.shares()) {
            int place = index++;
            if (share.yield() <= 0) continue;
            for (LocalDate day : exDays(place, from.minusDays(30), to)) {
                EventDetails.Dividend amount = new EventDetails.Dividend(share.dividend(day.getYear()).divide(BigDecimal.valueOf(4), 2, RoundingMode.HALF_EVEN), "USD");
                EventSubject company = subject(share.company());
                add(events, kinds, EventKind.EX_DIVIDEND, company, EventTiming.us(day, MarketPhase.UNKNOWN), amount, from, to, source);
                add(events, kinds, EventKind.DIVIDEND_PAYMENT, company, EventTiming.us(open(day.plusDays(18), VenueCalendars.newYork()), MarketPhase.UNKNOWN), amount, from, to, source);
            }
        }
        for (DemoCompanies.Company company : DemoCompanies.all()) {
            int place = DemoCompanies.all().indexOf(company);
            // Spread over the year; the first ones follow soon after the reference week.
            for (LocalDate monday = week(2 + place * 4, WEEKS_OF_A_YEAR, from.minusDays(30)); !monday.isAfter(to); monday = monday.plusWeeks(WEEKS_OF_A_YEAR)) {
                TradingCalendar xetra = VenueCalendars.of("ETR");
                LocalDate meeting = open(monday.plusDays(1 + place % 3), xetra);
                LocalDate day = open(meeting.plusDays(1), xetra);
                double price = company.open() == null ? 100 : Double.parseDouble(company.open());
                EventDetails.Dividend amount = new EventDetails.Dividend(BigDecimal.valueOf(price * (0.018 + 0.004 * (place % 4))).setScale(2, RoundingMode.HALF_EVEN), "EUR");
                EventSubject subject = subject(company);
                add(events, kinds, EventKind.GENERAL_MEETING, subject, EventTiming.on(meeting, MarketPhase.UNKNOWN, MarketSession.BERLIN), EventDetails.NONE, from, to, source);
                add(events, kinds, EventKind.EX_DIVIDEND, subject, EventTiming.on(day, MarketPhase.UNKNOWN, MarketSession.BERLIN), amount, from, to, source);
                add(events, kinds, EventKind.DIVIDEND_PAYMENT, subject, EventTiming.on(open(day.plusDays(2), xetra), MarketPhase.UNKNOWN, MarketSession.BERLIN), amount, from, to, source);
            }
        }
    }

    /**
     * The trading days on which an American share trades without the dividend of its quarter.
     *
     * @param place position of the share among {@link DemoUsCompanies#shares()}
     */
    static List<LocalDate> exDays(int place, LocalDate from, LocalDate to) {
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate monday = week(place * 5 + 3, DemoReports.WEEKS, from.minusDays(7)); !monday.isAfter(to); monday = monday.plusWeeks(DemoReports.WEEKS)) {
            LocalDate day = open(monday.plusDays(place % 5), VenueCalendars.newYork());
            if (!day.isBefore(from) && !day.isAfter(to)) days.add(day);
        }
        return days;
    }

    /** The first Monday on or after a day whose week has that place in a cycle of weeks. */
    static LocalDate week(int place, int cycle, LocalDate from) {
        long weeks = java.time.temporal.ChronoUnit.WEEKS.between(DemoReports.FIRST_WEEK, from);
        LocalDate monday = DemoReports.FIRST_WEEK.plusWeeks(weeks);
        return monday.plusWeeks(Math.floorMod(place - weeks, cycle));
    }

    private static LocalDate open(LocalDate day, TradingCalendar calendar) {
        while (!calendar.tradingDay(day)) day = day.plusDays(1);
        return day;
    }

    static EventSubject subject(DemoCompanies.Company company) {
        return DemoReports.subject(company, company.instrument().currency());
    }

    private static void add(List<MarketEvent> events, Set<EventKind> kinds, EventKind kind, EventSubject subject, EventTiming timing, EventDetails details,
                            LocalDate from, LocalDate to, EventSource source) {
        if (!kinds.contains(kind) || timing.date().isBefore(from) || timing.date().isAfter(to)) return;
        events.add(MarketEvent.of(kind, subject, timing, EventStatus.CONFIRMED, source).withDetails(details));
    }
}
