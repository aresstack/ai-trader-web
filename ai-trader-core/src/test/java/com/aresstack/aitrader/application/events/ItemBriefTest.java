package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The line under a name: what to reckon with before a report, what came of it afterwards. */
class ItemBriefTest {
    private static final Instant NOW = Instant.parse("2027-01-20T09:00:00Z");
    private static final LocalDate DAY = LocalDate.of(2027, 1, 19);
    private static final EventSubject COMPANY = EventSubject.company("DEMO", "", "Demo Inc.");

    private static CalendarItem item(EventDetails details) {
        return item(EventTiming.us(DAY, MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, details);
    }

    private static CalendarItem item(EventTiming timing, EventStatus status, EventDetails details) {
        EventCalendar calendar = new EventCalendar(Clock.fixed(NOW, ZoneId.of("Europe/Berlin")));
        calendar.record(List.of(MarketEvent.earnings(COMPANY, timing, status, EventSource.of("Test", NOW)).withDetails(details)));
        return new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(calendar.all()).get(0);
    }

    private static EarningsRecord record(LocalDate first, double... moves) {
        List<PastReport> reports = new ArrayList<>();
        for (int index = 0; index < moves.length; index++) reports.add(report(first.minusDays(91L * index), MarketPhase.AFTER_CLOSE, moves[index]));
        return new EarningsRecord(COMPANY, reports, "", NOW);
    }

    private static PastReport report(LocalDate day, MarketPhase phase, double move) {
        return new PastReport(day, phase, "", null, ReportReactions.Surprise.BETTER, OptionalDouble.of(move), day.plusDays(1), false, "");
    }

    private static EarningsRecord at(MarketPhase... phases) {
        List<PastReport> reports = new ArrayList<>();
        for (MarketPhase phase : phases) reports.add(report(DAY.minusDays(91L * (reports.size() + 1)), phase, 1));
        return new EarningsRecord(COMPANY, reports, "", NOW);
    }

    private static BigDecimal n(String value) {
        return new BigDecimal(value);
    }

    @Test void beforeTheReportTheUsualMoveCountsMoreThanTheExpectedProfit() {
        CalendarItem item = item(new EventDetails.Earnings(n("1.20"), null, null, null, "USD"));
        assertEquals("erwartet 1,20 $ je Aktie", ItemBrief.of(item, null).text());
        ItemBrief brief = ItemBrief.of(item, record(DAY.minusDays(91), 5, -7, 6));
        assertEquals("üblich ±6 %", brief.text());
        assertTrue(brief.reaction().isEmpty(), "the move after an older report is not the answer to this one");
    }

    @Test void aGuessedDaySaysSoAtOnce() {
        CalendarItem item = item(EventTiming.us(DAY.plusDays(20), MarketPhase.UNKNOWN), EventStatus.ESTIMATED, new EventDetails.Earnings(n("1.20"), null, null, null, "USD"));
        assertEquals("Tag geschätzt", ItemBrief.of(item, null).text());
        ItemBrief known = ItemBrief.of(item, record(DAY.minusDays(91), 5, -7, 6));
        assertEquals("Tag geschätzt · üblich ±6 %", known.text());
        assertEquals("üblich ±6 %", known.usual());
        assertEquals("", ItemBrief.of(item, null).usual());
    }

    @Test void formerReportsTellTheTimeOfDayAsLongAsNobodyElseDoes() {
        CalendarItem open = item(EventTiming.us(DAY.plusDays(20), MarketPhase.UNKNOWN), EventStatus.ESTIMATED, EventDetails.NONE);
        MarketPhase before = MarketPhase.BEFORE_OPEN, after = MarketPhase.AFTER_CLOSE, unknown = MarketPhase.UNKNOWN;
        assertEquals("Uhrzeit noch offen, bisher meist vor Börsenbeginn (bis 15:30 Uhr)", CalendarText.habit(open, at(before, before, unknown, before, after)));
        assertEquals("Uhrzeit noch offen, bisher meist nach Börsenschluss (ab 22:00 Uhr)", CalendarText.habit(open, at(after, after, after)));
        assertEquals("", CalendarText.habit(open, at(after, after)), "two reports are no habit");
        assertEquals("", CalendarText.habit(open, at(before, before, before, after, after)), "a company that changes gives no hint");
        assertEquals("", CalendarText.habit(open, null));
        assertEquals("", CalendarText.habit(item(EventDetails.NONE), at(before, before, before)), "a known time needs no hint");
    }

    @Test void afterItTheResultAndTheAnswerOfThePrice() {
        CalendarItem item = item(new EventDetails.Earnings(n("1.20"), n("1.31"), null, null, "USD"));
        ItemBrief brief = ItemBrief.of(item, record(DAY, -4.3, -7, 6));
        assertEquals("besser als erwartet", brief.text());
        assertEquals(-4.3, brief.reaction().orElseThrow());
        assertTrue(ItemBrief.of(item, null).reaction().isEmpty());
    }

    /** One source tells the move together with the result, so it stands there for every company at once. */
    @Test void theCalendarItselfMayKnowHowThePriceTookIt() {
        CalendarItem item = item(new EventDetails.Earnings(n("1.20"), n("1.31"), null, null, "USD", n("-6.22")));
        ItemBrief brief = ItemBrief.of(item, null);
        assertEquals("besser als erwartet", brief.text());
        assertEquals(-6.22, brief.reaction().orElseThrow());
        assertEquals("Der Gewinn je Aktie lag mit 1,31 $ über den erwarteten 1,20 $. Der Kurs fiel danach um 6,2 %, obwohl das Ergebnis besser war als erwartet.",
                ItemBrief.report(item, null).orElseThrow().sentence());
        assertEquals(-4.3, ItemBrief.of(item, record(DAY, -4.3, -7, 6)).reaction().orElseThrow(), "the own prices are asked first");
        assertTrue(ItemBrief.report(item(new EventDetails.Earnings(n("1.20"), null, null, null, "USD")), null).isEmpty(), "still ahead");
    }
}
