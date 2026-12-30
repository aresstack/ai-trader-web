package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.domain.research.screener.StockFigures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Figures of many companies, each as its own page shows them, and read again only when it has reported since. */
class SecMarketFiguresTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2030-12-10T12:00:00Z"), ZoneOffset.UTC);
    /** Real companies, since only those are found by their ISIN; every amount below is invented. */
    private static final String CHIPS = "US67066G1040", PHONES = "US0378331005", OFFICE = "US5949181045", RECEIPT = "US7223041028",
            WITH_VOTE = "US02079K3059", WITHOUT_VOTE = "US02079K1079";
    private static final Map<String, String> NUMBERS = Map.of(CHIPS, "1045810", PHONES, "320193", OFFICE, "789019", RECEIPT, "1737806", WITH_VOTE, "1652044");

    private final Map<String, String> pages = new HashMap<>();
    private final List<String> asked = new ArrayList<>();
    private int status = 200;

    private SecMarketFigures figures() {
        return new SecMarketFigures(address -> {
            asked.add(address.getPath().replaceAll(".*/", ""));
            if (status != 200) return new SecHttp.Response(status, "");
            String page = pages.get(address.getPath());
            return page == null ? new SecHttp.Response(404, "") : new SecHttp.Response(200, page);
        }, CLOCK);
    }

    private Map<String, StockFigures> load(Collection<String> isins, StockFigures... known) {
        asked.clear();
        Map<String, StockFigures> found = new LinkedHashMap<>();
        figures().load(isins, Arrays.stream(known).collect(Collectors.toMap(StockFigures::isin, one -> one)), one -> found.put(one.isin(), one));
        return found;
    }

    private static String number(String isin) {
        return SecDirectory.padded(NUMBERS.get(isin));
    }

    private static String facts(String isin) {
        return "CIK" + number(isin) + ".json";
    }

    /** What the company filed as data, and its list of filings with one report, e.g. "10-Q", filed on a day about a period. */
    private void company(String isin, Facts facts, String form, String filed, String period) {
        pages.put("/api/xbrl/companyfacts/" + facts(isin), facts.body());
        pages.put("/submissions/" + facts(isin), "{\"filings\":{\"recent\":{\"accessionNumber\":[\"" + Facts.filing(form, filed) + "\"],\"form\":[\"" + form
                + "\"],\"filingDate\":[\"" + filed + "\"],\"reportDate\":[\"" + period + "\"]}}}");
    }

    /** The SEC's answer about the balances at the end of a quarter: company number and day in turn. */
    private void balances(String quarter, String... numbersAndDays) {
        List<String> rows = new ArrayList<>(List.of("{\"accn\":\"0\",\"cik\":999,\"loc\":{\"a\":[1,2]},\"end\":\"2030-09-30\",\"val\":7}"));
        for (int i = 0; i < numbersAndDays.length; i += 2) {
            rows.add("{\"accn\":\"0\",\"cik\":" + NUMBERS.get(numbersAndDays[i]) + ",\"end\":\"" + numbersAndDays[i + 1] + "\",\"val\":7}");
        }
        pages.put("/api/xbrl/frames/us-gaap/Assets/USD/CY" + quarter + "I.json", "{\"data\":[" + String.join(",", rows) + "]}");
    }

    /** A year and three quarters of a company that earns more every quarter. */
    private static Facts growing() {
        Facts facts = new Facts().report("10-K", 2029, "FY", "2030-02-10")
                .sum("Revenues", "2029-01-01", "2029-12-31", 3_000_000_000L).sum("NetIncomeLoss", "2029-01-01", "2029-12-31", 300_000_000L)
                .each("CommonStockDividendsPerShareDeclared", "2029-01-01", "2029-12-31", "0.40")
                .at("StockholdersEquity", "USD", "2029-12-31", "1900000000", "10-K", 2029, "FY", "2030-02-10")
                .at("Assets", "USD", "2029-12-31", "4000000000", "10-K", 2029, "FY", "2030-02-10");
        String[][] quarters = {{"01-01", "03-31", "Q1", "05-05"}, {"04-01", "06-30", "Q2", "08-05"}, {"07-01", "09-30", "Q3", "11-05"}};
        for (int quarter = 0; quarter < 3; quarter++) {
            String[] days = quarters[quarter];
            facts.report("10-Q", 2030, days[2], "2030-" + days[3]);
            for (int year : new int[]{2029, 2030}) {
                long times = year == 2030 ? 2 : 1;
                facts.sum("Revenues", year + "-" + days[0], year + "-" + days[1], times * (700_000_000L + quarter * 50_000_000L))
                        .sum("NetIncomeLoss", year + "-" + days[0], year + "-" + days[1], times * (60_000_000L + quarter * 10_000_000L))
                        .each("CommonStockDividendsPerShareDeclared", year + "-" + days[0], year + "-" + days[1], "0.10");
            }
        }
        return facts.at("StockholdersEquity", "USD", "2030-09-30", "2500000000", "10-Q", 2030, "Q3", "2030-11-05")
                .at("Assets", "USD", "2030-09-30", "5000000000", "10-Q", 2030, "Q3", "2030-11-05")
                .at("dei:EntityCommonStockSharesOutstanding", "shares", "2030-10-31", "50000000", "10-Q", 2030, "Q3", "2030-11-05");
    }

    private static StockFigures known(String isin, String asOf) {
        return new StockFigures(isin, "USD", asOf == null ? null : LocalDate.parse(asOf), 1, Double.NaN, 1, 1, 1, 1, 0, 1, "Test");
    }

    @BeforeEach void aCompanyThatReportedInNovember() {
        company(CHIPS, growing(), "10-Q", "2030-11-05", "2030-09-30");
        balances("2030Q3", CHIPS, "2030-09-30");
    }

    @Test void theNumbersAreThoseOfTheCompanysOwnPage() {
        StockFigures found = load(List.of(CHIPS)).get(CHIPS);
        assertEquals(LocalDate.of(2030, 9, 30), found.asOf());
        assertEquals(2 * 210e6 + 90e6, found.netIncome(), "three quarters of this year and the last one of the year before");
        assertEquals(2 * 2_250e6 + 750e6, found.revenue());
        assertEquals(100, found.netIncomeGrowth(), 1e-9, "the third quarter against the third quarter");
        assertEquals(50e6, found.shares());
        assertEquals(2_500e6, found.equity(), "at the end of the last quarter, not of the last year");
        assertEquals(0.4, found.dividend(), 1e-9);
        assertEquals("USD", found.currency());
    }

    @Test void onlyWhoHasReportedSinceIsReadAgain() {
        assertTrue(load(List.of(CHIPS), known(CHIPS, "2030-09-30")).isEmpty());
        assertFalse(asked.contains(facts(CHIPS)), asked.toString());
        assertTrue(load(List.of(CHIPS), known(CHIPS, "2030-09-28")).isEmpty(), "a week that ends two days later is the same quarter");
        assertEquals(1, load(List.of(CHIPS), known(CHIPS, "2030-06-30")).size());
        assertEquals(1, load(List.of(CHIPS), known(CHIPS, null)).size(), "figures of an unknown day may be any");
    }

    @Test void aReportThatStandsUnderASubsidiaryIsNoticedInTheCompanysOwnList() {
        balances("2030Q3");
        balances("2030Q2", CHIPS, "2030-06-30");
        assertEquals(1, load(List.of(CHIPS), known(CHIPS, "2030-06-30")).size(), "nothing for longer than a company may take");
        balances("2030Q2");
        assertEquals(1, load(List.of(CHIPS), known(CHIPS, "2030-06-30")).size(), "nothing of the known quarter either: its reports stand elsewhere");
        assertTrue(load(List.of(CHIPS), known(CHIPS, "2030-09-30")).isEmpty());
        assertEquals(2, asked.stream().filter(facts(CHIPS)::equals).count() + 1, "the short list was asked, the long answer was not");
    }

    @Test void twoSharesOfOneCompanyAreReadTogether() {
        company(WITH_VOTE, growing(), "10-Q", "2030-11-05", "2030-09-30");
        Map<String, StockFigures> found = load(List.of(WITH_VOTE, WITHOUT_VOTE));
        assertEquals(List.of(WITH_VOTE, WITHOUT_VOTE), List.copyOf(found.keySet()));
        assertEquals(found.get(WITH_VOTE).revenue(), found.get(WITHOUT_VOTE).revenue());
        // The facts and the list of filings have the same name.
        assertEquals(2, asked.stream().filter(facts(WITH_VOTE)::equals).count());
    }

    @Test void aReceiptIsMeasuredByTheSharesBehindIt() {
        Facts facts = new Facts();
        for (int year : new int[]{2028, 2029}) {
            facts.flow("NetIncomeLoss", "CNY", year + "-01-01", year + "-12-31", "8000000000", "20-F", 2029, "FY", "2030-04-20")
                    .flow("Revenues", "CNY", year + "-01-01", year + "-12-31", "40000000000", "20-F", 2029, "FY", "2030-04-20")
                    .flow("CommonStockDividendsPerShareDeclared", "CNY/shares", year + "-01-01", year + "-12-31", "0.5", "20-F", 2029, "FY", "2030-04-20")
                    .at("Assets", "CNY", year + "-12-31", "90000000000", "20-F", 2029, "FY", "2030-04-20");
        }
        facts.at("dei:EntityCommonStockSharesOutstanding", "shares", "2029-12-31", "4000000000", "20-F", 2029, "FY", "2030-04-20");
        company(RECEIPT, facts, "20-F", "2030-04-20", "2029-12-31");
        StockFigures found = load(List.of(RECEIPT)).get(RECEIPT);
        assertEquals(1_000e6, found.shares(), "one receipt stands for four shares");
        assertEquals(2, found.dividend(), 1e-9);
        assertEquals(8_000e6, found.netIncome());
        assertEquals("CNY", found.currency(), "the reader of the figures knows the exchange rate");
        assertEquals(LocalDate.of(2029, 12, 31), found.asOf());
        assertTrue(load(List.of(RECEIPT), known(RECEIPT, "2029-12-31")).isEmpty(), "one report a year, and there is no newer one");
        assertEquals(1, asked.stream().filter(facts(RECEIPT)::equals).count());
    }

    @Test void aCompanyWithoutAnAnnualReportStillHasASize() {
        Facts facts = new Facts().report("10-Q", 2030, "Q3", "2030-11-05").sum("NetIncomeLoss", "2030-07-01", "2030-09-30", 30_000_000L)
                .sum("NetIncomeLoss", "2030-01-01", "2030-09-30", 80_000_000L).sum("NetIncomeLoss", "2029-07-01", "2029-09-30", 20_000_000L)
                .at("StockholdersEquity", "USD", "2030-09-30", "700000000", "10-Q", 2030, "Q3", "2030-11-05")
                .at("dei:EntityCommonStockSharesOutstanding", "shares", "2030-10-31", "9000000", "10-Q", 2030, "Q3", "2030-11-05");
        company(CHIPS, facts, "10-Q", "2030-11-05", "2030-09-30");
        StockFigures found = load(List.of(CHIPS)).get(CHIPS);
        assertEquals(9e6, found.shares());
        assertEquals(700e6, found.equity());
        assertEquals(50, found.netIncomeGrowth(), 1e-9);
        assertTrue(Double.isNaN(found.netIncome()), "nobody knows its last twelve months yet");
        assertEquals("USD", found.currency());
    }

    @Test void oneUnreadableCompanyDoesNotStopTheOthers() {
        pages.put("/api/xbrl/companyfacts/" + facts(PHONES), "<html>");
        assertEquals(List.of(CHIPS), List.copyOf(load(List.of(PHONES, CHIPS)).keySet()));
        assertThrows(IllegalStateException.class, () -> load(List.of(PHONES)), "without any answer there is a reason");
    }

    @Test void withoutAnAnswerNothingIsInvented() {
        status = 503;
        assertThrows(IllegalStateException.class, () -> load(List.of(CHIPS)));
        status = 200;
        assertTrue(load(List.of(OFFICE)).isEmpty(), "who filed nothing as data has no figures");
        assertTrue(load(List.of("XX0000000001")).isEmpty(), "a share of no US company is simply not answered");
        assertEquals(List.of(), asked, "and costs no request");
    }

    @Test void afterThreeCompaniesInARowTheSecIsLeftAlone() {
        for (String isin : List.of(PHONES, OFFICE, RECEIPT, WITH_VOTE)) pages.put("/api/xbrl/companyfacts/" + facts(isin), "<html>");
        Map<String, StockFigures> found = new LinkedHashMap<>();
        assertThrows(IllegalStateException.class, () -> figures().load(List.of(CHIPS, PHONES, OFFICE, RECEIPT, WITH_VOTE), Map.of(), one -> found.put(one.isin(), one)));
        assertEquals(List.of(CHIPS), List.copyOf(found.keySet()), "what was read until then counts");
        assertFalse(asked.contains(facts(WITH_VOTE)));
    }

    @Test void theShippedFiguresAreCompleteEnoughToSortBy() {
        Map<String, StockFigures> shipped = figures().shipped();
        assertTrue(asked.isEmpty(), "read from the program itself");
        assertTrue(shipped.size() > 500, "shares: " + shipped.size());
        long sized = shipped.values().stream().filter(one -> one.shares() > 0).count();
        long earning = shipped.values().stream().filter(one -> !Double.isNaN(one.netIncome()) && !Double.isNaN(one.revenue())).count();
        long growing = shipped.values().stream().filter(one -> !Double.isNaN(one.revenueGrowth())).count();
        assertTrue(sized > 0.98 * shipped.size() && earning > 0.98 * shipped.size() && growing > 0.98 * shipped.size(),
                sized + " sized, " + earning + " with profit and revenue, " + growing + " with growth");
        LocalDate newest = shipped.values().stream().map(StockFigures::asOf).max(LocalDate::compareTo).orElseThrow();
        for (StockFigures one : shipped.values()) {
            assertFalse(one.shares() < 1e6 || one.shares() > 1e11, one.isin() + " has " + one.shares() + " shares");
            assertFalse(one.dividend() < 0 || one.dividend() > 200, one.isin() + " pays " + one.dividend());
            assertTrue(one.asOf().isAfter(newest.minusMonths(15)), one.isin() + " is known until " + one.asOf());
            assertEquals(3, one.currency().length(), one.isin() + " in " + one.currency());
        }
    }
}
