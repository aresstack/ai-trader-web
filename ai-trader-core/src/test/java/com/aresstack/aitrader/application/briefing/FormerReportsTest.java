package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.briefing.ReportReactions.Surprise;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.MarketPhase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.OptionalDouble;

import static com.aresstack.aitrader.application.briefing.Samples.bars;
import static com.aresstack.aitrader.application.briefing.Samples.earnings;
import static com.aresstack.aitrader.application.briefing.Samples.entry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the page says about the last reports: gathered by the calendar's service, completed by what the page itself knows. */
class FormerReportsTest {
    private static final Instant NOW = Instant.parse("2026-02-09T21:30:00Z");
    /** A Thursday; the price answers on Friday with minus ten percent. */
    private static final LocalDate REPORT = LocalDate.of(2026, 2, 5);
    private static final BriefingFacts PRICES = BriefingFacts.none().with(BriefingFacts.PRICES,
            Market.series(Market.CHIP, "Demo Chip Corp", "USD", bars(LocalDate.of(2026, 2, 9), 100, 100, 102, 91.8, 90)), NOW);

    private static StockBriefing page(BriefingFacts facts) {
        return StockBriefing.of(Subject.of(Market.share(Market.CHIP, "Demo Chip Corp"), null, Market.MAP), facts, null, NOW);
    }

    private static CalendarEntry result(LocalDate day) {
        return entry(EventKind.EARNINGS_RELEASE, day, MarketPhase.AFTER_CLOSE, EventStatus.CONFIRMED, earnings("1.00", "1.20"));
    }

    private static PastReport gathered(LocalDate day, String expected, String actual, Double move) {
        EventDetails.Earnings figures = expected == null ? null : (EventDetails.Earnings) earnings(expected, actual);
        return new PastReport(day, MarketPhase.AFTER_CLOSE, "", figures, ReportReactions.surprise(figures), move == null ? OptionalDouble.empty() : OptionalDouble.of(move),
                move == null ? null : day.plusDays(1), false, "https://example.org/" + day);
    }

    private static BriefingFacts gathered(PastReport... reports) {
        return PRICES.with(BriefingFacts.REPORTS, new EarningsRecord(EventSubject.company("DMO", Market.CHIP, "Demo Chip Corp"), List.of(reports), "", NOW), NOW);
    }

    @Test void untilTheyAreGatheredTheCalendarAndThePricesTellThem() {
        StockBriefing page = page(PRICES.with(BriefingFacts.CALENDAR, List.of(result(REPORT)), NOW));
        PastReport report = page.earnings().reports().getFirst();
        assertEquals(-10, report.reaction().orElseThrow(), 1e-9);
        assertEquals("Der Gewinn je Aktie lag mit 1,20 $ über den erwarteten 1,00 $. Der Kurs fiel danach um 10 %, obwohl das Ergebnis besser war als erwartet.", report.sentence());
        assertEquals(1, page.reactions().beats());
    }

    @Test void olderOnesThanThePricesOfThePageKeepTheirMove() {
        StockBriefing page = page(gathered(gathered(LocalDate.of(2025, 11, 6), "0.90", "0.80", 4.0), gathered(LocalDate.of(2025, 8, 7), "0.80", "0.90", -2.0),
                gathered(LocalDate.of(2025, 5, 8), "0.70", "0.80", 3.0)).with(BriefingFacts.CALENDAR, List.of(result(REPORT)), NOW));
        assertEquals(List.of(-10.0, 4.0, -2.0, 3.0), page.reactions().reactions().stream().map(move -> Math.round(move.percent() * 10) / 10.0).toList());
        assertEquals(REPORT, page.earnings().reports().getFirst().day(), "what the calendar has told since stands first");
        assertEquals("Üblich nach Zahlen: ±3,5 %, 2 von 4 Mal nach oben", page.reactions().text());
        assertEquals("https://example.org/2025-11-06", page.releases().get(1).link());
    }

    @Test void theNewestOneIsAnsweredByThePricesOfThePage() {
        StockBriefing page = page(gathered(gathered(REPORT, "1.00", "0.90", null)));
        assertEquals(-10, page.earnings().last().orElseThrow(), 1e-9);
        assertEquals(LocalDate.of(2026, 2, 6), page.reactions().reactions().getFirst().session());
    }

    @Test void theResultOfThisEveningNeedNotWaitUntilTheyAreGatheredAgain() {
        PastReport early = gathered(REPORT, null, null, null);
        assertFalse(early.published());
        PastReport report = page(gathered(early).with(BriefingFacts.CALENDAR, List.of(result(REPORT.plusDays(1))), NOW)).earnings().reports().getFirst();
        assertEquals(REPORT, report.day(), "the directory knows the day better than the calendar");
        assertEquals(Surprise.BETTER, report.surprise());
        assertEquals("https://example.org/2026-02-05", report.link());
    }

    @Test void aDayWithoutAResultAndWithoutAMoveIsNoReport() {
        CalendarEntry tonight = entry(EventKind.EARNINGS_RELEASE, LocalDate.of(2026, 2, 9), MarketPhase.AFTER_CLOSE, EventStatus.CONFIRMED, earnings("1.10", null));
        StockBriefing page = page(PRICES.with(BriefingFacts.CALENDAR, List.of(tonight), NOW));
        assertTrue(page.earnings().reports().isEmpty());
        assertEquals(LocalDate.of(2026, 2, 9), page.dates().dates().getFirst().day(), "it is the next one");
    }

    @Test void anIndexReportsNothing() {
        Subject index = Subject.of(new Instrument("SPX", "S&P 500", "", "PKT", Market.SP500, "", BigDecimal.ONE, List.of(), "", "Index", ""), null, Market.MAP);
        StockBriefing page = StockBriefing.of(index, PRICES.with(BriefingFacts.CALENDAR, List.of(result(REPORT)), NOW), null, NOW);
        assertTrue(page.earnings().reports().isEmpty(), "the calendar of an index lists the reports of its members");
    }
}
