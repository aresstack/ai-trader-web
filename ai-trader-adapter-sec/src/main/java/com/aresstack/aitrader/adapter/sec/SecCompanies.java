package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.company.QuarterResults;
import com.aresstack.aitrader.application.port.CompanyReportsPort;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * A company's own figures from its reports to the SEC: ten fiscal years, the last eight quarters and the last twelve
 * months, straight from the SEC's structured data. Needs neither a key nor a contact. Companies outside the US are
 * found when they report to the SEC too, e.g. SAP or ASML.
 */
public final class SecCompanies implements CompanyReportsPort {
    static final String OVERVIEW = "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&CIK=%s&type=10&dateb=&owner=exclude";

    /**
     * One report of quarterly or yearly results as the company announced it.
     *
     * @param published the moment the SEC accepted it, which is when the market could read it
     */
    public record ResultReport(Instant published, String form, String title, String url) {
    }

    private final SecHttp.Transport transport;
    private final SecFilings filings;
    private final SecDirectory directory;
    private final SecSymbols symbols;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();

    SecCompanies(SecHttp.Transport transport, SecDirectory directory, SecSymbols symbols, Clock clock) {
        this.transport = transport;
        this.filings = new SecFilings(transport, clock);
        this.directory = directory;
        this.symbols = symbols;
        this.clock = clock;
    }

    @Override public String label() {
        return "SEC EDGAR";
    }

    @Override public Optional<Reports> reports(String isin, String name) {
        return symbols.company(isin, name).flatMap(found -> figures(isin, found.company()).map(figures -> new Reports(figures, found.certain())));
    }

    /**
     * A share that trades in the US as the SEC lists it.
     *
     * @param isin empty when the application does not know it
     */
    public record Listed(String symbol, String name, String isin) {
    }

    /** Everything the SEC lists with a ticker symbol, about ten thousand companies; needs no request. */
    public List<Listed> listed() {
        return directory.withIsin().stream().map(entry -> new Listed(entry.getKey().ticker(), entry.getKey().title(), entry.getValue())).toList();
    }

    /** The US ticker symbol of a security, only when it is beyond doubt: by its ISIN, not by the company's name. */
    public Optional<String> certainSymbol(String isin, String name) {
        return symbols.company(isin, name).filter(SecSymbols.Found::certain).map(found -> found.company().ticker());
    }

    /** The figures of a company by its US ticker symbol; empty when the SEC does not know it or has no figures of it. */
    public Optional<SecurityFundamentals> bySymbol(String symbol) {
        return directory.byTicker(symbol).flatMap(company -> figures("", company));
    }

    /**
     * The last quarters as a company reported them, newest first; empty when the SEC does not know the symbol or the
     * company files no quarterly reports.
     */
    public List<QuarterResults.Reported> quarters(String symbol, int most) {
        return directory.byTicker(symbol).flatMap(filings::of).map(filed -> filed.figures().results(most)).orElse(List.of());
    }

    private Optional<SecurityFundamentals> figures(String isin, SecDirectory.Company company) {
        Instant now = clock.instant();
        SecFilings.Filed filed = filings.of(company).orElse(null);
        if (filed == null) return Optional.empty();
        List<FundamentalFigure> figures = filed.figures().figures();
        if (figures.isEmpty()) return Optional.empty();
        String name = filed.figures().companyName().isEmpty() ? company.title() : filed.figures().companyName();
        CompanyProfile profile = filed.index() == null ? new CompanyProfile(name, "", "", "", "", Map.of("Symbol (USA)", company.ticker()))
                : profile(name, company, filed.index());
        return Optional.of(new SecurityFundamentals(isin, "", name, now, label(), String.format(OVERVIEW, company.cik()),
                DataAvailability.AVAILABLE, false, profile, figures, dividends(figures), gap(filed)));
    }

    /** The SEC turns some reports into data only weeks later and a few never; the figures here lack them until a later report repeats them. */
    private static String gap(SecFilings.Filed filed) {
        SecFilings.Report report = filed.missing().stream().filter(one -> !filed.figures().covers(one.period(), one.wholeYear())).findFirst().orElse(null);
        if (report == null) return null;
        LocalDate newest = filed.figures().newestReport();
        String which = "Der Bericht " + report.form() + " vom " + DateTimeFormatter.ofPattern("dd.MM.yyyy").format(report.filed()) + " fehlt";
        return newest == null || report.filed().isAfter(newest) ? which + " noch: Die SEC stellt seine Zahlen noch nicht als Daten bereit."
                : which + ": Die SEC stellt seine Zahlen nicht als Daten bereit.";
    }

    private static CompanyProfile profile(String name, SecDirectory.Company company, JsonNode root) {
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("Symbol (USA)", company.ticker());
        JsonNode exchanges = root.path("exchanges");
        if (exchanges.isArray() && !exchanges.isEmpty() && !exchanges.get(0).asText("").isBlank()) attributes.put("Börse (USA)", exchanges.get(0).asText());
        String end = root.path("fiscalYearEnd").asText("");
        if (end.matches("\\d{4}")) attributes.put("Geschäftsjahr endet", end.substring(2) + "." + end.substring(0, 2) + ".");
        JsonNode address = root.path("addresses").path("business");
        String seat = Stream.of(address.path("city").asText(""), address.path("stateOrCountryDescription").asText(""))
                .filter(part -> !part.isBlank() && !part.equals("null")).reduce((one, two) -> one + ", " + two).orElse("");
        if (!seat.isEmpty()) attributes.put("Sitz", seat);
        return new CompanyProfile(name, "", "", root.path("sicDescription").asText(""), "", attributes);
    }

    /** The dividends of the fiscal years as records, newest first. */
    private static List<DividendRecord> dividends(List<FundamentalFigure> figures) {
        List<DividendRecord> records = new ArrayList<>();
        for (FundamentalFigure figure : figures) {
            if (figure.label().equals("Dividende je Aktie") && figure.period().matches("\\d{4}") && figure.present() && figure.value().signum() > 0) {
                records.add(new DividendRecord(figure.period(), null, figure.value(), figure.unit(), null,
                        figure.origin().startsWith("geschätzt") ? "Summe des Geschäftsjahres, geschätzt nach den Zahlen der SEC" : "Summe des Geschäftsjahres laut SEC"));
            }
        }
        return records;
    }

    /**
     * The days on which a US company reported its results, newest first: current reports (8-K) under item 2.02.
     * The older pages of the index are read only when the newest one does not hold enough.
     */
    public List<ResultReport> resultReports(String symbol, int count) {
        SecDirectory.Company company = directory.byTicker(symbol)
                .orElseThrow(() -> new NotCovered("Die SEC führt kein Unternehmen mit dem Symbol " + symbol + "."));
        List<ResultReport> reports = new ArrayList<>(resultReports(company, company.cik(), count));
        if (reports.size() < count && !company.earlierCik().isEmpty()) {
            reports.addAll(resultReports(company, company.earlierCik(), count - reports.size()));
        }
        return reports.stream().sorted(Comparator.comparing(ResultReport::published).reversed()).limit(count).toList();
    }

    private List<ResultReport> resultReports(SecDirectory.Company company, String cik, int count) {
        JsonNode list = filings.index(SecDirectory.padded(cik)).path("filings");
        List<ResultReport> reports = new ArrayList<>(resultReports(company, cik, list.path("recent")));
        for (JsonNode older : list.path("files")) {
            if (reports.size() >= count) break;
            String file = older.path("name").asText("");
            if (!file.matches("CIK\\d{10}-submissions-\\d+\\.json")) continue;
            try {
                reports.addAll(resultReports(company, cik, json.readTree(SecReports.get(transport,
                        URI.create("https://data.sec.gov/submissions/" + file)).body())));
            } catch (IOException unreadable) {
                break;
            }
        }
        return reports;
    }

    private static List<ResultReport> resultReports(SecDirectory.Company company, String cik, JsonNode index) {
        List<ResultReport> reports = new ArrayList<>();
        JsonNode forms = index.path("form");
        for (int row = 0; row < forms.size(); row++) {
            String items = index.path("items").path(row).asText("");
            if (!forms.get(row).asText("").equals("8-K") || !List.of(items.split(",")).contains("2.02")) continue;
            Instant published;
            try {
                published = Instant.parse(index.path("acceptanceDateTime").path(row).asText(""));
            } catch (DateTimeParseException unreadable) {
                continue;
            }
            String accession = index.path("accessionNumber").path(row).asText("");
            String document = index.path("primaryDocument").path(row).asText("");
            reports.add(new ResultReport(published, "8-K", SecFilingNews.title(company.title(), "8-K", items, ""),
                    String.format(SecReports.ARCHIVE, cik, accession.replace("-", ""), document)));
        }
        return reports;
    }
}
