package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.chart.ChartEvents.Event;
import com.aresstack.aitrader.application.chart.ChartEvents.Kind;
import com.aresstack.aitrader.application.chart.ChartEvents.Shown;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where a mark stands: at the first candle that could answer what happened. Everything here is made up. */
class EventPlacesTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final LocalDate TUESDAY = LocalDate.of(2026, 12, 1);
    private static final VenueHours WALL_STREET = VenueHours.of(null, VenueHoursTest.listing("NYS", "NYSE"));

    private static Instant at(LocalDate day, String time) {
        return day.atTime(LocalTime.parse(time)).atZone(NEW_YORK).toInstant();
    }

    /** One candle per minute of a session, the price falling by a cent each. */
    private static List<Candle> session(LocalDate day, String from, String to, double price) {
        List<Candle> candles = new ArrayList<>();
        Instant end = at(day, to);
        for (Instant time = at(day, from); time.isBefore(end); time = time.plus(1, ChronoUnit.MINUTES)) {
            candles.add(candle(time, price - candles.size() * 0.01, price - (candles.size() + 1) * 0.01));
        }
        return candles;
    }

    private static Candle candle(Instant time, double open, double close) {
        return new Candle(time, BigDecimal.valueOf(open), BigDecimal.valueOf(Math.max(open, close)), BigDecimal.valueOf(Math.min(open, close)),
                BigDecimal.valueOf(close), 100);
    }

    private static List<Candle> days(double... closes) {
        List<Candle> candles = new ArrayList<>();
        LocalDate day = TUESDAY;
        double before = closes[0];
        for (double close : closes) {
            while (day.getDayOfWeek().getValue() > 5) day = day.plusDays(1);
            candles.add(candle(day.atStartOfDay(BERLIN).toInstant(), before, close));
            before = close;
            day = day.plusDays(1);
        }
        return candles;
    }

    private static Shown event(String id, Kind kind, Instant at, boolean strong) {
        ChartEvents.Source source = new ChartEvents.Source() {
            @Override public Set<Kind> kinds() { return Set.of(kind); }
            @Override public List<Event> events(ChartEvents.Query query) { return List.of(); }
        };
        return new Shown(source, new Event(id, kind, "", at, "", id, "", strong, ""));
    }

    @Test void standsAtTheCandleDuringWhichItBecameKnown() {
        List<Candle> candles = session(TUESDAY, "09:30", "16:00", 100);
        EventPlaces places = EventPlaces.of(candles, AggregationPeriod.ONE_MINUTE, WALL_STREET, BERLIN);
        Instant now = at(TUESDAY, "20:00");

        assertEquals(0, places.candleOf(at(TUESDAY, "09:30"), now));
        assertEquals(60, places.candleOf(at(TUESDAY, "10:30").plusSeconds(59), now));
        assertEquals(61, places.candleOf(at(TUESDAY, "10:31"), now));
        // Nobody has answered it yet: it waits at the last price.
        assertEquals(candles.size() - 1, places.candleOf(at(TUESDAY, "18:00"), now));
        assertEquals(-1, places.candleOf(at(TUESDAY, "18:00"), at(TUESDAY, "17:59")), "what has not happened has no mark");
    }

    @Test void whatCameAfterTheCloseStandsAtTheBeginningOfTheNextDay() {
        LocalDate wednesday = TUESDAY.plusDays(1);
        Instant now = at(wednesday, "20:00");
        EventPlaces one = EventPlaces.of(session(wednesday, "09:30", "16:00", 100), AggregationPeriod.ONE_MINUTE, WALL_STREET, BERLIN);

        assertEquals(0, one.candleOf(at(TUESDAY, "16:05"), now), "the evening before belongs to the first price of the day");
        assertEquals(-1, one.candleOf(at(TUESDAY, "15:55"), now), "that was answered the day before, which this chart does not show");

        List<Candle> both = new ArrayList<>(session(TUESDAY, "09:30", "16:00", 100));
        int evening = both.size();
        both.addAll(session(wednesday, "09:30", "16:00", 90));
        EventPlaces two = EventPlaces.of(both, AggregationPeriod.ONE_MINUTE, WALL_STREET, BERLIN);
        assertEquals(evening, two.candleOf(at(TUESDAY, "16:05"), now));
        EventPlaces.Answer answer = two.answer(at(TUESDAY, "16:05"), null, now).orElseThrow();
        assertTrue(answer.percent() < -6 && answer.percent() > -7.5, answer.text());
        assertTrue(answer.far(), answer.text());
        assertTrue(answer.text().contains("in der ersten halben Stunde des nächsten Handelstags, weit mehr als üblich"), answer.text());
        EventPlaces.Answer noon = two.answer(at(TUESDAY, "12:00"), null, now).orElseThrow();
        assertTrue(noon.text().endsWith(" % in der halben Stunde danach"), noon.text());
    }

    @Test void anOwnPurchaseTellsWhatHasBecomeOfThePriceSince() {
        List<Candle> candles = days(100, 80, 90, 88);
        EventPlaces places = EventPlaces.of(candles, AggregationPeriod.ONE_DAY, WALL_STREET, BERLIN);
        Instant now = at(LocalDate.of(2026, 12, 4), "20:00");

        assertEquals("+10 % seitdem", places.since(at(LocalDate.of(2026, 12, 2), "11:00"), now).orElseThrow().text());
        assertEquals("−12 % seitdem", places.since(at(TUESDAY, "11:00"), now).orElseThrow().text());
        assertTrue(places.since(at(LocalDate.of(2026, 12, 4), "11:00"), now).isEmpty(), "nothing has happened since");
        assertTrue(places.since(at(LocalDate.of(2026, 11, 20), "11:00"), now).isEmpty(), "before the chart begins");
    }

    @Test void weekendAndMondayGoTogether() {
        LocalDate friday = LocalDate.of(2026, 12, 4);
        LocalDate monday = LocalDate.of(2026, 12, 7);
        EventPlaces places = EventPlaces.of(session(monday, "09:30", "11:00", 100), AggregationPeriod.ONE_MINUTE, WALL_STREET, BERLIN);

        assertEquals(0, places.candleOf(at(friday, "19:00"), at(monday, "12:00")));
        assertEquals(0, places.candleOf(at(friday.plusDays(1), "12:00"), at(monday, "12:00")));
        assertEquals(-1, places.candleOf(at(friday, "12:00"), at(monday, "12:00")));
    }

    @Test void aDayCandleAnswersUntilItsClose() {
        // Tuesday to Friday, then Monday.
        List<Candle> candles = days(100, 101, 100, 95, 95.5);
        EventPlaces places = EventPlaces.of(candles, AggregationPeriod.ONE_DAY, WALL_STREET, BERLIN);
        Instant now = at(LocalDate.of(2026, 12, 7), "20:00");

        assertEquals(1, places.candleOf(at(LocalDate.of(2026, 12, 2), "00:00"), now), "a mere date stands at its day");
        assertEquals(2, places.candleOf(at(LocalDate.of(2026, 12, 3), "09:30"), now), "before the open counts as the open");
        assertEquals(3, places.candleOf(at(LocalDate.of(2026, 12, 3), "16:00"), now), "after the close belongs to the next day");
        assertEquals(4, places.candleOf(at(LocalDate.of(2026, 12, 5), "11:00"), now), "a weekend belongs to Monday");
        assertEquals(-1, places.candleOf(at(LocalDate.of(2026, 11, 30), "12:00"), now));
        assertEquals(0, places.candleOf(at(LocalDate.of(2026, 11, 30), "16:30"), now));

        EventPlaces.Answer fall = places.answer(at(LocalDate.of(2026, 12, 3), "16:30"), null, now).orElseThrow();
        assertEquals(-5, fall.percent(), 0.01);
        assertEquals("−5 % am nächsten Handelstag, weit mehr als üblich", fall.text());
        EventPlaces.Answer quiet = places.answer(at(LocalDate.of(2026, 12, 2), "10:00"), null, now).orElseThrow();
        assertEquals("+1 % an diesem Tag", quiet.text());
    }

    @Test void theFirstPriceOfADayIsComparedWithTheCloseBefore() {
        List<Candle> candles = session(TUESDAY, "09:30", "16:00", 100);
        EventPlaces places = EventPlaces.of(candles, AggregationPeriod.ONE_MINUTE, WALL_STREET, BERLIN);
        Instant evening = at(LocalDate.of(2026, 11, 30), "16:30");
        Instant now = at(TUESDAY, "20:00");

        assertTrue(places.answer(evening, null, now).isEmpty(), "without the close before nobody can say how far it moved");
        assertTrue(places.answer(evening, BigDecimal.valueOf(110), now).orElseThrow().percent() < -9);
        assertTrue(places.answer(at(TUESDAY, "17:00"), null, now).isEmpty(), "no price has answered yet");
        assertEquals("−0,1 % seitdem", places.answer(at(TUESDAY, "15:50"), null, at(TUESDAY, "16:00")).orElseThrow().text());
    }

    @Test void aChartOfSecondsBeginsWithItsFirstCandle() {
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < 60; i++) candles.add(candle(at(TUESDAY, "15:00").plusSeconds(i), 100, 100));
        EventPlaces places = EventPlaces.of(candles, AggregationPeriod.ONE_SECOND, WALL_STREET, BERLIN);

        assertEquals(-1, places.candleOf(at(TUESDAY, "14:59"), at(TUESDAY, "15:01")), "it was answered by prices this chart does not hold");
        assertEquals(30, places.candleOf(at(TUESDAY, "15:00").plusSeconds(30), at(TUESDAY, "15:01")));
    }

    @Test void eventsThatWouldCoverEachOtherShareTheMarkOfTheMostTellingOne() {
        List<Candle> candles = session(TUESDAY, "09:30", "16:00", 1000);
        EventPlaces places = EventPlaces.of(candles, AggregationPeriod.ONE_MINUTE, WALL_STREET, BERLIN);
        List<Shown> events = List.of(event("small", Kind.NEWS, at(TUESDAY, "10:00"), false), event("numbers", Kind.REPORT, at(TUESDAY, "10:04"), true),
                event("later", Kind.NEWS, at(TUESDAY, "10:07"), true), event("alone", Kind.ANALYST, at(TUESDAY, "12:00"), false),
                event("ahead", Kind.ECONOMY, at(TUESDAY, "21:00"), true));

        List<EventPlaces.Mark> marks = places.marks(events, null, at(TUESDAY, "20:00"), 10);
        assertEquals(2, marks.size());
        EventPlaces.Mark first = marks.getFirst();
        assertEquals(34, first.candle(), "the mark stands where the numbers came");
        assertEquals("numbers", first.lead().event().id());
        assertTrue(first.strong());
        assertEquals(List.of("small", "numbers", "later"), first.events().stream().map(shown -> shown.event().id()).toList());
        assertEquals(150, marks.getLast().candle());
        assertFalse(marks.getLast().strong());

        assertEquals(4, places.marks(events, null, at(TUESDAY, "20:00"), 3).size(), "closer in, each has its own");
    }

    @Test void theMessageThatMovedThePriceStandsOut() {
        List<Candle> candles = new ArrayList<>(session(TUESDAY, "09:30", "12:00", 1000));
        Instant noon = at(TUESDAY, "12:00");
        for (int i = 0; i < 60; i++) candles.add(candle(noon.plus(i, ChronoUnit.MINUTES), 998 - i, 997 - i));
        EventPlaces places = EventPlaces.of(candles, AggregationPeriod.ONE_MINUTE, WALL_STREET, BERLIN);

        List<EventPlaces.Mark> marks = places.marks(List.of(event("idle", Kind.NEWS, at(TUESDAY, "10:30"), false),
                event("cause", Kind.NEWS, noon, false)), null, at(TUESDAY, "20:00"), 10);
        assertEquals(List.of(false, true), marks.stream().map(EventPlaces.Mark::strong).toList());
    }

    @Test void aSourceThatFailsLeavesTheOthers() {
        ChartEvents events = new ChartEvents();
        int[] told = {0};
        events.listen(() -> told[0]++);
        events.register(new ChartEvents.Source() {
            @Override public Set<Kind> kinds() { return Set.of(Kind.NEWS); }
            @Override public List<Event> events(ChartEvents.Query query) { throw new IllegalStateException("made up"); }
        });
        var second = events.register(new ChartEvents.Source() {
            @Override public Set<Kind> kinds() { return Set.of(Kind.NEWS, Kind.REPORT); }
            @Override public List<Event> events(ChartEvents.Query query) {
                return List.of(new Event("b", Kind.NEWS, "", at(TUESDAY, "11:00"), "", "b", "", false, ""),
                        new Event("a", Kind.NEWS, "", at(TUESDAY, "10:00"), "", "a", "", false, ""),
                        new Event("old", Kind.NEWS, "", at(TUESDAY, "09:00"), "", "old", "", false, ""),
                        new Event("q", Kind.REPORT, "", at(TUESDAY, "10:00"), "", "", "", true, ""));
            }
            @Override public String missing(Kind kind, Instrument instrument) { return kind == Kind.REPORT ? "Ein Index hat keine." : ""; }
        });
        Instrument instrument = new Instrument("DEMO", "Demo", "", "", "DE000DEMO001", "", null, List.of());
        ChartEvents.Query query = new ChartEvents.Query(instrument, null, at(TUESDAY, "09:30"), false);

        assertEquals(List.of("a", "b"), events.events(query, Set.of(Kind.NEWS)).stream().map(shown -> shown.event().id()).toList());
        assertEquals(3, events.events(query, Set.of(Kind.values())).size());
        assertEquals(2, told[0]);
        assertEquals("Ein Index hat keine.", events.missing(Kind.REPORT, instrument));
        assertEquals("", events.missing(Kind.NEWS, instrument));
        assertFalse(events.missing(Kind.TRADE, instrument).isEmpty());
        second.close();
        assertEquals(3, told[0]);
        assertEquals(List.of(), events.events(query, Set.of(Kind.values())));
    }
}
