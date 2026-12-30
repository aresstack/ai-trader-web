package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import com.aresstack.aitrader.domain.TradeTick;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** How single trades are told: the same words in the window and from an advisor. */
class TradeTextTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** A Wednesday, eleven o'clock in Germany. */
    private static final Instant NOW = Instant.parse("2026-01-14T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 1, 14);
    private static final Listing XETRA = new Listing(new ListingId("DEMO.ETR"), "DEMO", "ETR", "Demo Xetra", "EUR", null);

    @Test void theChoiceNamesTheTradingDayThatIsMeant() {
        assertEquals("10 Minuten", TradeText.period(TimeAndSalesWindow.TEN_MINUTES, TODAY, NOW, BERLIN));
        assertEquals("Heute", TradeText.period(TimeAndSalesWindow.TODAY, TODAY, NOW, BERLIN));
        assertEquals("Gestern", TradeText.period(TimeAndSalesWindow.TODAY, TODAY.minusDays(1), NOW, BERLIN), "before the opening");
        assertEquals("Freitag", TradeText.period(TimeAndSalesWindow.TODAY, LocalDate.of(2026, 1, 9), NOW, BERLIN), "after some days without trading");
        assertEquals("Am 23.12.", TradeText.period(TimeAndSalesWindow.TODAY, LocalDate.of(2025, 12, 23), NOW, BERLIN));
        assertEquals("Seit gestern", TradeText.period(TimeAndSalesWindow.SINCE_YESTERDAY, TODAY.minusDays(1), NOW, BERLIN));
        assertEquals("Seit Freitag", TradeText.period(TimeAndSalesWindow.SINCE_YESTERDAY, LocalDate.of(2026, 1, 9), NOW, BERLIN));
        assertEquals("Seit dem 23.12.", TradeText.period(TimeAndSalesWindow.SINCE_YESTERDAY, LocalDate.of(2025, 12, 23), NOW, BERLIN));
    }

    @Test void theCountSaysWhatIsShownAndWhereTheListBegins() {
        TimeAndSalesView view = view(2000, "2026-01-14T09:30:00Z 100 40", "2026-01-14T09:31:00Z 101 60");
        Instant from = Instant.parse("2026-01-13T23:00:00Z");
        assertEquals("2 Umsätze, 100 Stück", TradeText.count(view, 2, "Heute", from, NOW, BERLIN));
        assertEquals("1 von 2 Umsätzen", TradeText.count(view, 1, "Heute", from, NOW, BERLIN));
        // Nobody has traded today, so the last trades before are shown.
        TimeAndSalesView before = view(2000, "2026-01-12T09:30:00Z 100 40");
        assertEquals("Heute noch keine, davor 1 Umsatz, 40 Stück", TradeText.count(before, 1, "Heute", from, NOW, BERLIN));
        assertEquals("Gestern keine, davor 1 Umsatz, 40 Stück", TradeText.count(before, 1, "Gestern", from, NOW, BERLIN));
        // The provider sends no more than two at once: the older ones are missing.
        assertEquals("Seit 10:30: 2 Umsätze, 100 Stück", TradeText.count(view(2, "2026-01-14T09:30:00Z 100 40", "2026-01-14T09:31:00Z 101 60"), 2, "Heute", from, NOW, BERLIN));
        assertEquals("1 Umsatz", TradeText.count(view(2000, "2026-01-14T09:30:00Z 100 0"), 1, "Heute", from, NOW, BERLIN), "without pieces only the price is known");
    }

    @Test void oneTradeInWords() {
        TimeAndSalesView.Row row = view(2000, "2026-01-14T09:30:00Z 101.6 500").rows().getFirst();
        assertEquals("500 Stück zu 101,60 €, zusammen 50.800,00 €", TradeText.trade(row, "EUR"));
        assertEquals("Umsatz 10:30 · 500 Stück", TradeText.mark(row, NOW, BERLIN));
        assertEquals("10:30:00", TradeText.time(row.time(), NOW, BERLIN));
        assertEquals("14.01. 10:30:00", TradeText.time(row.time(), NOW.plusSeconds(86_400), BERLIN));
        assertEquals("Zuletzt gehandelt: 1,24 € am 17.12. um 14:03", TradeText.lastTrade(new BigDecimal("1.24"), "EUR", Instant.parse("2025-12-17T13:03:00Z"), NOW, BERLIN));
    }

    @Test void largeIsMeasuredByWhatIsUsualHere() {
        List<String> trades = new ArrayList<>();
        for (int k = 0; k < 40; k++) trades.add("2026-01-14T09:" + (10 + k) + ":00Z 100 " + (50 + k % 5 * 10));
        trades.add("2026-01-14T09:55:00Z 100 900");
        TimeAndSalesView view = view(2000, trades.toArray(String[]::new));
        assertEquals(Optional.of("Groß heißt hier: ab 350 Stück. Üblich sind 70."), TradeText.large(view));
        assertEquals(1, view.rows(TradeFilter.LARGE).size());
        assertEquals(Optional.empty(), TradeText.large(view(2000, "2026-01-14T09:30:00Z 100 40")), "one trade tells nothing about what is usual");
    }

    @Test void aTradeWithItsTimeAndSideIsOneLineOfAnAdvisor() {
        List<TimeAndSalesView.Row> rows = view(2000, "2026-01-14T09:29:00Z 101.5 10", "2026-01-14T09:30:00Z 101.6 500", "2026-01-14T09:31:05Z 101.5 40").rows();
        assertEquals("10:31:05, Verkauf: 40 Stück zu 101,50 €, zusammen 4.060,00 €", TradeText.told(rows.getFirst(), "EUR", NOW, BERLIN));
        assertEquals("10:30:00, Kauf: 500 Stück zu 101,60 €, zusammen 50.800,00 €", TradeText.told(rows.get(1), "EUR", NOW, BERLIN));
        assertEquals("10:29:00: 10 Stück zu 101,50 €, zusammen 1.015,00 €", TradeText.told(rows.getLast(), "EUR", NOW, BERLIN), "nobody knows the side of the first one");

        assertEquals("Kein Umsatz war auffällig groß.", TradeText.largeOnes(List.of(), "EUR"));
        assertEquals("1 Umsatz war auffällig groß, ein Verkauf: 40 Stück für 4.060 €.", TradeText.largeOnes(rows.subList(0, 1), "EUR"));
        assertEquals("1 Umsatz war auffällig groß: 10 Stück für 1.015 €.", TradeText.largeOnes(rows.subList(2, 3), "EUR"));
        assertEquals("3 Umsätze waren auffällig groß, 1 Kauf und 1 Verkauf: zusammen 550 Stück für 55.875 €.", TradeText.largeOnes(rows, "EUR"));
    }

    @Test void anEmptyListSaysWhetherNobodyTradesOrNobodyReports() {
        assertEquals("In der letzten Woche wurde hier nichts gehandelt.", TradeText.nothing(TimeAndSalesWindow.TODAY, null, NOW));
        assertEquals("In der letzten Woche wurde hier nichts gehandelt.", TradeText.nothing(TimeAndSalesWindow.TODAY, NOW.minusSeconds(9 * 86_400), NOW));
        assertEquals("In den letzten 10 Minuten wurde hier nichts gehandelt.", TradeText.nothing(TimeAndSalesWindow.TEN_MINUTES, NOW.minusSeconds(900), NOW));
        assertEquals("In der letzten Stunde wurde hier nichts gehandelt.", TradeText.nothing(TimeAndSalesWindow.SIXTY_MINUTES, NOW.minusSeconds(4000), NOW));
        // The quote knows of a trade that the list should hold.
        assertEquals("Einzelne Umsätze liefert der Broker für diesen Handelsplatz nicht.", TradeText.nothing(TimeAndSalesWindow.SIXTY_MINUTES, NOW.minusSeconds(900), NOW));
        assertEquals("Einzelne Umsätze liefert der Broker für diesen Handelsplatz nicht.", TradeText.nothing(TimeAndSalesWindow.TODAY, NOW.minusSeconds(86_400), NOW));

        assertEquals("Was der Emittent verkauft, veröffentlicht er nicht.", TradeText.unpublished(true, "Musterbank"));
        assertEquals("Geschäfte mit Musterbank werden nicht veröffentlicht.", TradeText.unpublished(false, "Musterbank"));
    }

    @Test void theSameNumberIsTheSameFilter() {
        assertEquals(TradeFilter.from(new BigDecimal("1000")), TradeFilter.from(new BigDecimal("1000.00")));
        assertEquals("1000", TradeFilter.from(new BigDecimal("1E+3")).minimum().toPlainString());
        assertEquals(TradeFilter.ALL, TradeFilter.from(new BigDecimal("0.0")));
    }

    private static TimeAndSalesView view(int limit, String... trades) {
        List<TradeTick> ticks = Arrays.stream(trades).map(line -> line.split(" "))
                .map(line -> new TradeTick(Instant.parse(line[0]), new BigDecimal(line[1]), new BigDecimal(line[2]))).toList();
        return TimeAndSalesProjection.project(new TickHistorySnapshot(XETRA, new TickHistoryRequest(Instant.parse("2026-01-13T23:00:00Z"), limit), ticks, 0, NOW), new QuoteTrail());
    }
}
