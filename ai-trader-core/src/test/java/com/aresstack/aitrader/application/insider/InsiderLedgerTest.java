package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderSummary;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic reports only: persons, issuer and numbers are invented. */
class InsiderLedgerTest {
    private static final LocalDate DAY = LocalDate.of(2026, 3, 2);
    private static final Instant PUBLISHED = Instant.parse("2026-03-03T21:30:00Z");

    private static InsiderTransaction line(String filing, int line, String person, InsiderTransactionType type, String code,
                                           String shares, String price, LocalDate day, Instant published) {
        return new InsiderTransaction(filing, line, "DEMO", person, "", "Director", type, code,
                shares == null ? null : new BigDecimal(shares), price == null ? null : new BigDecimal(price), null, "USD",
                null, day, published, "https://reports.example.test/" + filing, false, null, false);
    }

    /** T12: two purchases of one person, an option exercise and a planned sale give one buyer and no executed sale. */
    @Test void twoPurchasesOfOnePersonAnExerciseAndAPlannedSaleGiveOneBuyerAndNoSale() {
        InsiderLedger ledger = new InsiderLedger(List.of(
                line("F1", 1, "Test Person A", InsiderTransactionType.PURCHASE, "P", "100", "10.00", DAY, PUBLISHED),
                line("F2", 1, "TEST PERSON A", InsiderTransactionType.PURCHASE, "P", "50", "11.00", DAY.plusDays(1), PUBLISHED.plusSeconds(86_400)),
                line("F3", 1, "Test Person B", InsiderTransactionType.OPTION_EXERCISE, "M", "1000", "5.00", DAY, PUBLISHED),
                line("F4", 1, "Test Person C", InsiderTransactionType.PLANNED_SALE, "Form 144", "400", null, DAY.plusDays(2), PUBLISHED)));
        InsiderSummary summary = ledger.summary(DAY.minusDays(30), DAY.plusDays(30), null);
        assertEquals(List.of("Test Person A"), summary.buyers(), "persons are counted, not lines");
        assertEquals(2, summary.purchases());
        assertFalse(summary.severalBuyers());
        assertEquals(0, summary.sales(), "an announced sale is no execution");
        assertTrue(summary.sellers().isEmpty());
        assertEquals(1, summary.plannedSales());
        assertEquals(1, summary.optionExercises(), "an exercise is no purchase of its own");
        assertEquals(4, ledger.records().size(), "every line stays visible");
    }

    @Test void severalDifferentBuyersAreHighlightedOnlyInsideThePeriod() {
        InsiderLedger ledger = new InsiderLedger(List.of(
                line("F1", 1, "Test Person A", InsiderTransactionType.PURCHASE, "P", "100", "10.00", DAY, PUBLISHED),
                line("F2", 1, "Test Person B", InsiderTransactionType.PURCHASE, "P", "100", "10.00", DAY.minusDays(60), PUBLISHED.minusSeconds(60 * 86_400L))));
        assertTrue(ledger.summary(null, null, null).severalBuyers());
        assertFalse(ledger.summary(DAY.minusDays(7), DAY, null).severalBuyers());
    }

    /** T13: a report published three days later is missing in the historical view of the transaction day. */
    @Test void aReportPublishedThreeDaysLaterIsMissingOnTheTransactionDay() {
        Instant threeDaysLater = DAY.plusDays(3).atTime(21, 0).toInstant(ZoneOffset.UTC);
        InsiderLedger ledger = new InsiderLedger(List.of(
                line("F1", 1, "Test Person A", InsiderTransactionType.PURCHASE, "P", "100", "10.00", DAY, threeDaysLater)));
        Instant endOfTransactionDay = DAY.atTime(23, 59).toInstant(ZoneOffset.UTC);
        assertTrue(ledger.records(endOfTransactionDay).isEmpty());
        assertTrue(ledger.summary(null, null, endOfTransactionDay).buyers().isEmpty());
        assertTrue(ledger.records(threeDaysLater.minusSeconds(1)).isEmpty());
        assertEquals(1, ledger.records(threeDaysLater).size(), "visible from the moment of publication");
        assertEquals(1, ledger.summary(null, null, threeDaysLater).buyers().size());
    }

    @Test void aCorrectionBecomesTheCurrentVersionOnlyOnceItIsPublic() {
        InsiderTransaction original = line("F1", 1, "Test Person A", InsiderTransactionType.PURCHASE, "P", "100", "10.00", DAY, PUBLISHED);
        Instant later = PUBLISHED.plusSeconds(5 * 86_400L);
        InsiderTransaction corrected = new InsiderTransaction("F1A", 1, "DEMO", "Test Person A", "", "Director",
                InsiderTransactionType.PURCHASE, "P", new BigDecimal("1000"), new BigDecimal("10.00"), null, "USD", null, DAY,
                later, "https://reports.example.test/F1A", true, LocalDate.of(2026, 3, 3), false);
        InsiderLedger ledger = new InsiderLedger(List.of(corrected, original));

        List<InsiderRecord> before = ledger.records(later.minusSeconds(1));
        assertEquals(1, before.size());
        assertEquals(0, new BigDecimal("100").compareTo(before.get(0).current().shares()));
        assertEquals(1, before.get(0).version());

        List<InsiderRecord> after = ledger.records();
        assertEquals(1, after.size(), "the corrected line replaces the original instead of doubling it");
        assertEquals(0, new BigDecimal("1000").compareTo(after.get(0).current().shares()));
        assertEquals(2, after.get(0).version());
        assertEquals("F1", after.get(0).earlier().get(0).filingId(), "the original stays readable");
        assertEquals(later, after.get(0).correctedAt());
        assertEquals(1, ledger.summary(null, null, null).purchases());
    }

    @Test void aCorrectionWithoutItsOriginalIsShownAndMarked() {
        InsiderTransaction corrected = new InsiderTransaction("F9A", 1, "DEMO", "Test Person A", "", "", InsiderTransactionType.SALE,
                "S", BigDecimal.TEN, BigDecimal.ONE, null, "USD", null, DAY, PUBLISHED, "", true, LocalDate.of(2025, 1, 1), false);
        InsiderRecord record = new InsiderLedger(List.of(corrected)).records().get(0);
        assertTrue(record.originalMissing());
        assertEquals(1, record.version());
    }

    @Test void valueIsComputedOnlyFromStatedSharesAndPriceAndUnknownCodesStayOpen() {
        InsiderTransaction priced = line("F1", 1, "Test Person A", InsiderTransactionType.PURCHASE, "P", "100", "10.50", DAY, PUBLISHED);
        assertEquals(0, new BigDecimal("1050.00").compareTo(priced.value()));
        InsiderTransaction unpriced = line("F2", 1, "Test Person A", InsiderTransactionType.GRANT, "A", "100", "0", DAY, PUBLISHED);
        assertNull(unpriced.value());
        InsiderTransaction unknown = line("F3", 1, "Test Person A", null, "ZZ", "1", null, DAY, PUBLISHED);
        assertEquals(InsiderTransactionType.UNKNOWN, unknown.type());
        assertEquals(1, new InsiderLedger(List.of(unknown)).summary(null, null, null).unknown());
    }

    @Test void failingSourceKeepsTheLastValidListAndWithoutSymbolNothingIsAsked() {
        AtomicInteger calls = new AtomicInteger();
        boolean[] fail = {false};
        InsiderTradesPort port = new InsiderTradesPort() {
            @Override public String provider() { return "test"; }
            @Override public String label() { return "Testquelle"; }
            @Override public List<InsiderTransaction> load(String symbol, java.util.Set<String> known) {
                calls.incrementAndGet();
                if (fail[0]) throw new IllegalStateException("HTTP 503");
                return List.of(line("F1", 1, "Test Person A", InsiderTransactionType.PURCHASE, "P", "1", "1", DAY, PUBLISHED));
            }
        };
        Instrument demo = new Instrument("DEMO1", "Demo AG", "TST", "USD");
        InsiderTrades unassigned = new InsiderTrades(port, null, null, Clock.systemUTC(), Duration.ZERO);
        assertEquals(NewsSourceState.Status.OFF, unassigned.load(demo, false).state().status());
        assertEquals(0, calls.get(), "no symbol, no request");

        InsiderTrades trades = new InsiderTrades(port, null, instrument -> new SymbolMatch("DEMO", true, "Test"),
                Clock.systemUTC(), Duration.ZERO);
        assertEquals(NewsSourceState.Status.OK, trades.load(demo, false).state().status());
        fail[0] = true;
        InsiderTrades.Result stale = trades.load(demo, true);
        assertEquals(NewsSourceState.Status.STALE, stale.state().status());
        assertEquals(1, stale.ledger().records().size());
        assertEquals("HTTP 503", stale.state().message());
    }
}
