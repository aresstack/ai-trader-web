package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What former reports did to the price, joined from sources that may each be missing. Synthetic data only. */
class EarningsHistoryTest {
    private static final Instant NOW = Instant.parse("2027-01-11T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("Europe/Berlin"));
    private static final EventSubject COMPANY = EventSubject.company("DMU", "", "Demo US Corp");
    /** Days after the close on which the company reported, and what the next session made of it. */
    private static final Map<LocalDate, Double> REPORTS = Map.of(LocalDate.of(2026, 10, 20), -9.0, LocalDate.of(2026, 7, 21), 6.0,
            LocalDate.of(2026, 4, 21), 4.0, LocalDate.of(2026, 1, 20), -5.0);

    private final EventCalendar calendar = new EventCalendar(CLOCK);
    private final List<Runnable> work = new ArrayList<>();

    private static List<DailyBar> bars(EventSubject subject, MarketSession market, int sessions) {
        List<DailyBar> bars = new ArrayList<>();
        double price = 100;
        for (LocalDate day = LocalDate.of(2025, 11, 3); day.isBefore(LocalDate.of(2027, 1, 9)); day = day.plusDays(1)) {
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            price *= 1 + REPORTS.getOrDefault(day.minusDays(1), 0.0) / 100;
            BigDecimal close = BigDecimal.valueOf(price);
            bars.add(new DailyBar(day, close, close, close, close, BigDecimal.TEN));
        }
        return bars;
    }

    private static ReportDays documents() {
        return (symbol, most) -> symbol.equals("DMU") ? REPORTS.keySet().stream().sorted(java.util.Comparator.reverseOrder()).limit(most)
                .map(day -> new ReportDays.ReportDay(ZonedDateTime.of(day, LocalTime.of(16, 5), MarketSession.NEW_YORK).toInstant(), "8-K", "https://example.org/" + day)).toList() : List.of();
    }

    private static PastFigures figures() {
        return (symbol, most) -> List.of(quarter(LocalDate.of(2026, 9, 30), "1.00", "1.10"), quarter(LocalDate.of(2026, 6, 30), "0.90", "0.85"),
                quarter(LocalDate.of(2026, 3, 31), "0.80", "0.88"), quarter(LocalDate.of(2025, 12, 31), "0.75", "0.75"));
    }

    private static PastFigures.Quarter quarter(LocalDate end, String expected, String reported) {
        return new PastFigures.Quarter(end, null, new BigDecimal(expected), new BigDecimal(reported), null, null, "USD");
    }

    private EarningsHistory history(ReportDays days, PastFigures figures, EarningsHistory.Prices prices) {
        return new EarningsHistory(calendar, () -> days, () -> figures, prices, work::add, CLOCK);
    }

    @Test void theLastReportsAndTheUsualMoveAreJoinedFromEverySource() {
        EarningsRecord record = history(documents(), figures(), EarningsHistoryTest::bars).read(COMPANY);

        assertEquals(4, record.reports().size());
        PastReport newest = record.reports().getFirst();
        assertEquals(LocalDate.of(2026, 10, 20), newest.day());
        assertEquals(-9.0, newest.reaction().orElseThrow(), 0.01);
        assertEquals(LocalDate.of(2026, 10, 21), newest.session(), "a report after the close is answered the next day");
        assertEquals(ReportReactions.Surprise.BETTER, newest.surprise());
        assertEquals(10, newest.surprisePercent().orElseThrow(), 0.01);
        assertEquals("Der Gewinn je Aktie lag mit 1,10 $ über den erwarteten 1,00 $. Der Kurs fiel danach um 9 %, obwohl das Ergebnis besser war als erwartet.",
                newest.sentence());
        assertEquals(List.of(ReportReactions.Surprise.BETTER, ReportReactions.Surprise.WORSE, ReportReactions.Surprise.BETTER, ReportReactions.Surprise.AS_EXPECTED),
                record.reports().stream().map(PastReport::surprise).toList());
        assertEquals(5.5, record.usual().orElseThrow(), 0.01, "the middle of 4, 5, 6 and 9");
        assertEquals("üblich ±5,5 %, zuletzt −9 %", record.shortText());
        assertEquals("Der Kurs bewegt sich nach Zahlen meist um 5,5 %, zuletzt um −9 %. Nach 2 der letzten 4 Berichte ging es aufwärts. "
                + "Die Erwartung wurde 2 von 4 Mal übertroffen.", record.sentence());
        assertEquals("", record.gap());
    }

    @Test void theCalendarsOwnResultWinsAndAGuessedDayIsNoReport() {
        calendar.record(List.of(MarketEvent.earnings(COMPANY, EventTiming.us(LocalDate.of(2026, 10, 20), MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED,
                        EventSource.of("Finviz", NOW)).withDetails(new EventDetails.Earnings(new BigDecimal("1.02"), new BigDecimal("0.98"), null, null, "USD")),
                MarketEvent.earnings(COMPANY, EventTiming.us(LocalDate.of(2026, 12, 15), MarketPhase.UNKNOWN), EventStatus.ESTIMATED, EventSource.of("comdirect", NOW))));

        EarningsRecord record = history(documents(), figures(), EarningsHistoryTest::bars).read(COMPANY);

        assertEquals(4, record.reports().size());
        assertEquals(new BigDecimal("0.98"), record.reports().getFirst().figures().epsActual());
        assertEquals(ReportReactions.Surprise.WORSE, record.reports().getFirst().surprise());
    }

    @Test void missingSourcesAreSaidAndTakeNothingElseAway() {
        EarningsRecord nothing = history(ReportDays.none(), PastFigures.none(), EarningsHistoryTest::bars).read(COMPANY);
        assertTrue(nothing.reports().isEmpty());
        assertFalse(nothing.gap().isBlank());
        assertEquals("", nothing.sentence());

        EarningsRecord withoutPrices = history(documents(), (symbol, most) -> {
            throw new IllegalStateException("no key");
        }, (subject, market, sessions) -> List.of()).read(COMPANY);
        assertEquals(4, withoutPrices.reports().size());
        assertEquals(OptionalDouble.empty(), withoutPrices.usual());
        assertEquals("Es sind keine Tageskurse da, deshalb fehlt, wie der Kurs reagiert hat.", withoutPrices.gap());
    }

    /** The calendar page tells the move after the last reports, so one is known even where no prices are. */
    @Test void withoutPricesTheMoveTheCalendarTellsStandsIn() {
        calendar.record(List.of(MarketEvent.earnings(COMPANY, EventTiming.us(LocalDate.of(2026, 10, 20), MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, EventSource.of("Finviz", NOW))
                .withDetails(new EventDetails.Earnings(new BigDecimal("1.00"), new BigDecimal("1.10"), null, null, "USD", new BigDecimal("-8.75")))));

        EarningsRecord without = history(documents(), figures(), (subject, market, sessions) -> List.of()).read(COMPANY);
        assertEquals(OptionalDouble.of(-8.75), without.last());
        assertEquals("Der Gewinn je Aktie lag mit 1,10 $ über den erwarteten 1,00 $. Der Kurs fiel danach um 8,8 %, obwohl das Ergebnis besser war als erwartet.",
                without.reports().getFirst().sentence());
        assertEquals("Es sind keine Tageskurse da, deshalb fehlt bei früheren Berichten, wie der Kurs reagiert hat.", without.gap());

        assertEquals(-9.0, history(documents(), figures(), EarningsHistoryTest::bars).read(COMPANY).last().orElseThrow(), 0.001, "own prices are asked first");
        assertEquals("", history((symbol, most) -> List.of(), PastFigures.none(), (subject, market, sessions) -> List.of()).read(COMPANY).gap(), "nothing is missing");
    }

    @Test void readingHappensInTheBackgroundAndTheLastOneAskedForComesFirst() {
        EarningsHistory history = history(documents(), figures(), EarningsHistoryTest::bars);
        List<String> read = new ArrayList<>();
        history.onChange(subject -> read.add(subject.symbol()));

        history.request(COMPANY);
        history.request(EventSubject.ofSymbol("DME"));
        assertTrue(history.known(COMPANY).isEmpty());
        assertTrue(history.loading(COMPANY));
        assertEquals(1, work.size(), "one company after the other, on one thread");

        work.removeFirst().run();

        assertEquals(List.of("DME", "DMU"), read);
        assertEquals(5.5, history.usual(COMPANY).orElseThrow(), 0.01);
        history.request(COMPANY);
        assertTrue(work.isEmpty(), "what was read lately is not read again");
    }

    @Test void whatLackedPricesIsReadAgainOnceThereAreSome() {
        boolean[] login = {false};
        EarningsHistory history = history(documents(), figures(), (subject, market, sessions) -> login[0] ? bars(subject, market, sessions) : List.of());
        history.request(COMPANY);
        work.removeFirst().run();
        assertTrue(history.usual(COMPANY).isEmpty());
        history.request(COMPANY);
        assertTrue(work.isEmpty(), "a gap alone is no reason to ask without end");

        login[0] = true;
        history.again();
        work.removeFirst().run();

        assertEquals(5.5, history.usual(COMPANY).orElseThrow(), 0.01);
        assertTrue(work.isEmpty());
        history.again();
        assertTrue(work.isEmpty(), "what is complete waits until somebody asks for it");
        history.request(COMPANY);
        assertEquals(1, work.size());
    }

    @Test void aCompanyIsFoundByItsIsinAndByItsTicker() {
        EventSubject byIsin = EventSubject.company("", "US000DEMO017", "Demo US Corp"), byTicker = EventSubject.ofSymbol("DMU");
        EarningsHistory history = history(documents(), figures(), EarningsHistoryTest::bars);
        history.request(byIsin);
        work.removeFirst().run();
        assertFalse(history.known(byIsin).orElseThrow().gap().isEmpty(), "the documents are filed under the ticker, which nobody knew yet");

        history.request(EventSubject.company("DMU", "US000DEMO017", "Demo US Corp"));
        work.removeFirst().run();

        assertEquals(5.5, history.usual(byIsin).orElseThrow(), 0.01);
        assertEquals(5.5, history.usual(byTicker).orElseThrow(), 0.01);
        history.request(byTicker);
        assertTrue(work.isEmpty(), "one company is read once, whatever name it is asked by");
        assertTrue(history.known(EventSubject.company("DMU", "DE000DEMO109", "Demo AG")).isEmpty(), "in Frankfurt the same letters may mean another company");
    }

    @Test void aLoginWhileACompanyIsBeingReadIsNotMissed() {
        boolean[] login = {false};
        EarningsHistory[] history = new EarningsHistory[1];
        int[] asked = {0};
        history[0] = history(documents(), figures(), (subject, market, sessions) -> {
            asked[0]++;
            if (login[0]) return bars(subject, market, sessions);
            // The login comes just after the prices were asked for.
            login[0] = true;
            history[0].again();
            return List.of();
        });
        history[0].request(COMPANY);
        work.removeFirst().run();

        assertEquals(2, asked[0]);
        assertEquals(5.5, history[0].usual(COMPANY).orElseThrow(), 0.01);
    }

    @Test void theUsualMoveReachesTheWarning() {
        calendar.record(List.of(MarketEvent.earnings(COMPANY, EventTiming.us(LocalDate.of(2027, 1, 14), MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, EventSource.of("Finviz", NOW))));
        EarningsHistory history = history(documents(), figures(), EarningsHistoryTest::bars);
        UpcomingEvents events = new CalendarUpcomingEvents(calendar, null, history);
        var share = new com.aresstack.aitrader.domain.Instrument("1", "Demo US Corp", "", "USD", "", "", BigDecimal.ONE, List.of(), "DMU", "Aktie");
        List<String> heard = new ArrayList<>();
        events.onChange(() -> heard.add("changed"));

        assertTrue(events.history(share).isEmpty());
        events.prepare(share);
        work.removeFirst().run();

        assertEquals(List.of("changed"), heard);
        assertEquals("üblich ±5,5 %, zuletzt −9 %", events.history(share).orElseThrow().shortText());
        assertEquals("Quartalszahlen am Donnerstag, 14. Januar, nach Börsenschluss (ab 22:00 Uhr). Üblich sind danach ±5,5 %.", events.nextReport(share).orElseThrow().sentence());
    }
}
