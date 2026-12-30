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
        EventCalendar calendar = new EventCalendar(Clock.fixed(NOW, ZoneId.of("Europe/Berlin")));
        calendar.record(List.of(MarketEvent.earnings(COMPANY, EventTiming.us(DAY, MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, EventSource.of("Test", NOW)).withDetails(details)));
        return new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(calendar.all()).get(0);
    }

    private static EarningsRecord record(LocalDate first, double... moves) {
        List<PastReport> reports = new ArrayList<>();
        for (int index = 0; index < moves.length; index++) {
            LocalDate day = first.minusDays(91L * index);
            reports.add(new PastReport(day, MarketPhase.AFTER_CLOSE, "", null, ReportReactions.Surprise.BETTER, OptionalDouble.of(moves[index]), day.plusDays(1), false, ""));
        }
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

    @Test void afterItTheResultAndTheAnswerOfThePrice() {
        CalendarItem item = item(new EventDetails.Earnings(n("1.20"), n("1.31"), null, null, "USD"));
        ItemBrief brief = ItemBrief.of(item, record(DAY, -4.3, -7, 6));
        assertEquals("besser als erwartet", brief.text());
        assertEquals(-4.3, brief.reaction().orElseThrow());
        assertTrue(ItemBrief.of(item, null).reaction().isEmpty());
    }
}
