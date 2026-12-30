package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.port.CompanyReportsPort;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic answers in the layout of the SEC; the company and its numbers are invented. */
class SecCompaniesTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T12:00:00Z"), ZoneOffset.UTC);
    private static final String FACTS = """
            {"cik":999001,"entityName":"Demo Test Corp","facts":{"us-gaap":{
             "Revenues":{"units":{"USD":[
              {"start":"2024-10-01","end":"2025-09-30","val":4000000000,"accn":"0000999001-26-000002","fy":2025,"fp":"FY","form":"10-K","filed":"2025-11-20"}]}},
             "CommonStockDividendsPerShareDeclared":{"units":{"USD/shares":[
              {"start":"2024-10-01","end":"2025-09-30","val":1.20,"accn":"0000999001-26-000002","fy":2025,"fp":"FY","form":"10-K","filed":"2025-11-20"}]}}}}}
            """;
    private static final String INDEX = """
            {"cik":"999001","name":"DEMO TEST CORP","sicDescription":"Test Devices","fiscalYearEnd":"0930","exchanges":["Nasdaq"],
             "addresses":{"business":{"city":"TESTVILLE","stateOrCountryDescription":"CA"}},
             "filings":{"recent":{
              "accessionNumber":["0000999001-26-000003","0000999001-26-000002","0000999001-26-000001"],
              "form":["8-K","%s","8-K"],"filingDate":["2026-11-05","%s","2026-01-20"],
              "acceptanceDateTime":["2026-11-05T21:05:00.000Z","2025-11-20T21:00:00.000Z","2026-01-20T12:00:00.000Z"],
              "reportDate":["2026-11-05","%s","2026-01-20"],"items":["2.02,9.01","","5.02"],"primaryDocument":["q4.htm","demo10k.htm","other.htm"],"primaryDocDescription":["8-K","10-K","8-K"]},
             "files":[{"name":"CIK0000999001-submissions-001.json"}]}}
            """;
    private static final String OLDER = """
            {"accessionNumber":["0000999001-25-000009"],"form":["8-K"],"filingDate":["2025-11-04"],
             "acceptanceDateTime":["2025-11-04T21:10:00.000Z"],"items":["2.02"],"primaryDocument":["q3.htm"],"primaryDocDescription":["8-K"]}
            """;
    private final Map<String, String> pages = new LinkedHashMap<>();
    private final List<String> asked = new ArrayList<>();

    /** A company whose newest quarterly or yearly report is the one its figures come from. */
    private SecCompanies companies() {
        return companies("10-K", "2025-11-20", "2025-09-30");
    }

    private SecCompanies companies(String newestForm, String filed, String period) {
        pages.put("https://www.sec.gov/files/company_tickers.json", "{\"0\":{\"cik_str\":999001,\"ticker\":\"DEMO\",\"title\":\"Demo Test Corp\"}}");
        pages.put("https://data.sec.gov/api/xbrl/companyfacts/CIK0000999001.json", FACTS);
        pages.put("https://data.sec.gov/submissions/CIK0000999001.json", INDEX.formatted(newestForm, filed, period));
        pages.put("https://data.sec.gov/submissions/CIK0000999001-submissions-001.json", OLDER);
        return new SecReports(address -> {
            asked.add(address.toString());
            return pages.containsKey(address.toString()) ? new SecHttp.Response(200, pages.get(address.toString())) : new SecHttp.Response(404, "");
        }, CLOCK, 365, 40).companies();
    }

    @Test void bringsFiguresProfileAndDividendsOfACompanyFoundByItsName() {
        CompanyReportsPort.Reports reports = companies().reports("US0000000001", "DEMO TEST CORP. DL-,01").orElseThrow();
        assertFalse(reports.certain(), "found by name only");
        SecurityFundamentals figures = reports.figures();
        assertEquals("US0000000001", figures.isin());
        assertEquals("4,00 Mrd.", figures.figure("Umsatz", "2025").orElseThrow().rawText());
        assertEquals("Test Devices", figures.profile().branch());
        assertEquals(Map.of("Symbol (USA)", "DEMO", "Börse (USA)", "Nasdaq", "Geschäftsjahr endet", "30.09.", "Sitz", "TESTVILLE, CA"),
                figures.profile().attributes());
        assertEquals("2025", figures.dividends().get(0).period());
        assertNull(figures.error(), "the newest report is the one the figures come from");
        assertTrue(asked.stream().noneMatch(address -> address.contains("/frames/")), "nothing is missing, so nothing is looked for elsewhere");
        assertTrue(figures.sourceUrl().startsWith("https://www.sec.gov/"));
    }

    @Test void saysWhenANewerReportIsNotYetAvailableAsData() {
        SecCompanies companies = companies("10-Q", "2026-08-06", "2026-06-30");
        pages.put("https://data.sec.gov/api/xbrl/companyfacts/CIK0000999001.json", FACTS.replace("0000999001-26-000002", "0000999001-25-000005"));
        assertEquals("Der Bericht 10-Q vom 06.08.2026 fehlt noch: Die SEC stellt seine Zahlen noch nicht als Daten bereit.", companies.bySymbol("demo").orElseThrow().error());
    }

    @Test void findsAReportThatStandsUnderASubsidiarysNumber() {
        SecCompanies companies = companies("10-Q", "2026-08-06", "2026-06-30");
        pages.put("https://data.sec.gov/api/xbrl/companyfacts/CIK0000999001.json", FACTS.replace("0000999001-26-000002", "0000999001-25-000005"));
        pages.put("https://data.sec.gov/api/xbrl/frames/us-gaap/Assets/USD/CY2026Q2I.json",
                "{\"data\":[{\"accn\":\"0000999001-26-000002\",\"cik\":999777,\"entityName\":\"Demo Test Corp\",\"end\":\"2026-06-30\",\"val\":9}]}");
        pages.put("https://data.sec.gov/api/xbrl/companyfacts/CIK0000999777.json", """
                {"cik":999777,"entityName":"Demo Subsidiary","facts":{"us-gaap":{"Revenues":{"units":{"USD":[
                 {"start":"2026-04-01","end":"2026-06-30","val":1300000000,"accn":"0000999001-26-000002","fy":2026,"fp":"Q3","form":"10-Q","filed":"2026-08-06"},
                 {"start":"2026-01-01","end":"2026-03-31","val":70000000,"accn":"0000999777-26-000001","fy":2026,"fp":"Q2","form":"10-Q","filed":"2026-05-06"}]}}}}}
                """);
        SecurityFundamentals figures = companies.bySymbol("DEMO").orElseThrow();
        assertEquals("1,30 Mrd.", figures.figure("Umsatz", "Q3 2026").orElseThrow().rawText());
        assertTrue(figures.figure("Umsatz", "Q2 2026").isEmpty(), "the subsidiary's own report is not the company's");
        assertEquals("Demo Test Corp", figures.name());
        assertNull(figures.error());
    }

    @Test void aReportFromTheMiddleThatNeverBecameDataIsNamedOnItsOwn() {
        SecCompanies companies = companies("10-Q", "2026-02-06", "2025-12-31");
        pages.put("https://data.sec.gov/api/xbrl/companyfacts/CIK0000999001.json", FACTS.replace("0000999001-26-000002", "0000999001-25-000005")
                .replace("\"filed\":\"2025-11-20\"", "\"filed\":\"2026-11-20\""));
        assertEquals("Der Bericht 10-Q vom 06.02.2026 fehlt: Die SEC stellt seine Zahlen nicht als Daten bereit.", companies.bySymbol("DEMO").orElseThrow().error());
    }

    @Test void aMissingReportWhoseFiguresALaterOneRepeatsIsNotMentioned() {
        SecCompanies companies = companies();
        pages.put("https://data.sec.gov/api/xbrl/companyfacts/CIK0000999001.json", """
                {"cik":999001,"entityName":"Demo Test Corp","facts":{"us-gaap":{
                 "NetIncomeLoss":{"units":{"USD":[
                  {"start":"2024-10-01","end":"2025-09-30","val":300000000,"accn":"0000999001-26-000009","fy":2026,"fp":"FY","form":"10-K","filed":"2026-11-20"},
                  {"start":"2025-10-01","end":"2026-09-30","val":310000000,"accn":"0000999001-26-000009","fy":2026,"fp":"FY","form":"10-K","filed":"2026-11-20"}]}},
                 "Assets":{"units":{"USD":[
                  {"end":"2025-09-30","val":5000000000,"accn":"0000999001-26-000009","fy":2026,"fp":"FY","form":"10-K","filed":"2026-11-20"}]}}}}}
                """);
        assertNull(companies.bySymbol("DEMO").orElseThrow().error());
    }

    @Test void whatWasReadStandsWhenTheFiguresOfAllCompaniesCannotBeReached() {
        companies("10-Q", "2026-08-06", "2026-06-30");
        String own = FACTS.replace("0000999001-26-000002", "0000999001-25-000005");
        SecCompanies refused = new SecReports(address -> {
            if (address.toString().contains("/frames/")) throw new java.io.IOException("no route");
            return new SecHttp.Response(pages.containsKey(address.toString()) ? 200 : 404, address.toString().contains("companyfacts") ? own : pages.getOrDefault(address.toString(), ""));
        }, CLOCK, 365, 40).companies();
        SecurityFundamentals figures = refused.bySymbol("DEMO").orElseThrow();
        assertEquals("4,00 Mrd.", figures.figure("Umsatz", "2025").orElseThrow().rawText());
        assertTrue(figures.error().startsWith("Der Bericht 10-Q vom 06.08.2026 fehlt noch"), figures.error());
    }

    @Test void figuresStandWithoutTheIndexAndACompanyWithoutFiguresIsNoFailure() {
        SecCompanies companies = companies();
        pages.remove("https://data.sec.gov/submissions/CIK0000999001.json");
        assertEquals(Map.of("Symbol (USA)", "DEMO"), companies.bySymbol("DEMO").orElseThrow().profile().attributes());
        pages.remove("https://data.sec.gov/api/xbrl/companyfacts/CIK0000999001.json");
        assertTrue(companies.reports("US0000000001", "Demo Test").isEmpty());
        assertTrue(companies.reports("DE0000000001", "Unbekannte Prüf AG").isEmpty());
    }

    @Test void anUnreachableSecIsAReasonNotAnEmptyAnswer() {
        SecCompanies refused = new SecReports(address -> {
            throw new java.io.IOException("no route");
        }, CLOCK, 365, 40).companies();
        assertEquals("Die SEC ist nicht erreichbar.", assertThrows(IllegalStateException.class,
                () -> refused.reports("US67066G1040", "")).getMessage());
    }

    @Test void namesTheDaysOfTheResultsNewestFirst() {
        List<SecCompanies.ResultReport> reports = companies().resultReports("DEMO", 8);
        assertEquals(List.of(Instant.parse("2026-11-05T21:05:00Z"), Instant.parse("2025-11-04T21:10:00Z")),
                reports.stream().map(SecCompanies.ResultReport::published).toList());
        assertEquals("https://www.sec.gov/Archives/edgar/data/999001/000099900126000003/q4.htm", reports.get(0).url());
        assertEquals(1, companies().resultReports("DEMO", 1).size());
    }
}
