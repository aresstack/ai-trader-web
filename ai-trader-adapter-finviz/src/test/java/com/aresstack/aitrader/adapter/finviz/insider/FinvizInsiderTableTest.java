package com.aresstack.aitrader.adapter.finviz.insider;

import com.aresstack.aitrader.application.insider.InsiderLedger;
import com.aresstack.aitrader.domain.insider.InsiderSummary;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic table in the shape of a browser copy; persons and numbers are invented. */
class FinvizInsiderTableTest {
    private static final Instant NOW = Instant.parse("2026-12-22T15:00:00Z");
    private static final String HTML = """
            <table>
              <tr><th>Insider Trading</th><th>Relationship</th><th>Date</th><th>Transaction</th><th>Cost</th><th>#Shares</th><th>Value ($)</th><th>#Shares Total</th><th>SEC Form 4</th></tr>
              <tr><td>Test Person A</td><td>Director</td><td>Dec 17 '26</td><td>Buy</td><td>10.00</td><td>100</td><td>1,000</td><td>1,100</td>
                  <td><a href="https://www.sec.gov/Archives/edgar/data/999001/000099900126000002/xslF345X05/form4.xml">Dec 18 04:31 PM</a></td></tr>
              <tr><td>Test Person A</td><td>Director</td><td>Dec 18 '26</td><td>Buy</td><td>11.00</td><td>50</td><td>550</td><td>1,150</td>
                  <td><a href="https://www.sec.gov/Archives/edgar/data/999001/000099900126000002/xslF345X05/form4.xml">Dec 18 04:31 PM</a></td></tr>
              <tr><td>Test Person B</td><td>Chief Test Officer</td><td>Dec 17 '26</td><td>Option Exercise</td><td>5.00</td><td>1,000</td><td>5,000</td><td>3,000</td>
                  <td><a href="https://www.sec.gov/Archives/edgar/data/999001/000099900126000003/xslF345X05/form4.xml">Dec 19 05:02 PM</a></td></tr>
              <tr><td>Test Person C</td><td>Officer</td><td>Dec 21 '26</td><td>Proposed Sale</td><td>11.00</td><td>400</td><td>4,400</td><td></td>
                  <td><a href="https://www.sec.gov/Archives/edgar/data/999001/000099900126000004/xsl144X01/primary_doc.xml">Dec 21 03:00 PM</a></td></tr>
              <tr><td>Test Person D</td><td>Officer</td><td>Dec 21 '26</td><td>Something New</td><td></td><td>7</td><td></td><td></td><td></td></tr>
            </table>
            """;

    /** T12 on a copied table. */
    @Test void aCopiedTableGivesOneBuyerAndNoExecutedSale() {
        List<InsiderTransaction> lines = FinvizInsiderTable.read(HTML, null, "DEMO", NOW);
        assertEquals(5, lines.size());
        InsiderTransaction first = lines.get(0);
        assertEquals("0000999001-26-000002", first.filingId(), "same id as the original report at the SEC");
        assertEquals(1, first.line());
        assertEquals(2, lines.get(1).line(), "lines of one report are kept apart");
        assertEquals(LocalDate.of(2026, 12, 17), first.transactionDate());
        assertEquals(Instant.parse("2026-12-18T21:31:00Z"), first.publishedAt());
        assertEquals(0, new BigDecimal("1000").compareTo(first.value()));
        assertEquals(0, new BigDecimal("1100").compareTo(first.sharesAfter()));
        assertTrue(first.sourceUrl().contains("sec.gov"));
        assertEquals(InsiderTransactionType.UNKNOWN, lines.get(4).type());
        assertEquals("Something New", lines.get(4).code());
        assertEquals(NOW, lines.get(4).publishedAt(), "without a stated publication the line is public from the copy on");

        InsiderSummary summary = new InsiderLedger(lines).summary(null, null, null);
        assertEquals(List.of("Test Person A"), summary.buyers());
        assertEquals(0, summary.sales());
        assertEquals(1, summary.plannedSales());
        assertEquals(1, summary.optionExercises());
        assertEquals(1, summary.unknown());
    }

    @Test void plainTextWithTabsWorksWithoutLinksAndAForeignTableIsRefused() {
        String text = "Ticker\tOwner\tRelationship\tDate\tTransaction\tCost\t#Shares\tValue ($)\t#Shares Total\tSEC Form 4\n"
                + "DEMO\tTest Person A\tDirector\tDec 17 '26\tSale\t10.00\t100\t1,000\t900\tDec 18 04:31 PM\n";
        List<InsiderTransaction> lines = FinvizInsiderTable.read(null, text, "OTHER", NOW);
        assertEquals("DEMO", lines.get(0).symbol(), "the ticker column wins over the selected symbol");
        assertEquals(InsiderTransactionType.SALE, lines.get(0).type());
        assertTrue(lines.get(0).filingId().startsWith("finviz:"));
        assertThrows(IllegalArgumentException.class, () -> FinvizInsiderTable.read(null, "Ticker\tPrice\nDEMO\t1\n", "DEMO", NOW));
    }
}
