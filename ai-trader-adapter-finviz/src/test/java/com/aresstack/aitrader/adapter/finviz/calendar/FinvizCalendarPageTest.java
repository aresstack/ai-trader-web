package com.aresstack.aitrader.adapter.finviz.calendar;

import com.aresstack.aitrader.adapter.finviz.calendar.FinvizCalendarPage.View;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FinvizCalendarPageTest {
    private static final EventSource SOURCE = new EventSource("Finviz", "https://finviz.com/calendar/earnings?dateFrom=2027-01-20", Instant.parse("2027-01-18T11:00:00Z"));

    @Test void reportDatesCarryThePhaseTheMarkerTimeStandsFor() {
        FinvizCalendarPage page = FinvizCalendarPage.read(Pages.earnings(1, 3,
                Pages.report("TSTA", "2027-01-20T08:30:00", false, "1.25", "1.31"),
                Pages.report("TSTB", "2027-01-20T16:30:00", false, "0.40", "null"),
                Pages.report("TSTC", "2027-01-20T12:00:00", true, "null", "null")), View.EARNINGS, SOURCE);
        assertEquals(3, page.events().size());
        assertEquals(3, page.totalPages());
        MarketEvent before = page.events().get(0);
        assertEquals(EventKind.EARNINGS_RELEASE, before.kind());
        assertEquals("TSTA", before.subject().symbol());
        assertEquals(LocalDate.of(2027, 1, 20), before.timing().date());
        assertEquals(MarketPhase.BEFORE_OPEN, before.timing().phase());
        // The time on the page only marks the phase; it is not handed on as the time of the report.
        assertNull(before.timing().exactTime());
        assertEquals(EventStatus.CONFIRMED, before.status());
        EventDetails.Earnings figures = (EventDetails.Earnings) before.details();
        assertEquals(0, new BigDecimal("1.25").compareTo(figures.epsEstimate()));
        assertEquals(0, new BigDecimal("1.31").compareTo(figures.epsActual()));
        assertEquals(0, new BigDecimal("250000000").compareTo(figures.revenueEstimate()));
        assertNull(figures.revenueActual());
        assertEquals(MarketPhase.AFTER_CLOSE, page.events().get(1).timing().phase());
        MarketEvent estimated = page.events().get(2);
        assertEquals(MarketPhase.UNKNOWN, estimated.timing().phase());
        assertEquals(EventStatus.ESTIMATED, estimated.status());
    }

    @Test void exDaysCarryOrdinaryPlusSpecialAmount() {
        FinvizCalendarPage page = FinvizCalendarPage.read(Pages.dividends(2, 4,
                Pages.exDay("TSTA", "2027-01-21", "0.25", "null"),
                Pages.exDay("TSTB", "2027-01-21", "0.10", "1.50")), View.DIVIDENDS, SOURCE);
        assertEquals(2, page.page());
        assertEquals(4, page.totalPages());
        MarketEvent plain = page.events().get(0);
        assertEquals(EventKind.EX_DIVIDEND, plain.kind());
        assertEquals(LocalDate.of(2027, 1, 21), plain.timing().date());
        assertEquals(0, new BigDecimal("0.25").compareTo(((EventDetails.Dividend) plain.details()).amount()));
        MarketEvent special = page.events().get(1);
        assertEquals(0, new BigDecimal("1.60").compareTo(((EventDetails.Dividend) special.details()).amount()));
        assertTrue(special.timing().rawText().contains("Sonderdividende"));
    }

    @Test void economicReleasesKeepNewYorkTimePeriodAndFigures() {
        FinvizCalendarPage page = FinvizCalendarPage.read(Pages.economic(List.of(
                Pages.release("Testindex Verbraucherpreise", "2027-01-19T08:30:00", "Dec", "3.1%", "2.9%", "3.0%", false),
                Pages.release("Testauktion", "2027-01-20T00:00:00", null, null, "$4.199 billion", null, true),
                "{\"event\":\"Ohne Datum\"}")), View.ECONOMIC, SOURCE);
        assertEquals(2, page.events().size());
        assertEquals(1, page.skipped());
        MarketEvent release = page.events().get(0);
        assertEquals(EventKind.ECONOMIC_RELEASE, release.kind());
        assertEquals(LocalTime.of(8, 30), release.timing().exactTime());
        // Without a date for the period it is the last December that had begun when the figure came out.
        assertEquals("Dec 2026", release.period());
        assertEquals("Jan 2027", FinvizCalendarPage.period("Jan", null, java.time.LocalDateTime.parse("2027-01-19T08:30:00")));
        assertEquals("Q4 2026", FinvizCalendarPage.period("Q4", null, java.time.LocalDateTime.parse("2027-01-19T11:00:00")));
        assertEquals("Q4 2026", FinvizCalendarPage.period("Q4", null, java.time.LocalDateTime.parse("2026-12-16T11:00:00")));
        assertEquals("Dec 2026", FinvizCalendarPage.period("Dec", java.time.LocalDateTime.parse("2026-12-31T00:00:00"), java.time.LocalDateTime.parse("2027-01-19T08:30:00")));
        assertEquals("Q3 2026", FinvizCalendarPage.period("Q3 2026", null, java.time.LocalDateTime.parse("2027-01-19T08:30:00")));
        assertEquals("", FinvizCalendarPage.period("", null, java.time.LocalDateTime.parse("2027-01-19T08:30:00")));
        EventDetails.Economic figures = (EventDetails.Economic) release.details();
        assertEquals("Testindex Verbraucherpreise", figures.title());
        assertEquals("Dec 2026", figures.consensus().period());
        assertEquals("Nov 2026", figures.previous().period(), "the value called previous is the one of the month before");
        assertEquals(0, new BigDecimal("3.1").compareTo(figures.actual().value()));
        assertEquals("%", figures.actual().unit());
        assertEquals(0, new BigDecimal("3.0").compareTo(figures.consensus().value()));
        MarketEvent allDay = page.events().get(1);
        assertNull(allDay.timing().exactTime());
        EventDetails.Economic auction = (EventDetails.Economic) allDay.details();
        assertEquals(0, new BigDecimal("4.199").compareTo(auction.previous().value()));
        assertNull(auction.actual());
    }

    @Test void thePeriodBeforeIsNamedOnlyWhenItIsCertain() {
        assertEquals("Dec 2026", FinvizCalendarPage.before("Jan 2027"));
        assertEquals("Q3 2026", FinvizCalendarPage.before("Q4 2026"));
        assertEquals("Q4 2025", FinvizCalendarPage.before("Q1 2026"));
        assertEquals("", FinvizCalendarPage.before("12/26 2026"), "a week");
        assertEquals("", FinvizCalendarPage.before("Dec/26 2026"));
        assertEquals("", FinvizCalendarPage.before(""));
    }

    @Test void aPageWithoutTheDataBlockIsRefusedInsteadOfReadAsEmpty() {
        assertThrows(IllegalStateException.class, () -> FinvizCalendarPage.read("<html><body>Wartung</body></html>", View.EARNINGS, SOURCE));
        assertThrows(IllegalStateException.class, () -> FinvizCalendarPage.read(Pages.page("earnings", "\"other\":{}"), View.EARNINGS, SOURCE));
        // A day without rows is a proper answer.
        assertEquals(0, FinvizCalendarPage.read(Pages.earnings(1, 1), View.EARNINGS, SOURCE).events().size());
    }
}
