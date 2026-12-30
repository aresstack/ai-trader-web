package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.domain.research.screener.StockFigures;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Twelve months, growth, shares and dividends out of the SEC's answers "one figure, one period, all companies". */
class SecMarketFiguresTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2031-03-10T12:00:00Z"), ZoneOffset.UTC);
    /** A real company number is needed to be found by ISIN; every amount below is invented. */
    private static final String ISIN = "US67066G1040", CIK = "1045810";
    private static final Pattern FRAME = Pattern.compile(".*/frames/([^/]+)/([^/]+)/([^/]+)/([^/]+)\\.json");

    private final Map<String, String> facts = new HashMap<>();
    private final List<String> asked = new ArrayList<>();
    private int status = 200;

    private void fact(String concept, String period, String start, String end, double value) {
        String fact = "{\"accn\":\"0\",\"cik\":" + CIK + ",\"entityName\":\"X\",\"loc\":\"US-CA\"," + (start == null ? "" : "\"start\":\"" + start + "\",")
                + "\"end\":\"" + end + "\",\"val\":" + value + "}";
        String other = "{\"accn\":\"0\",\"cik\":999,\"entityName\":\"Y\",\"loc\":{\"a\":[1,2]},\"start\":\"2030-01-01\",\"end\":\"2030-03-31\",\"val\":7}";
        facts.merge(concept + "/" + period, other + "," + fact, (old, added) -> old + "," + added);
    }

    private SecMarketFigures figures() {
        return new SecMarketFigures(address -> {
            Matcher frame = FRAME.matcher(address.toString());
            assertTrue(frame.matches(), address.toString());
            String key = frame.group(2) + "/" + frame.group(4);
            asked.add(key);
            if (status != 200) return new SecHttp.Response(status, "");
            String body = facts.get(key);
            return body == null ? new SecHttp.Response(404, "") : new SecHttp.Response(200, "{\"taxonomy\":\"" + frame.group(1) + "\",\"tag\":\"x\",\"data\":[" + body + "]}");
        }, CLOCK);
    }

    private void quarters(String concept, double... values) {
        String[][] periods = {{"CY2029Q4", "2029-10-01", "2029-12-31"}, {"CY2030Q1", "2030-01-01", "2030-03-31"}, {"CY2030Q2", "2030-04-01", "2030-06-30"},
                {"CY2030Q3", "2030-07-01", "2030-09-30"}};
        for (int i = 0; i < values.length; i++) if (!Double.isNaN(values[i])) fact(concept, periods[i][0], periods[i][1], periods[i][2], values[i]);
    }

    private StockFigures load() {
        return figures().load(List.of(ISIN)).get(ISIN);
    }

    @Test void theFourthQuarterIsTheYearWithoutTheOtherThree() {
        quarters("NetIncomeLoss", 80e6, 100e6, 110e6, 120e6);
        fact("NetIncomeLoss", "CY2030", "2030-01-01", "2030-12-31", 450e6);
        quarters("Revenues", 700e6, 800e6, 900e6, 1000e6);
        fact("Revenues", "CY2030", "2030-01-01", "2030-12-31", 3850e6);
        fact("EntityCommonStockSharesOutstanding", "CY2031Q1I", null, "2031-02-20", 50e6);
        fact("StockholdersEquity", "CY2030Q4I", null, "2030-12-31", 2000e6);
        quarters("CommonStockDividendsPerShareDeclared", 0.1, 0.1, 0.1, 0.2);
        fact("CommonStockDividendsPerShareDeclared", "CY2030", "2030-01-01", "2030-12-31", 0.6);
        StockFigures found = load();
        assertEquals(450e6, found.netIncome());
        assertEquals(3850e6, found.revenue());
        assertEquals(LocalDate.of(2030, 12, 31), found.asOf());
        assertEquals(50, found.netIncomeGrowth(), 1e-9, "120 in the fourth quarter after 80 a year earlier");
        assertEquals(50e6, found.shares());
        assertEquals(0.6, found.dividend(), 1e-9);
        assertEquals(10, found.priceEarnings(90), 1e-9);
        assertEquals(450 / 3850d * 100, found.netMargin(), 1e-9);
        assertEquals("USD", found.currency());
    }

    @Test void whoNeverStatesADividendPaysNone() {
        quarters("NetIncomeLoss", 80, 100, 110, 120);
        StockFigures found = load();
        assertEquals(410, found.netIncome());
        assertEquals(0, found.dividend());
        assertTrue(Double.isNaN(found.revenue()) && Double.isNaN(found.marketCap(10)), "what nobody reported stays unknown");
    }

    @Test void aCoverThatCountsOnlyOneShareClassIsNotBelieved() {
        quarters("NetIncomeLoss", 80, 100, 110, 120);
        quarters("WeightedAverageNumberOfDilutedSharesOutstanding", 100e6, 101e6, 102e6, 103e6);
        fact("EntityCommonStockSharesOutstanding", "CY2030Q4I", null, "2030-11-05", 12e6);
        assertEquals(103e6, load().shares());
    }

    @Test void sharesStatedInMillionsAreShares() {
        quarters("NetIncomeLoss", 80, 100, 110, 120);
        quarters("WeightedAverageNumberOfDilutedSharesOutstanding", 710, 709, 708, 707);
        fact("EntityCommonStockSharesOutstanding", "CY2030Q4I", null, "2030-11-05", 705.5);
        assertEquals(705_500_000, load().shares(), 1);
    }

    @Test void aPartOfTheRevenueIsNotTheRevenue() {
        quarters("NetIncomeLoss", 80, 100, 110, 120);
        quarters("RevenueFromContractWithCustomerExcludingAssessedTax", 10, 10, 10, 10);
        assertTrue(Double.isNaN(load().revenue()), "a profit larger than the revenue: these are only the fees");
        quarters("Revenues", 700, 800, 900, 1000);
        assertEquals(3400, load().revenue(), "the larger one of two concepts is the whole");
        quarters("RevenueFromContractWithCustomerIncludingAssessedTax", 7000, 8000, 9000, 10000);
        assertEquals(3400, load().revenue(), "taxes passed on are no revenue");
    }

    @Test void withoutAnAnswerNothingIsInvented() {
        status = 503;
        assertThrows(IllegalStateException.class, this::load);
        status = 200;
        assertThrows(IllegalStateException.class, this::load, "no figure of any company is a failure, not a result");
        assertTrue(figures().load(List.of("XX0000000001")).isEmpty(), "a share of no US company is simply not answered");
    }

    @Test void aWholeMarketCostsAsManyRequestsAsOneShare() {
        quarters("NetIncomeLoss", 80, 100, 110, 120);
        load();
        int one = asked.size();
        asked.clear();
        figures().load(List.of(ISIN, "US0378331005", "US5949181045"));
        assertEquals(one, asked.size());
        assertTrue(one < 200, "requests: " + one);
    }

    @Test void theShippedFiguresAreCompleteEnoughToSortBy() {
        Map<String, StockFigures> shipped = figures().shipped();
        assertTrue(asked.isEmpty(), "read from the program itself");
        assertTrue(shipped.size() > 500, "shares: " + shipped.size());
        long sized = shipped.values().stream().filter(one -> one.shares() > 0).count();
        long earning = shipped.values().stream().filter(one -> !Double.isNaN(one.netIncome())).count();
        assertTrue(sized > 0.98 * shipped.size() && earning > 0.9 * shipped.size(), sized + " sized, " + earning + " with a profit or loss");
        for (StockFigures one : shipped.values()) {
            assertFalse(one.shares() < 1e6 || one.shares() > 1e11, one.isin() + " has " + one.shares() + " shares");
            assertFalse(one.dividend() < 0 || one.dividend() > 200, one.isin() + " pays " + one.dividend());
        }
    }
}
