package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaFixtures;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportSourceTest {
    /** Friday, before the open; Monday was the last finished day in New York. */
    private static final LocalDate FRIDAY = LocalDate.of(2026, 3, 6);

    private static CalendarEntry report(EventSubject subject, LocalDate day, String expected, String actual) {
        EventTiming timing = EventTiming.us(day, MarketPhase.BEFORE_OPEN);
        EventDetails details = expected == null ? EventDetails.NONE : new EventDetails.Earnings(new BigDecimal(expected), new BigDecimal(actual), null, null, "USD");
        return new CalendarEntry("report-" + day, EventKind.EARNINGS_RELEASE, subject, timing, EventStatus.CONFIRMED, null, "", List.of(), "", "Q4 2025", details,
                timing, null, 0, Instant.parse("2026-01-01T00:00:00Z"));
    }

    private static CalendarEntry report(String expected, String actual) {
        return report(EventSubject.company("DMU", "", "Demo US Corp"), FRIDAY, expected, actual);
    }

    private static List<Candidate> find(CalendarEntry entry, IdeaStock stock) {
        return SourceFixtures.find(new ReportSource((from, to) -> {
            assertTrue(!from.isAfter(FRIDAY) && to.equals(IdeaFixtures.TODAY), "gefragt wird bis heute: " + from + " bis " + to);
            return List.of(entry);
        }), stock);
    }

    @Test void betterThanExpectedAndAnsweredAtOnce() {
        Candidate idea = find(report("1.25", "1.40"), SourceFixtures.stock(SourceFixtures.AMERICAN, 100, 109, 108)).getFirst();
        assertEquals(Candidate.Role.LEAD, idea.role());
        assertEquals(Horizon.WEEKS, idea.horizon());
        assertEquals(ReasonOrigin.COMPANY, idea.reasons().getFirst().origin());
        assertEquals("Die Zahlen vom 6. März waren besser als erwartet (1,40 $ statt 1,25 $ Gewinn je Aktie), der Kurs stieg darauf um 9,0 %.", idea.reasons().getFirst().text());
        assertEquals(28, idea.points());
    }

    @Test void aJumpThatIsGoneAgainIsNoReason() {
        assertEquals(List.of(), find(report("1.25", "1.40"), SourceFixtures.stock(SourceFixtures.AMERICAN, 100, 109, 102)));
        assertEquals(List.of(), find(report("1.25", "1.40"), SourceFixtures.stock(SourceFixtures.AMERICAN, 100, 102, 103)), "der Kurs hat kaum geantwortet");
    }

    @Test void withoutAnExpectationTheJumpOnlySupports() {
        Candidate support = find(report(null, null), SourceFixtures.stock(SourceFixtures.AMERICAN, 100, 106, 106)).getFirst();
        assertEquals(Candidate.Role.SUPPORT, support.role());
        assertEquals("Nach den Zahlen vom 6. März stieg der Kurs um 6,0 %.", support.reasons().getFirst().text());
    }

    @Test void badFiguresSpeakAgainstEveryIdea() {
        Candidate warning = find(report("1.25", "0.90"), SourceFixtures.stock(SourceFixtures.AMERICAN, 100, 88, 87)).getFirst();
        assertEquals(List.of(), warning.reasons());
        assertEquals("Die Zahlen vom 6. März waren schlechter als erwartet (0,90 $ statt 1,25 $ Gewinn je Aktie), der Kurs reagierte mit −12,0 %.",
                warning.objections().getFirst().text());
        assertEquals(12, warning.objections().getFirst().points());
    }

    @Test void aGermanShareWithTheSameTickerIsAnotherCompany() {
        var german = new com.aresstack.aitrader.domain.ideas.IdeaSecurity("XX0000000017", "", "DMU", "Demo Mühlen AG", "EUR", "de", "");
        assertEquals(List.of(), find(report("1.25", "1.40"), SourceFixtures.stock(german, 100, 109, 108, 108)));
        assertEquals(1, find(report(EventSubject.company("", german.isin(), ""), FRIDAY, "1.25", "1.40"), SourceFixtures.stock(german, 109, 108, 108)).size(), "über die ISIN gehört sie dazu");
    }

    @Test void afterSomeWeeksAReportIsNoNewsAnyMore() {
        CalendarEntry old = report(EventSubject.company("DMU", "", ""), LocalDate.of(2026, 2, 16), "1.25", "1.40");
        double[] closes = new double[16];
        java.util.Arrays.fill(closes, 109);
        closes[0] = 100;
        assertEquals(List.of(), find(old, SourceFixtures.stock(SourceFixtures.AMERICAN, closes)));
    }
}
