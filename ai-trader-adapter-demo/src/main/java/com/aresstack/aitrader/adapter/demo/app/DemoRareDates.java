package com.aresstack.aitrader.adapter.demo.app;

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

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The rarer dates of the demo: splits, new shares and first days at an exchange, all of them invented, and the days on
 * which large exchanges abroad stay closed while New York or Frankfurt may trade. Those follow the exchanges' own rules.
 */
final class DemoRareDates {
    private static final int WEEKS_OF_A_YEAR = 52;

    /**
     * What a company does with its shares, once a year.
     *
     * @param week    place in the year, counted from the reference week of the demo
     * @param weekday days after Monday
     * @param who     ticker of a demo company, or the name of one that has no share yet
     * @param words   what a source would call it; empty when the kind says it all
     */
    private record Step(int week, int weekday, EventKind kind, String who, String words) {
    }

    private static final List<Step> STEPS = List.of(
            new Step(0, 1, EventKind.STOCK_SPLIT, "STLK", "Aktiensplit 5:1"),
            new Step(0, 2, EventKind.LISTING, "Quorilla Robotics", ""),
            new Step(1, 2, EventKind.CAPITAL_MEASURE, "DMC", "Kapitalerhöhung mit Bezugsrecht"),
            new Step(2, 3, EventKind.LISTING, "Demo Windkraft AG", ""),
            new Step(4, 0, EventKind.STOCK_SPLIT, "NBSC", "Aktienzusammenlegung 1:10"),
            new Step(9, 1, EventKind.STOCK_SPLIT, "CYGR", "Aktiensplit 3:1"),
            new Step(14, 2, EventKind.CAPITAL_MEASURE, "MLWK", "Abspaltung eines Unternehmensteils"),
            new Step(19, 3, EventKind.LISTING, "Lumenfeld Medical", ""),
            new Step(24, 1, EventKind.CAPITAL_MEASURE, "DME", "Kapitalerhöhung"),
            new Step(31, 2, EventKind.STOCK_SPLIT, "EVTH", "Aktiensplit 2:1"),
            new Step(38, 3, EventKind.LISTING, "Tessaluna Foods", ""),
            new Step(45, 1, EventKind.CAPITAL_MEASURE, "DMJ", "Ausgabe von Gratisaktien 1:10"));

    private DemoRareDates() {
    }

    static List<MarketEvent> between(LocalDate from, LocalDate to, EventSource source) {
        List<MarketEvent> events = new ArrayList<>();
        for (Step step : STEPS) {
            for (LocalDate monday = DemoEventCalendar.week(step.week(), WEEKS_OF_A_YEAR, from.minusDays(7)); !monday.isAfter(to); monday = monday.plusWeeks(WEEKS_OF_A_YEAR)) {
                MarketEvent event = event(step, monday, source);
                if (!event.timing().date().isBefore(from) && !event.timing().date().isAfter(to)) events.add(event);
            }
        }
        for (int year = from.getYear(); year <= to.getYear(); year++) {
            for (Closed closed : closed(year)) {
                if (closed.day().isBefore(from) || closed.day().isAfter(to) || closed.day().getDayOfWeek().getValue() >= DayOfWeek.SATURDAY.getValue()) continue;
                events.add(MarketEvent.of(EventKind.EXCHANGE_HOLIDAY, EventSubject.country(closed.country()),
                                EventTiming.on(closed.day(), MarketPhase.UNKNOWN, MarketSession.BERLIN).withRawText(closed.name()), EventStatus.CONFIRMED, source)
                        .withDetails(new EventDetails.Economic(EventKind.EXCHANGE_HOLIDAY.label(), null, null, null)));
            }
        }
        return events;
    }

    private static MarketEvent event(Step step, LocalDate monday, EventSource source) {
        Optional<DemoCompanies.Company> company = DemoCompanies.everywhere().stream().filter(share -> share.instrument().symbol().equals(step.who())).findFirst();
        TradingCalendar exchange = company.isPresent() && company.get().instrument().currency().equals("EUR") ? VenueCalendars.of("ETR") : VenueCalendars.newYork();
        LocalDate day = monday.plusDays(step.weekday());
        while (!exchange.tradingDay(day)) day = day.plusDays(1);
        EventTiming timing = EventTiming.on(day, MarketPhase.UNKNOWN, MarketSession.BERLIN);
        return MarketEvent.of(step.kind(), company.map(DemoEventCalendar::subject).orElseGet(() -> EventSubject.company("", "", step.who())),
                step.words().isEmpty() ? timing : timing.withRawText(step.words()), EventStatus.CONFIRMED, source);
    }

    // ── Closed exchanges ────────────────────────────────────────

    private record Closed(LocalDate day, String country, String name) {
    }

    /** The fixed days of London, Tokyo and Zurich, and the first of January of Paris; a day may fall on a weekend. */
    private static List<Closed> closed(int year) {
        LocalDate newYear = LocalDate.of(year, Month.JANUARY, 1), boxing = LocalDate.of(year, Month.DECEMBER, 26);
        LocalDate may = LocalDate.of(year, Month.MAY, 1), august = LocalDate.of(year, Month.AUGUST, 1);
        // In Great Britain a holiday on a weekend is made up for on the next working day, two of them on two.
        LocalDate boxingDay = switch (boxing.getDayOfWeek()) {
            case SATURDAY, SUNDAY -> boxing.plusDays(2);
            default -> boxing;
        };
        return List.of(
                new Closed(newYear.getDayOfWeek().getValue() < DayOfWeek.SATURDAY.getValue() ? newYear : newYear.with(TemporalAdjusters.next(DayOfWeek.MONDAY)), "Großbritannien", "Neujahr"),
                new Closed(may.with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY)), "Großbritannien", "Maifeiertag"),
                new Closed(may.with(TemporalAdjusters.lastInMonth(DayOfWeek.MONDAY)), "Großbritannien", "Frühlingsfeiertag"),
                new Closed(august.with(TemporalAdjusters.lastInMonth(DayOfWeek.MONDAY)), "Großbritannien", "Sommerfeiertag"),
                new Closed(boxingDay, "Großbritannien", "Boxing Day"),
                new Closed(newYear, "Japan", "Neujahr"), new Closed(newYear.plusDays(1), "Japan", "Neujahr"), new Closed(newYear.plusDays(2), "Japan", "Neujahr"),
                new Closed(LocalDate.of(year, Month.DECEMBER, 31), "Japan", "Silvester"),
                new Closed(newYear, "Schweiz", "Neujahr"), new Closed(newYear.plusDays(1), "Schweiz", "Berchtoldstag"), new Closed(august, "Schweiz", "Nationalfeiertag"),
                new Closed(newYear, "Frankreich", "Neujahr"));
    }
}
