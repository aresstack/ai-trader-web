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
import java.util.Set;
import java.util.stream.Stream;

/**
 * A company's own figures from its reports to the SEC: ten fiscal years, the last eight quarters and the last twelve
 * months, straight from the SEC's structured data. Needs neither a key nor a contact. Companies outside the US are
 * found when they report to the SEC too, e.g. SAP or ASML.
 */
public final class SecCompanies implements CompanyReportsPort {
    static final String FACTS = "https://data.sec.gov/api/xbrl/companyfacts/CIK%s.json";
    static final String OVERVIEW = "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&CIK=%s&type=10&dateb=&owner=exclude";

    /**
     * One report of quarterly or yearly results as the company announced it.
     *
     * @param published the moment the SEC accepted it, which is when the market could read it
     */
    public record ResultReport(Instant published, String form, String title, String url) {
    }

    private static final Set<String> PERIODIC = Set.of("10-Q", "10-K", "20-F", "40-F");

    private final SecHttp.Transport transport;
    private final SecDirectory directory;
    private final SecSymbols symbols;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();

    SecCompanies(SecHttp.Transport transport, SecDirectory directory, SecSymbols symbols, Clock clock) {
        this.transport = transport;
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
        return directory.byTicker(symbol).flatMap(this::filed).map(reader -> reader.results(most)).orElse(List.of());
    }

    /** Everything a company filed as data; empty when it filed nothing of the kind. */
    private Optional<SecFigures> filed(SecDirectory.Company company) {
        Optional<String> body = read(company.paddedCik());
        // After a reorganisation the years before stand under the company's earlier number.
        Optional<String> earlier = company.earlierCik().isEmpty() ? Optional.empty() : read(SecDirectory.padded(company.earlierCik()));
        if (body.isEmpty() && earlier.isEmpty()) return Optional.empty();
        SecFigures reader = new SecFigures();
        body.ifPresent(reader::add);
        earlier.ifPresent(reader::add);
        return Optional.of(reader);
    }

    private Optional<SecurityFundamentals> figures(String isin, SecDirectory.Company company) {
        Instant now = clock.instant();
        SecFigures reader = filed(company).orElse(null);
        if (reader == null) return Optional.empty();
        List<FundamentalFigure> figures = reader.figures();
        if (figures.isEmpty()) return Optional.empty();
        String name = reader.companyName().isEmpty() ? company.title() : reader.companyName();
        CompanyProfile profile;
        String note = null;
        try {
            JsonNode index = submissions(company);
            profile = profile(name, company, index);
            note = newerReport(index, reader.newestReport());
        } catch (IllegalStateException without) {
            // The figures stand on their own; the few lines about the company are an extra.
            profile = new CompanyProfile(name, "", "", "", "", Map.of("Symbol (USA)", company.ticker()));
        }
        return Optional.of(new SecurityFundamentals(isin, "", name, now, label(), String.format(OVERVIEW, company.cik()),
                DataAvailability.AVAILABLE, false, profile, figures, dividends(figures), note));
    }

    /** The SEC turns some reports into data only weeks later; then the newest figures here are not the newest there are. */
    private static String newerReport(JsonNode index, LocalDate newestRead) {
        JsonNode recent = index.path("filings").path("recent");
        for (int row = 0; row < recent.path("form").size(); row++) {
            String form = recent.path("form").get(row).asText("");
            if (!PERIODIC.contains(form)) continue;
            try {
                LocalDate filed = LocalDate.parse(recent.path("filingDate").path(row).asText(""));
                if (newestRead != null && !filed.isAfter(newestRead.plusDays(3))) return null;
                return "Der Bericht " + form + " vom " + DateTimeFormatter.ofPattern("dd.MM.yyyy").format(filed)
                        + " fehlt noch: Die SEC stellt seine Zahlen noch nicht als Daten bereit.";
            } catch (DateTimeParseException unreadable) {
                return null;
            }
        }
        return null;
    }

    private Optional<String> read(String cik) {
        try {
            SecHttp.Response response = transport.get(URI.create(String.format(FACTS, cik)));
            // Many foreign companies trade in the US without filing structured figures.
            if (response.status() == 404) return Optional.empty();
            return Optional.of(SecReports.checked(response).body());
        } catch (IOException failure) {
            throw new IllegalStateException(SecReports.unreachable(failure));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Der Abruf wurde abgebrochen.");
        }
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

    private JsonNode submissions(SecDirectory.Company company) {
        return index(company.paddedCik());
    }

    private JsonNode index(String cik) {
        try {
            return json.readTree(SecReports.get(transport, URI.create(String.format(SecReports.SUBMISSIONS, cik))).body());
        } catch (IOException unreadable) {
            throw new IllegalStateException("Meldungsverzeichnis der SEC ist nicht lesbar.");
        }
    }

    /** The dividends of the fiscal years as records, newest first. */
    private static List<DividendRecord> dividends(List<FundamentalFigure> figures) {
        List<DividendRecord> records = new ArrayList<>();
        for (FundamentalFigure figure : figures) {
            if (figure.label().equals("Dividende je Aktie") && figure.period().matches("\\d{4}") && figure.present() && figure.value().signum() > 0) {
                records.add(new DividendRecord(figure.period(), null, figure.value(), figure.unit(), null, "Summe des Geschäftsjahres laut SEC"));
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
        JsonNode filings = index(SecDirectory.padded(cik)).path("filings");
        List<ResultReport> reports = new ArrayList<>(resultReports(company, cik, filings.path("recent")));
        for (JsonNode older : filings.path("files")) {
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
