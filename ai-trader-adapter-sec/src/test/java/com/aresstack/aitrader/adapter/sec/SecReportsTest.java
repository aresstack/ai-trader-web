package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.insider.InsiderLedger;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insider.InsiderSummary;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic filings in the layout of the public EDGAR forms; company, persons and numbers are invented. */
class SecReportsTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-10T12:00:00Z"), ZoneOffset.UTC);
    private final Map<String, String> pages = new LinkedHashMap<>();
    private final List<String> requested = new ArrayList<>();
    private final SecHttp.Transport transport = address -> {
        requested.add(address.toString());
        String body = pages.get(address.toString());
        return body == null ? new SecHttp.Response(404, "") : new SecHttp.Response(200, body);
    };

    private static String form4(String type, String owner, String ownerCik, String extra, String nonDerivative, String derivative) {
        return """
                <?xml version="1.0"?>
                <ownershipDocument>
                  <documentType>%s</documentType>
                  %s
                  <issuer><issuerCik>0000999001</issuerCik><issuerTradingSymbol>DEMO</issuerTradingSymbol></issuer>
                  <reportingOwner>
                    <reportingOwnerId><rptOwnerCik>%s</rptOwnerCik><rptOwnerName>%s</rptOwnerName></reportingOwnerId>
                    <reportingOwnerRelationship><isDirector>1</isDirector><isOfficer>1</isOfficer><officerTitle>Chief Test Officer</officerTitle></reportingOwnerRelationship>
                  </reportingOwner>
                  <nonDerivativeTable>%s</nonDerivativeTable>
                  <derivativeTable>%s</derivativeTable>
                </ownershipDocument>
                """.formatted(type, extra, ownerCik, owner, nonDerivative, derivative);
    }

    private static String row(String tag, String day, String code, String shares, String price, String direction, String after) {
        return """
                <%1$s>
                  <transactionDate><value>%2$s</value></transactionDate>
                  <transactionCoding><transactionFormType>4</transactionFormType><transactionCode>%3$s</transactionCode></transactionCoding>
                  <transactionAmounts>
                    <transactionShares><value>%4$s</value></transactionShares>
                    <transactionPricePerShare><value>%5$s</value></transactionPricePerShare>
                    <transactionAcquiredDisposedCode><value>%6$s</value></transactionAcquiredDisposedCode>
                  </transactionAmounts>
                  <postTransactionAmounts><sharesOwnedFollowingTransaction><value>%7$s</value></sharesOwnedFollowingTransaction></postTransactionAmounts>
                </%1$s>
                """.formatted(tag, day, code, shares, price, direction, after);
    }

    private void directory() {
        pages.put("https://www.sec.gov/files/company_tickers.json", """
                {"0":{"cik_str":999001,"ticker":"DEMO","title":"Demo Test Corp"},
                 "1":{"cik_str":999002,"ticker":"TWIN.A","title":"Twin Test Holdings Inc."},
                 "2":{"cik_str":999002,"ticker":"TWIN.B","title":"Twin Test Holdings Inc."}}
                """);
    }

    private void index(String... rows) {
        StringBuilder accession = new StringBuilder(), form = new StringBuilder(), filed = new StringBuilder(),
                accepted = new StringBuilder(), document = new StringBuilder();
        for (String row : rows) {
            String[] parts = row.split("\\|");
            String comma = accession.isEmpty() ? "" : ",";
            accession.append(comma).append('"').append(parts[0]).append('"');
            form.append(comma).append('"').append(parts[1]).append('"');
            filed.append(comma).append('"').append(parts[2], 0, 10).append('"');
            accepted.append(comma).append('"').append(parts[2]).append('"');
            document.append(comma).append('"').append(parts[3]).append('"');
        }
        pages.put("https://data.sec.gov/submissions/CIK0000999001.json", """
                {"cik":"999001","filings":{"recent":{"accessionNumber":[%s],"form":[%s],"filingDate":[%s],
                 "acceptanceDateTime":[%s],"primaryDocument":[%s]}}}
                """.formatted(accession, form, filed, accepted, document));
    }

    private void filing(String accession, String file, String xml) {
        pages.put("https://www.sec.gov/Archives/edgar/data/999001/" + accession.replace("-", "") + "/" + file, xml);
    }

    /** T12 on the real form layout: codes P, M and a Form 144 give one buyer and no executed sale. */
    @Test void readsPurchasesExerciseAndProposedSaleFromTheOriginalForms() {
        directory();
        index("0000999001-26-000004|144|2026-03-06T15:00:00.000Z|xsl144X01/primary_doc.xml",
                "0000999001-26-000003|4|2026-03-05T21:10:00.000Z|xslF345X05/form4.xml",
                "0000999001-26-000002|4|2026-03-04T21:05:00.000Z|xslF345X05/form4.xml",
                "0000999001-26-000001|10-K|2026-02-20T21:00:00.000Z|demo10k.htm");
        filing("0000999001-26-000002", "form4.xml", form4("4", "Person A Test", "0000888001", "",
                row("nonDerivativeTransaction", "2026-03-02", "P", "100", "10.00", "A", "1100")
                        + row("nonDerivativeTransaction", "2026-03-03", "P", "50", "11.00", "A", "1150"), ""));
        filing("0000999001-26-000003", "form4.xml", form4("4", "Person B Test", "0000888002", "",
                row("nonDerivativeTransaction", "2026-03-03", "M", "1000", "5.00", "A", "3000"),
                row("derivativeTransaction", "2026-03-03", "M", "1000", "0", "D", "0")));
        filing("0000999001-26-000004", "primary_doc.xml", """
                <edgarSubmission xmlns="http://www.sec.gov/edgar/ownership">
                  <formData>
                    <issuerInfo>
                      <issuerName>Demo Test Corp</issuerName>
                      <nameOfPersonForWhoseAccountTheSecuritiesAreToBeSold>Person C Test</nameOfPersonForWhoseAccountTheSecuritiesAreToBeSold>
                      <relationshipsToIssuer><relationshipToIssuer>Officer</relationshipToIssuer></relationshipsToIssuer>
                    </issuerInfo>
                    <securitiesInformation>
                      <noOfUnitsSold>400</noOfUnitsSold><aggregateMarketValue>4400.00</aggregateMarketValue>
                      <approxSaleDate>03/09/2026</approxSaleDate>
                    </securitiesInformation>
                  </formData>
                </edgarSubmission>
                """);
        SecReports reports = new SecReports(transport, CLOCK, 365, 40);
        List<InsiderTransaction> lines = reports.load("demo", Set.of());

        assertEquals(5, lines.size(), "every line of every report, the annual report is not fetched");
        InsiderTransaction first = lines.stream().filter(line -> line.filingId().endsWith("000002") && line.line() == 1).findFirst().orElseThrow();
        assertEquals("Person A Test", first.person());
        assertEquals("Director, Chief Test Officer", first.role());
        assertEquals(InsiderTransactionType.PURCHASE, first.type());
        assertEquals(0, new BigDecimal("1000.00").compareTo(first.value()));
        assertEquals(0, new BigDecimal("1100").compareTo(first.sharesAfter()));
        assertEquals(LocalDate.of(2026, 3, 2), first.transactionDate());
        assertEquals(Instant.parse("2026-03-04T21:05:00Z"), first.publishedAt());
        assertEquals("https://www.sec.gov/Archives/edgar/data/999001/000099900126000002/xslF345X05/form4.xml", first.sourceUrl());

        InsiderTransaction planned = lines.stream().filter(line -> line.type() == InsiderTransactionType.PLANNED_SALE).findFirst().orElseThrow();
        assertEquals("Person C Test", planned.person());
        assertEquals(LocalDate.of(2026, 3, 9), planned.transactionDate());
        assertNull(planned.price());

        InsiderSummary summary = new InsiderLedger(lines).summary(null, null, null);
        assertEquals(List.of("Person A Test"), summary.buyers());
        assertEquals(0, summary.sales());
        assertEquals(1, summary.optionExercises(), "share line and option line of one exercise count once");
        assertEquals(1, summary.plannedSales());
        assertFalse(requested.stream().anyMatch(address -> address.contains("demo10k")));
    }

    @Test void aCorrectionNamesTheFilingDayOfItsOriginalAndKnownFilingsAreNotFetchedAgain() {
        directory();
        index("0000999001-26-000006|4/A|2026-03-08T21:00:00.000Z|xslF345X05/form4a.xml",
                "0000999001-26-000002|4|2026-03-04T21:05:00.000Z|xslF345X05/form4.xml");
        filing("0000999001-26-000002", "form4.xml", form4("4", "Person A Test", "0000888001", "",
                row("nonDerivativeTransaction", "2026-03-02", "P", "100", "10.00", "A", "1100"), ""));
        filing("0000999001-26-000006", "form4a.xml", form4("4/A", "Person A Test", "0000888001",
                "<dateOfOriginalSubmission>2026-03-04</dateOfOriginalSubmission>",
                row("nonDerivativeTransaction", "2026-03-02", "P", "1000", "10.00", "A", "2000"), ""));
        SecReports reports = new SecReports(transport, CLOCK, 365, 40);
        List<InsiderTransaction> lines = reports.load("DEMO", Set.of());
        InsiderLedger ledger = new InsiderLedger(lines);
        assertEquals(1, ledger.records().size());
        assertEquals(2, ledger.records().get(0).version());
        assertEquals(1, ledger.records(Instant.parse("2026-03-05T00:00:00Z")).get(0).version(), "before the correction was public");

        requested.clear();
        List<InsiderTransaction> again = reports.load("DEMO", Set.of("0000999001-26-000002", "0000999001-26-000006"));
        assertTrue(again.isEmpty());
        assertEquals(List.of("https://data.sec.gov/submissions/CIK0000999001.json"), requested, "only the index is read again");
    }

    @Test void unknownCodesStayOpenAndOldFilingsAreSkipped() {
        directory();
        index("0000999001-26-000007|4|2026-03-09T21:00:00.000Z|xslF345X05/form4.xml",
                "0000999001-24-000001|4|2024-01-09T21:00:00.000Z|xslF345X05/old.xml");
        filing("0000999001-26-000007", "form4.xml", form4("4", "Person A Test", "0000888001", "",
                row("nonDerivativeTransaction", "2026-03-06", "Q", "10", "1.00", "A", "10")
                        + row("nonDerivativeTransaction", "2026-03-06", "F", "5", "1.00", "D", "5")
                        + row("nonDerivativeTransaction", "2026-03-06", "A", "20", "0", "A", "25"), ""));
        List<InsiderTransaction> lines = new SecReports(transport, CLOCK, 365, 40).load("DEMO", Set.of());
        assertEquals(List.of(InsiderTransactionType.UNKNOWN, InsiderTransactionType.OTHER, InsiderTransactionType.GRANT),
                lines.stream().map(InsiderTransaction::type).toList());
        assertEquals("Q", lines.get(0).code(), "the delivered code is kept");
        assertNull(lines.get(2).price(), "a price of zero is no price");
    }

    @Test void errorsAreReadable() {
        directory();
        SecReports reports = new SecReports(transport, CLOCK, 365, 40);
        assertTrue(assertThrows(IllegalStateException.class, () -> reports.load("NOPE", Set.of())).getMessage().contains("NOPE"));
        // Refused with its list, the SEC still answers for a company of the shipped one; refused there too, the reason is named.
        SecReports refused = new SecReports(address -> new SecHttp.Response(403, ""), CLOCK, 365, 40);
        assertTrue(assertThrows(IllegalStateException.class, () -> refused.load("NVDA", Set.of())).getMessage().contains("Kontaktangabe"));
        assertEquals("AiTrader", SecHttp.userAgent(" "));
        assertEquals("AiTrader Test Nutzer test@example.test", SecHttp.userAgent("Test Nutzer\ntest@example.test"));
    }

    @Test void symbolsAreProposedOnlyForUsIsinsAndUnambiguousNames() {
        directory();
        SecSymbols symbols = new SecReports(transport, CLOCK, 365, 40).symbols();
        Instrument us = new Instrument("I1", "DEMO TEST CORP. DL -,01", "", "EUR", "US0000000001", "", BigDecimal.ONE, List.of());
        SymbolMatch match = symbols.symbolOf(us);
        assertEquals("DEMO", match.symbol());
        assertFalse(match.certain(), "a name match is a proposal, not a confirmed link");

        Instrument german = new Instrument("I2", "Demo Test Corp", "", "EUR", "DE0000000001", "", BigDecimal.ONE, List.of());
        assertFalse(symbols.symbolOf(german).known());
        Instrument classes = new Instrument("I3", "Twin Test Holdings", "", "EUR", "US0000000002", "", BigDecimal.ONE, List.of());
        SymbolMatch ambiguous = symbols.symbolOf(classes);
        assertFalse(ambiguous.known());
        assertTrue(ambiguous.note().contains("Aktiengattungen"));
    }

    /** The company's own mandatory announcements become company news with a readable headline and the original link. */
    @Test void listsCurrentReportsAsCompanyNews() {
        directory();
        pages.put("https://data.sec.gov/submissions/CIK0000999001.json", """
                {"cik":"999001","filings":{"recent":{
                 "accessionNumber":["0000999001-26-000009","0000999001-26-000008","0000999001-26-000007","0000999001-25-000001"],
                 "form":["8-K","4","10-Q","8-K"],
                 "filingDate":["2026-03-09","2026-03-05","2026-02-10","2025-06-01"],
                 "acceptanceDateTime":["2026-03-09T21:05:00.000Z","2026-03-05T21:10:00.000Z","2026-02-10T21:00:00.000Z","2025-06-01T12:00:00.000Z"],
                 "items":["2.02,9.01","","","5.02"],
                 "primaryDocument":["demo8k.htm","xslF345X05/form4.xml","demo10q.htm","old8k.htm"],
                 "primaryDocDescription":["8-K","FORM 4","10-Q","8-K"]}}}
                """);
        var news = new SecReports(transport, CLOCK, 365, 40).filingNews();
        var items = news.companyNews("demo", CLOCK.instant());

        assertEquals(2, items.size(), "insider forms and reports older than the look-back are left out");
        assertEquals("Demo Test Corp: Pflichtmeldung 8-K – Geschäftsergebnisse; Abschlüsse und Anlagen", items.get(0).title());
        assertEquals("https://www.sec.gov/Archives/edgar/data/999001/000099900126000009/demo8k.htm", items.get(0).url());
        assertEquals(Instant.parse("2026-03-09T21:05:00Z"), items.get(0).publishedAt());
        assertEquals("DEMO", items.get(0).links().get(0).key());
        assertEquals("Demo Test Corp: Quartalsbericht 10-Q", items.get(1).title());
        assertThrows(NotCovered.class, () -> news.marketNews(CLOCK.instant()), "no announcement is about the market as a whole, which is no failure either");
        assertThrows(IllegalStateException.class, () -> news.companyNews("NOPE", CLOCK.instant()));
    }
}
