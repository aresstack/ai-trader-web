package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The file for other calendars, and what the markets did the last time. Synthetic data only. */
class CalendarFileTest {
    private static final Instant NOW = Instant.parse("2027-01-11T10:00:00Z");
    private static final LocalDate DAY = LocalDate.of(2027, 1, 14);
    private final EventCalendar calendar = new EventCalendar(Clock.fixed(NOW, ZoneId.of("Europe/Berlin")));

    private List<CalendarItem> items() {
        return new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(calendar.all());
    }

    @Test void everyDateBecomesAnEntryOtherCalendarsUnderstand() {
        calendar.record(List.of(CalendarItemsTest.report("DMU", "Demo US, Corp", 2100, DAY, MarketPhase.AFTER_CLOSE),
                CalendarItemsTest.economic("Inflation Rate YoY", "USA", DAY, LocalTime.of(8, 30), "2.7", "2.6", null),
                MarketEvent.of(EventKind.GENERAL_MEETING, EventSubject.company("", "DE000DEMO109", "Demo Software SE"),
                        EventTiming.on(DAY, MarketPhase.UNKNOWN, GermanMoment.ZONE), EventStatus.ESTIMATED, EventSource.of("comdirect", NOW))));

        String file = CalendarFile.of(items(), NOW, item -> item.group() == CalendarItem.Group.REPORT ? "Üblich sind danach ±6 %." : "");

        assertTrue(file.startsWith("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n") && file.endsWith("END:VCALENDAR\r\n"));
        assertEquals(3, file.split("BEGIN:VEVENT", -1).length - 1);
        String plain = file.replace("\r\n ", "");
        assertTrue(plain.contains("DTSTART:20270114T133000Z") && plain.contains("SUMMARY:US-Inflation\r\n"), plain);
        assertTrue(plain.contains("DTSTART:20270114T210000Z") && plain.contains("SUMMARY:Demo US: Quartalszahlen (ab 22:00 Uhr)"), plain);
        assertTrue(plain.contains("DESCRIPTION:Üblich sind danach ±6 %."), plain);
        assertTrue(plain.contains("DTSTART;VALUE=DATE:20270114") && plain.contains("SUMMARY:Demo Software: Hauptversammlung (geschätzt)") && plain.contains("STATUS:TENTATIVE"), plain);
        assertTrue(Arrays.stream(file.split("\r\n")).allMatch(line -> line.getBytes(StandardCharsets.UTF_8).length <= 75), "no line may be longer than 75 bytes");
    }

    @Test void aMovedDateKeepsItsIdentifier() {
        calendar.record(List.of(CalendarItemsTest.report("DMU", "Demo US Corp", 2100, DAY, MarketPhase.AFTER_CLOSE)));
        String before = uid(CalendarFile.of(items(), NOW, null));
        calendar.record(List.of(CalendarItemsTest.report("DMU", "Demo US Corp", 2100, DAY.plusDays(4), MarketPhase.AFTER_CLOSE)));

        String after = CalendarFile.of(items(), NOW, null);

        assertEquals(before, uid(after));
        assertTrue(after.contains("SEQUENCE:1"));
        assertEquals("Verschoben, vorher war es Donnerstag, 14. Januar.", CalendarText.certainty(items().getFirst()));
    }

    private static String uid(String file) {
        return Arrays.stream(file.split("\r\n")).filter(line -> line.startsWith("UID:")).findFirst().orElseThrow();
    }

    private static List<DailyBar> bars(double... closes) {
        List<DailyBar> bars = new java.util.ArrayList<>();
        LocalDate day = DAY.minusDays(1);
        for (double close : closes) {
            bars.add(new DailyBar(day, null, null, null, BigDecimal.valueOf(close), null));
            day = day.plusDays(1);
        }
        return bars;
    }

    @Test void theMarketsAnswerIsTakenFromTheDayThatCouldKnow() {
        calendar.record(List.of(CalendarItemsTest.economic("Fed Interest Rate Decision", "USA", DAY, LocalTime.of(14, 0), "3.75", null, null),
                CalendarItemsTest.economic("Fed Interest Rate Decision", "USA", DAY.plusDays(48), LocalTime.of(14, 0), "3.75", null, null)));
        CalendarItem january = items().getFirst();
        List<MarketReactions.Market> markets = List.of(new MarketReactions.Market("Dow Jones", LocalTime.of(22, 0), false, bars(100, 101, 90)),
                new MarketReactions.Market("DAX", LocalTime.of(17, 30), false, bars(100, 101, 99.99)), new MarketReactions.Market("Dollar", LocalTime.of(23, 0), true, bars(1.10, 1.21, 1.10)));

        List<MarketReactions.Move> moves = MarketReactions.after(january.moment(), markets);

        assertEquals(List.of("Dow Jones", "DAX", "Dollar"), moves.stream().map(MarketReactions.Move::market).toList());
        assertEquals(1, moves.getFirst().percent(), 0.001);
        assertEquals(-1, moves.get(1).percent(), 0.001, "Xetra was closed at 20:00 and answered the next day");
        assertEquals(-9.09, moves.get(2).percent(), 0.01, "more dollars for a euro is a weaker dollar");
        assertEquals(january, MarketReactions.lastTime(items().get(1), items()).orElseThrow());
        assertTrue(MarketReactions.lastTime(january, items()).isEmpty());
    }
}
