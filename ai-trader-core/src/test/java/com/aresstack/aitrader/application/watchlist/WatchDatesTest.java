package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.aresstack.aitrader.application.watchlist.Watching.BERLIN;
import static com.aresstack.aitrader.application.watchlist.Watching.ENTRY;
import static com.aresstack.aitrader.application.watchlist.Watching.EVENING;
import static com.aresstack.aitrader.application.watchlist.Watching.ISIN;
import static com.aresstack.aitrader.application.watchlist.Watching.TODAY;
import static com.aresstack.aitrader.application.watchlist.Watching.d;
import static com.aresstack.aitrader.application.watchlist.Watching.price;
import static com.aresstack.aitrader.application.watchlist.Watching.texts;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WatchDatesTest {
    private final EventCalendar calendar = new EventCalendar(Clock.fixed(EVENING.toInstant(), BERLIN));
    private final WatchDates dates = new WatchDates(calendar, Runnable::run);

    private void record(EventKind kind, LocalDate day, MarketPhase phase, EventDetails details) {
        EventSource source = new EventSource("Test", "", EVENING.toInstant());
        calendar.record(List.of(new MarketEvent(kind, EventSubject.ofIsin(ISIN), EventTiming.us(day, phase), EventStatus.CONFIRMED, source, "", details)));
    }

    private List<WatchHint> hints(ZonedDateTime now) {
        return dates.hints(new Watched(ENTRY, null, null, null, List.of(), now));
    }

    @Test void aReportOfTonightIsSaidTheWayOnePlansAnEvening() {
        record(EventKind.EARNINGS_RELEASE, TODAY, MarketPhase.AFTER_CLOSE, new EventDetails.Earnings(d("1.20"), null, null, null, "USD"));
        dates.follow(List.of(ENTRY));
        WatchHint hint = hints(EVENING).getFirst();
        assertEquals("Zahlen heute Abend", hint.text());
        assertTrue(hint.attention());
        assertEquals("Quartalszahlen heute, 16. Dezember, nach Handelsschluss. Erwartet: 1,20 $ Gewinn je Aktie.", hint.detail());
        assertEquals("Zahlen morgen Abend", hints(EVENING.minusDays(1)).getFirst().text());
        assertEquals("Zahlen am Mittwoch", hints(EVENING.minusDays(3)).getFirst().text());
        assertEquals(List.of(), hints(EVENING.minusDays(9)), "far away it is a column, no hint");
    }

    @Test void beforeTheOpeningIsATimeOnTheUsersClock() {
        record(EventKind.EARNINGS_RELEASE, TODAY, MarketPhase.BEFORE_OPEN, EventDetails.NONE);
        dates.follow(List.of(ENTRY));
        assertEquals("Zahlen heute vor 15:30", hints(EVENING.withHour(9)).getFirst().text());
        assertEquals("Zahlen von heute", hints(EVENING).getFirst().text(), "after the opening they are out");
    }

    @Test void theNextSessionAnswersTheFiguresOfTheEvening() {
        record(EventKind.EARNINGS_RELEASE, TODAY.minusDays(1), MarketPhase.AFTER_CLOSE, new EventDetails.Earnings(d("1.20"), d("1.05"), null, null, "USD"));
        dates.follow(List.of(ENTRY));
        Watched value = new Watched(ENTRY, price("93", "101"), Watching.figures(TODAY.minusDays(1)), null, List.of(), EVENING);
        WatchHint hint = dates.hints(value).getFirst();
        assertEquals("Zahlen unter Erwartung", hint.text());
        assertEquals("Quartalszahlen gestern nach Handelsschluss: Gewinn je Aktie 1,05 $, erwartet waren 1,20 $.", hint.detail());
        assertEquals("fällt stark nach Zahlen", new PriceHints(dates, null, null, null).hints(value).getFirst().text(), "the move is told with its reason");
        Watched later = new Watched(ENTRY, price("93", "93", "93", "93", null, EVENING.plusDays(1).toInstant()), null, null, List.of(), EVENING.plusDays(1));
        assertEquals(List.of(), dates.hints(later), "the session after that is an ordinary one");
    }

    @Test void theFirstDayWithoutTheDividendExplainsALowerStart() {
        record(EventKind.EX_DIVIDEND, TODAY.plusDays(1), MarketPhase.UNKNOWN, new EventDetails.Dividend(d("0.52"), "USD"));
        dates.follow(List.of(ENTRY));
        assertEquals(List.of("morgen ohne Dividende"), texts(hints(EVENING)));
        WatchHint hint = hints(EVENING.plusDays(1)).getFirst();
        assertEquals("heute ohne Dividende", hint.text());
        assertEquals("Heute wird die Aktie zum ersten Mal ohne die Dividende von 0,52 $ gehandelt; um so viel beginnt sie tiefer.", hint.detail());
    }

    @Test void theNextDateIsKnownForSortingAndFollowsTheCalendar() {
        AtomicInteger told = new AtomicInteger();
        dates.onChange(told::incrementAndGet);
        dates.follow(List.of(ENTRY));
        assertTrue(dates.next(ENTRY, EVENING).isEmpty());
        int before = told.get();
        record(EventKind.EARNINGS_RELEASE, LocalDate.of(2027, 1, 28), MarketPhase.AFTER_CLOSE, EventDetails.NONE);
        assertTrue(told.get() > before, "a date learned later arrives without asking");
        NextDate next = dates.next(ENTRY, EVENING).orElseThrow();
        assertEquals("Zahlen 28.01.27", next.text());
        assertEquals("Quartalszahlen am 28. Januar, nach Handelsschluss (in 43 Tagen).", next.detail());
    }
}
