package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.application.events.EconomicTopics;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.OwnValue;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static demo.ui.fx.research.events.EventChoices.Layout.LIST;
import static demo.ui.fx.research.events.EventChoices.Layout.MONTH;
import static demo.ui.fx.research.events.EventChoices.Layout.WEEK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which days a window shows and what of them counts. Invented companies only. */
class EventPageTest {
    private static final LocalDate TUESDAY = LocalDate.of(2027, 1, 19), SATURDAY = LocalDate.of(2027, 1, 23);

    private static EventPage page(EventChoices.Layout layout, CalendarSelection selection, LocalDate today) {
        EventCalendar calendar = new EventCalendar(Clock.fixed(Instant.parse("2027-01-11T10:00:00Z"), ZoneId.of("Europe/Berlin")));
        calendar.record(List.of(
                CalendarBench.report("NORD", "Nordlicht Energy", 12, TUESDAY.plusDays(1), MarketPhase.AFTER_CLOSE, "1.20", null),
                CalendarBench.report("GROS", "Grossmann Optik", 900, TUESDAY.minusDays(1), MarketPhase.AFTER_CLOSE, "4.10", null),
                CalendarBench.report("KLEI", "Betrieb 1", 1, TUESDAY, MarketPhase.BEFORE_OPEN, "0.10", null),
                CalendarBench.economic("Inflation Rate YoY", "USA", TUESDAY.plusDays(2), LocalTime.of(8, 30), "2.7", "2.6", null),
                CalendarBench.report("WOCH", "Wochenend Werke", 30, SATURDAY, MarketPhase.UNKNOWN, null, null)));
        List<CalendarItem> items = new CalendarItems(EconomicTopics.standard(), List.of(new OwnValue("Nordlicht Energy", Set.of("NORD"), OwnValue.Relation.WATCHED, "Beobachtet", null)),
                Set.of()).of(calendar.all());
        EventPage.Span span = EventPage.span(layout, EventPage.start(layout, EventPage.opening(today)));
        return EventPage.of(layout, selection, today, span, items.stream().filter(item -> !item.day().isBefore(span.from()) && !item.day().isAfter(span.to())).toList());
    }

    private static List<String> names(List<CalendarItem> items) {
        return items.stream().map(CalendarItem::title).toList();
    }

    @Test void onAWeekendTheComingWeekIsOpened() {
        assertEquals(TUESDAY, EventPage.opening(TUESDAY));
        assertEquals(LocalDate.of(2027, 1, 25), EventPage.opening(SATURDAY));
        assertEquals(LocalDate.of(2027, 1, 25), EventPage.opening(SATURDAY.plusDays(1)));
        assertEquals("Nächste Woche zählt", EventDigest.heading(page(WEEK, CalendarSelection.ALL, SATURDAY.plusDays(1))));
        assertEquals("Diese Woche zählt", EventDigest.heading(page(WEEK, CalendarSelection.ALL, TUESDAY)));
    }

    @Test void aWeekendHasAPlaceOnlyWhenSomethingHappensOnIt() {
        assertEquals(6, page(WEEK, CalendarSelection.REPORTS, TUESDAY).days().size());
        assertEquals(5, page(WEEK, CalendarSelection.ECONOMY, TUESDAY).days().size());
    }

    @Test void theHeadOfADayNamesTheOtherExchangesThatStayClosedWhateverIsChosen() {
        EventCalendar calendar = new EventCalendar(Clock.fixed(Instant.parse("2027-01-11T10:00:00Z"), ZoneId.of("Europe/Berlin")));
        LocalDate monday = LocalDate.of(2027, 1, 18), tuesday = monday.plusDays(1);
        calendar.record(List.of(CalendarBench.closed("Japan", monday, "Testfeiertag"), CalendarBench.closed("Schweiz", tuesday, ""), CalendarBench.closed("Japan", tuesday, "")));
        List<CalendarItem> items = new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(calendar.all());
        EventPage page = EventPage.of(WEEK, CalendarSelection.REPORTS, tuesday, EventPage.span(WEEK, monday), items);

        assertEquals(List.of("Tokio"), page.days().get(0).abroad());
        assertEquals("Martin-Luther-King-Tag\nGeschlossen: Tokio", WeekBoard.closed(page.days().get(0)));
        assertEquals("Geschlossen: Tokio, Zürich", WeekBoard.closed(page.days().get(1)));
        assertEquals("", WeekBoard.closed(page.days().get(2)));
        assertTrue(page.chosen().isEmpty());
    }

    @Test void thePeriodIsToldInWords() {
        assertEquals("18. – 22. Januar", EventPage.text(WEEK, EventPage.span(WEEK, LocalDate.of(2027, 1, 18)), TUESDAY));
        assertEquals("28. Dezember – 1. Januar", EventPage.text(WEEK, EventPage.span(WEEK, LocalDate.of(2026, 12, 28)), LocalDate.of(2026, 12, 29)));
        assertEquals("Januar 2027", EventPage.text(MONTH, EventPage.span(MONTH, LocalDate.of(2027, 1, 1)), TUESDAY));
        EventPage.Span list = EventPage.span(LIST, EventPage.start(LIST, TUESDAY));
        assertEquals(LocalDate.of(2027, 2, 21), list.to(), "five weeks ahead");
    }

    @Test void theDigestTellsOwnValuesFromWhatCountsForEverybody() {
        EventPage week = page(WEEK, CalendarSelection.ALL, TUESDAY);
        assertEquals(List.of("Nordlicht Energy"), names(EventDigest.own(week)));
        assertEquals(List.of("Grossmann Optik", "US-Inflation"), names(EventDigest.others(week)), "small reports are left out, what has just been is not");
        EventPage list = page(LIST, CalendarSelection.ALL, TUESDAY);
        assertEquals(List.of("US-Inflation"), names(EventDigest.others(list)), "in a longer span only what is still ahead counts");
        assertTrue(EventDigest.heading(list).startsWith("In den nächsten Wochen"));

        MarketScope usa = MarketScope.ALL.withPlace(MarketScope.Place.country("US", "USA"));
        List<CalendarItem> reports = week.all().stream().filter(CalendarSelection.REPORTS::shows).toList();
        EventPage narrowed = EventPage.of(WEEK, CalendarSelection.REPORTS, TUESDAY, new EventPage.Span(week.from(), week.to()), usa, reports, week.all());
        assertEquals(List.of("Nordlicht Energy"), names(EventDigest.own(narrowed)));
        assertEquals(List.of("Grossmann Optik", "Betrieb 1", "Wochenend Werke"), names(EventDigest.others(narrowed)), "of one country the small ones count as well");
    }

    @ParameterizedTest @CsvSource(delimiter = '|', textBlock = """
            MINE      | In dieser Woche hat keiner deiner Werte einen Termin.                         | Wichtiges zeigen
            IMPORTANT | In dieser Woche ist kein wichtiger Termin bekannt.                            | ''
            REPORTS   | In dieser Woche sind keine Quartalszahlen bekannt.                            | ''
            ECONOMY   | In dieser Woche ist kein Termin von Notenbank oder Konjunktur bekannt.        | ''
            DIVIDENDS | In dieser Woche ist keine Dividende bekannt.                                  | ''
            COMPANY   | In dieser Woche ist kein weiterer Firmentermin bekannt.                       | ''
            EXPIRY    | In dieser Woche ist kein Verfallstag bekannt.                                 | ''
            ALL       | In dieser Woche ist kein Termin bekannt.                                      | ''
            """)
    void aWeekWithoutADateSaysWhatIsMissing(CalendarSelection selection, String sentence, String button) {
        assertEquals(new EmptyPage(sentence, EmptyPage.Step.values()[button.isEmpty() ? 0 : 2]), EmptyPage.of(empty(WEEK, selection, MarketScope.ALL, List.of()), null));
        assertEquals(button, EmptyPage.of(empty(WEEK, selection, MarketScope.ALL, List.of()), null).step().label());
    }

    @Test void whatIsMissingIsToldWithTheCountryAndTheWayOn() {
        MarketScope japan = MarketScope.ALL.withPlace(MarketScope.Place.country("JP", "Japan")), chips = japan.withBranch(MarketScope.Branch.of(Sector.TECHNOLOGY, "Halbleiter"));
        assertEquals(new EmptyPage("In diesem Monat sind aus Japan keine Quartalszahlen bekannt.", EmptyPage.Step.UNFILTERED),
                EmptyPage.of(empty(MONTH, CalendarSelection.REPORTS, japan, List.of()), null));
        assertEquals(new EmptyPage("In diesen Wochen hat keiner deiner Werte aus Japan und der Branche Halbleiter einen Termin.", EmptyPage.Step.IMPORTANT),
                EmptyPage.of(empty(LIST, CalendarSelection.MINE, chips, List.of()), null));

        List<CalendarItem> known = page(WEEK, CalendarSelection.ALL, TUESDAY).all();
        assertEquals(new EmptyPage("In dieser Woche ist aus Japan kein wichtiger Termin bekannt, nur ein kleinerer.", EmptyPage.Step.ALL),
                EmptyPage.of(empty(WEEK, CalendarSelection.IMPORTANT, japan, known.subList(0, 1)), known.getLast()));
        assertEquals("In dieser Woche ist kein wichtiger Termin bekannt, nur 2 kleinere.", EmptyPage.of(empty(WEEK, CalendarSelection.IMPORTANT, MarketScope.ALL, known.subList(0, 2)), null).sentence());

        CalendarItem inflation = known.stream().filter(item -> item.title().equals("US-Inflation")).findFirst().orElseThrow();
        assertEquals(new EmptyPage("In dieser Woche ist kein Termin von Notenbank oder Konjunktur bekannt. Als Nächstes: US-Inflation am Donnerstag, 21. Januar.", EmptyPage.Step.THERE),
                EmptyPage.of(empty(WEEK, CalendarSelection.ECONOMY, MarketScope.ALL, List.of()), inflation));
    }

    private static EventPage empty(EventChoices.Layout layout, CalendarSelection selection, MarketScope scope, List<CalendarItem> within) {
        EventPage.Span span = EventPage.span(layout, EventPage.start(layout, TUESDAY));
        return new EventPage(layout, selection, TUESDAY, span.from(), span.to(), List.of(), List.of(), scope, within, within);
    }
}
