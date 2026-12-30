package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.application.events.EconomicTopics;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.OwnValue;
import com.aresstack.aitrader.domain.events.MarketPhase;
import org.junit.jupiter.api.Test;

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
    }
}
