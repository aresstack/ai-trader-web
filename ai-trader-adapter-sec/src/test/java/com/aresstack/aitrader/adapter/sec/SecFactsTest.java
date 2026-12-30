package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.adapter.sec.SecFacts.Fact;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** What counts of the values a company filed; company and numbers are invented. */
class SecFactsTest {
    private static final String START = "2025-01-01";
    private static final String END = "2025-12-31";

    private static SecFacts read(Facts filed) {
        SecFacts facts = new SecFacts(Set.of("NetIncomeLoss", "EarningsPerShareDiluted", "CommonStockDividendsPerShareDeclared"));
        facts.add(filed.body(), filing -> true);
        return facts;
    }

    private static Fact stated(SecFacts facts, String tag, String unit) {
        return facts.stated(List.of(tag), unit, LocalDate.parse(START), LocalDate.parse(END));
    }

    @Test void theInvitationToTheShareholdersMeetingIsNoReport() {
        SecFacts facts = read(new Facts().report("10-K", 2025, "FY", "2026-02-20").sum("NetIncomeLoss", START, END, 4_000_000_000L)
                .report("DEF 14A", 2025, "FY", "2026-03-30").sum("NetIncomeLoss", START, END, 4_000)
                .report("PRE 14C", 2025, "FY", "2026-04-02").sum("NetIncomeLoss", START, END, 4_000_000));
        assertEquals("4000000000", stated(facts, "NetIncomeLoss", "USD").value().toPlainString(), "it repeats the profit in millions without saying so");
        assertEquals(1, facts.of("NetIncomeLoss", "USD").size());
    }

    @Test void aRestatementThatOnlyLosesOrGainsThousandsDoesNotCount() {
        SecFacts facts = read(new Facts().report("10-K", 2025, "FY", "2026-02-20")
                .sum("NetIncomeLoss", START, END, 4_000_000_000L).each("EarningsPerShareDiluted", START, END, "4.00")
                .report("10-K", 2026, "FY", "2027-02-20")
                .sum("NetIncomeLoss", START, END, 4_000_000).each("EarningsPerShareDiluted", START, END, "4000"));
        assertEquals("4000000000", stated(facts, "NetIncomeLoss", "USD").value().toPlainString(), "an amount is right with the thousands");
        assertEquals("4.00", stated(facts, "EarningsPerShareDiluted", "USD/shares").value().toPlainString(), "an amount per share without them");
    }

    @Test void aRealCorrectionCountsAndAQuarterlyReportCorrectsNoWholeYear() {
        Facts filed = new Facts().report("10-K", 2025, "FY", "2026-02-20").sum("NetIncomeLoss", START, END, 4_000_000_000L)
                .report("10-Q", 2026, "Q1", "2026-05-04").sum("NetIncomeLoss", START, END, 900_000_000);
        assertEquals("4000000000", stated(read(filed), "NetIncomeLoss", "USD").value().toPlainString());
        filed.report("10-K", 2026, "FY", "2027-02-20").sum("NetIncomeLoss", START, END, 3_700_000_000L);
        SecFacts facts = read(filed);
        assertEquals("3700000000", stated(facts, "NetIncomeLoss", "USD").value().toPlainString());
        assertEquals("4000000000", facts.stated(List.of("NetIncomeLoss"), "USD", LocalDate.parse(START), LocalDate.parse(END), LocalDate.of(2026, 12, 31))
                .value().toPlainString(), "as it was known before the correction");
    }

    @Test void nobodyPaysAThousandDollarsPerShare() {
        SecFacts facts = read(new Facts().report("10-K", 2025, "FY", "2026-02-20").each("CommonStockDividendsPerShareDeclared", START, END, "1250"));
        assertNull(stated(facts, "CommonStockDividendsPerShareDeclared", "USD/shares"));
    }

    @Test void readsOnlyTheReportsAskedFor() {
        SecFacts facts = new SecFacts(Set.of("NetIncomeLoss"));
        facts.add(new Facts().report("10-K", 2025, "FY", "2026-02-20").sum("NetIncomeLoss", START, END, 1)
                .report("10-Q", 2026, "Q1", "2026-05-04").sum("NetIncomeLoss", "2026-01-01", "2026-03-31", 2).body(), Facts.filing("10-Q", "2026-05-04")::equals);
        assertEquals(List.of(LocalDate.of(2026, 3, 31)), facts.of("NetIncomeLoss", "USD").stream().map(Fact::end).toList());
        assertEquals("Demo Test Corp", facts.companyName());
    }
}
