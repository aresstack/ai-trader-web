package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EconomicTopics;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.OwnValue;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

import static com.aresstack.aitrader.application.tools.data.SmallMarket.CHIP;
import static com.aresstack.aitrader.application.tools.data.SmallMarket.WARRANT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An advisor asks what is due; nobody has to open the calendar for it. */
class CalendarToolsTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** A Wednesday, 16:30 in Berlin. */
    private static final Instant NOW = Instant.parse("2026-03-04T15:30:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 4);
    private static final EventSource SOURCE = EventSource.of("Testquelle", NOW);

    private final EventCalendar calendar = new EventCalendar(Clock.fixed(NOW, BERLIN));
    private final Map<String, List<UpcomingEvent>> ahead = new HashMap<>();
    private boolean looked = true;
    /** What reading the former reports of a company brings to light. */
    private Runnable history = () -> { };

    private String ask(Object... given) {
        Map<String, Object> arguments = new HashMap<>();
        for (int i = 0; i < given.length; i += 2) arguments.put((String) given[i], given[i + 1]);
        CalendarReader reader = new CalendarReader() {
            @Override public List<CalendarItem> between(LocalDate from, LocalDate to) {
                OwnValue mine = new OwnValue("Demo Klein", Set.of("DMX"), OwnValue.Relation.HELD, "", null);
                return new CalendarItems(EconomicTopics.standard(), List.of(mine), Set.of()).of(calendar.all()).stream()
                        .filter(item -> !item.moment().day().isBefore(from) && !item.moment().day().isAfter(to)).toList();
            }

            @Override public List<OwnValue> own() { return List.of(); }
        };
        UpcomingEvents upcoming = new UpcomingEvents() {
            @Override public List<UpcomingEvent> between(Instrument instrument, LocalDate from, LocalDate to) {
                return ahead.getOrDefault(instrument.wkn(), List.of()).stream().filter(event -> !event.day().isBefore(from) && !event.day().isAfter(to)).toList();
            }

            @Override public Optional<UpcomingEvent> nextReport(Instrument instrument) {
                return ahead.getOrDefault(instrument.wkn(), List.of()).stream().filter(event -> event.type() == UpcomingEvent.Type.REPORT).findFirst();
            }

            @Override public Optional<EarningsRecord> readHistory(Instrument instrument) {
                history.run();
                return Optional.empty();
            }

            @Override public boolean reportsKnown(Instrument instrument, LocalDate to) { return looked; }
            @Override public List<UpcomingEvent> market(LocalDate from, LocalDate to) { return List.of(); }
            @Override public AutoCloseable onChange(Runnable listener) { return () -> { }; }
        };
        return new CalendarTools(new SmallMarket(NOW).securities(), () -> Optional.of(reader), () -> upcoming, Clock.fixed(NOW, BERLIN), BERLIN)
                .events(ToolArguments.of(arguments));
    }

    private void report(String symbol, String name, double billions, LocalDate day) {
        calendar.record(List.of(MarketEvent.earnings(EventSubject.company(symbol, "", name).withMarketCap(BigDecimal.valueOf(billions * 1e9), "USD"),
                EventTiming.us(day, MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, SOURCE)));
    }

    private void figure(String title, LocalDate day, String previous, String expected, String actual) {
        calendar.record(List.of(MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country("USA"), EventTiming.at(day, LocalTime.of(8, 30), MarketSession.NEW_YORK),
                EventStatus.CONFIRMED, SOURCE).withDetails(new EventDetails.Economic(title, reading(previous), reading(expected), reading(actual)))));
    }

    private static EventDetails.Reading reading(String value) {
        return value == null ? null : new EventDetails.Reading(new BigDecimal(value), "%", "");
    }

    private static UpcomingEvent coming(UpcomingEvent.Type type, LocalDate day, String sentence) {
        return new UpcomingEvent(type, day, Optional.empty(), false, "", sentence, OptionalDouble.empty(), Optional.empty());
    }

    private void chips(String symbol, String name, LocalDate day) {
        calendar.record(List.of(MarketEvent.earnings(EventSubject.company(symbol, "", name).withClassification("", "Semiconductors"),
                EventTiming.us(day, MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, SOURCE)));
    }

    /** "Welche Halbleiterfirmen berichten nächste Woche?" */
    @Test
    void anIndustryBringsTheReportsOfItsCompaniesAlsoTheSmallOnes() {
        report("DMU", "Demo US Corp", 2100, TODAY.plusDays(1));
        chips("DMC", "Demo Chips Inc", TODAY.plusDays(2));
        String text = ask("industry", "Halbleiter");
        assertTrue(text.startsWith("Quartalszahlen aus der Branche Halbleiter vom 4. März bis 11. März:\n- Freitag, 6. März, ab 22:00 Uhr: Quartalszahlen Demo Chips"), text);
        assertFalse(text.contains("Demo US"), text);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ask("industry", "Zauberei")).getMessage().contains("Es gibt: Autos, "), "what there is");
    }

    @Test
    void aPlaceLeavesOnlyItsDatesAndWhatHasNoIndustryIsToldForAll() {
        report("DMU", "Demo US Corp", 2100, TODAY.plusDays(1));
        figure("Inflation Rate YoY", TODAY.plusDays(2), "2.7", "2.6", null);
        assertTrue(ask("place", "Japan").startsWith("Wichtiges aus Japan vom 4. März bis 11. März: dazu kennt der Kalender nichts."), ask("place", "Japan"));
        assertTrue(ask("place", "US").contains("Demo US"), ask("place", "US"));
        String rates = ask("show", "economy", "industry", "Autos");
        assertTrue(rates.startsWith("Notenbanken und Konjunktur gelten für alle Branchen.\nNotenbanken und Konjunktur vom 4. März bis 11. März:"), rates);
        assertTrue(rates.contains("US-Inflation"), rates);
    }

    @Test
    void withoutADayTheWeekAheadIsTold() {
        report("DMU", "Demo US Corp", 2100, TODAY.plusDays(1));
        report("DMU2", "Demo Late Corp", 2100, TODAY.plusDays(8));
        report("DMT", "Demo Tiny Inc", 0.4, TODAY.plusDays(1));
        String text = ask();
        assertTrue(text.startsWith("Wichtiges vom 4. März bis 11. März:\n- Donnerstag, 5. März, ab 22:00 Uhr: Quartalszahlen Demo US"), text);
        assertFalse(text.contains("Late") || text.contains("Tiny"), text);
        assertTrue(text.endsWith("Quellen: Testquelle"), text);
        assertTrue(ask("show", "all").contains("Demo Tiny"), ask("show", "all"));
    }

    @Test
    void oneDayIsAnsweredWithWhatItsFiguresMean() {
        figure("Inflation Rate YoY", TODAY, "2.7", "2.6", "2.8");
        figure("Core Inflation Rate YoY", TODAY, "3.0", "3.0", "3.1");
        String text = ask("from", "heute", "show", "economy");
        assertTrue(text.startsWith("Notenbanken und Konjunktur heute:\n- Mittwoch, 4. März, 14:30 Uhr: US-Inflation"), text);
        assertTrue(text.contains("Inflation zum Vorjahr: zuletzt 2,7 %, erwartet 2,6 %, jetzt 2,8 %"), text);
        assertTrue(text.contains("Ergebnis: Die Preise steigen schneller als erwartet."), text);
    }

    @Test
    void anEmptyAnswerSaysWhatThereWouldBe() {
        report("DMT", "Demo Tiny Inc", 0.4, TODAY.plusDays(1));
        assertEquals("Wichtiges am 5. März: dazu kennt der Kalender nichts. Mit show=all sind es ein Termin.", ask("from", "morgen"));
        assertEquals("Alles heute: dazu kennt der Kalender nichts.", ask("from", "heute", "show", "all"));
    }

    @Test
    void theLastDayIsLookedForFromTheFirstOneOn() {
        assertTrue(ask("from", "Montag", "to", "Freitag").startsWith("Wichtiges vom 9. März bis 13. März:"), "on a Wednesday that is next week as a whole");
        assertTrue(ask("from", "20.2.", "to", "1.3.").startsWith("Wichtiges vom 20. Februar bis 1. März:"));
        assertTrue(ask("to", "6.3.").startsWith("Wichtiges vom 4. März bis 6. März:"));
        assertEquals("Der letzte Tag liegt vor dem ersten.", ask("from", "morgen", "to", "gestern"));
    }

    @Test
    void theUsersOwnSecuritiesAreASelection() {
        report("DMU", "Demo US Corp", 2100, TODAY.plusDays(1));
        report("DMX", "Demo Klein Ltd", 0.4, TODAY.plusDays(2));
        String text = ask("show", "mine");
        assertTrue(text.contains("Demo Klein") && text.contains("im Depot") && !text.contains("Demo US"), text);
    }

    @Test
    void ofOneSecurityTheNextReportIsNamedEvenWhenItComesLater() {
        ahead.put(CHIP.wkn(), List.of(coming(UpcomingEvent.Type.EX_DIVIDEND, TODAY.plusDays(9), "Ex-Tag der Dividende am 13. März."),
                coming(UpcomingEvent.Type.REPORT, LocalDate.of(2026, 8, 20), "Quartalszahlen am 20. August.")));
        String text = ask("security", "DEMO10");
        assertEquals("Demo Chip Corp (WKN DEMO10, ISIN US0000000010) vom 4. März bis 4. Juni:\n- Ex-Tag der Dividende am 13. März.\nDanach: Quartalszahlen am 20. August.", text);
    }

    @Test
    void theFormerReportsAreReadWhenNobodyNamesTheNextOne() {
        // Reading them teaches when the next one is due.
        history = () -> ahead.put(CHIP.wkn(), List.of(coming(UpcomingEvent.Type.REPORT, LocalDate.of(2026, 5, 20), "Quartalszahlen voraussichtlich um den 20. Mai, vor einem Jahr kamen sie am 21. Mai.")));
        assertEquals("Demo Chip Corp (WKN DEMO10, ISIN US0000000010) vom 4. März bis 4. Juni:\n- Quartalszahlen voraussichtlich um den 20. Mai, vor einem Jahr kamen sie am 21. Mai.",
                ask("security", "DEMO10"));
        history = () -> { throw new AssertionError("the next report is known"); };
        ask("security", "DEMO10");
    }

    @Test
    void nothingFoundIsNoAllClear() {
        looked = false;
        assertTrue(ask("security", "DEMO01").endsWith("Kein Termin bekannt.\nOb in dieser Zeit Quartalszahlen kommen, weiß der Kalender nicht. Das ist keine Entwarnung."), ask("security", "DEMO01"));
        looked = true;
        assertFalse(ask("security", "DEMO01").contains("Entwarnung"));
        ahead.put(WARRANT.wkn(), List.of(coming(UpcomingEvent.Type.EXPIRY, LocalDate.of(2026, 12, 18), "Der Schein läuft am 18. Dezember aus.")));
        assertTrue(ask("security", "DEMO01", "to", "2026-12-31").contains("- Der Schein läuft am 18. Dezember aus."));
    }

    @Test
    void whatCannotBeAskedIsSaid() {
        assertEquals("Der letzte Tag liegt vor dem ersten.", ask("from", "2026-03-05", "to", "2026-03-04"));
        assertEquals("Mehr als 100 Tage auf einmal gehen nicht. Frag in Abschnitten.", ask("to", "2026-12-31"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ask("show", "wetter")).getMessage().contains("important, mine, reports"));
        assertEquals("Dazu finde ich kein Wertpapier.", ask("security", "Nirgendwo"));
    }

    @Test
    void aLongListIsCut() {
        for (int i = 0; i < 45; i++) report("DM" + i, "Demo K" + (char) ('a' + i / 26) + "lm" + (char) ('a' + i % 26), 2100, TODAY.plusDays(1));
        String text = ask();
        assertEquals(40, text.lines().filter(line -> line.startsWith("- ")).count(), text);
        assertTrue(text.contains("Dazu 5 weitere. Frag nach weniger Tagen oder nach einer Art."), text);
    }
}
