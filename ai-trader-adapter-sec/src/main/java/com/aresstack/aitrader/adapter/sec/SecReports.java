package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.insider.InsiderTradesPort;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceTrouble;
import com.aresstack.aitrader.application.sources.Unreached;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Insider reports straight from the SEC's EDGAR system: the issuer's filing index, then the XML
 * of every Form 4, 4/A, 144 and 144/A of the last twelve months that the caller does not hold yet.
 * These are the original reports; nothing is taken from a third-party website.
 */
public final class SecReports implements InsiderTradesPort {
    static final String SUBMISSIONS = "https://data.sec.gov/submissions/CIK%s.json";
    static final String ARCHIVE = "https://www.sec.gov/Archives/edgar/data/%s/%s/%s";
    private static final Set<String> FORMS = Set.of("4", "4/A", "144", "144/A");

    private final SecHttp.Transport transport;
    private final SecDirectory directory;
    private final SecSymbols symbols;
    private final Clock clock;
    private final int lookbackDays;
    private final int maxFilings;
    private final ObjectMapper json = new ObjectMapper();

    public SecReports(SecHttp http) {
        this(http::get, new SecDirectory(http::get, http::hasContact), Clock.systemUTC(), 365, 40);
    }

    /**
     * @param lookbackDays filings older than this are not read
     * @param maxFilings   at most this many filings are fetched per call, newest first
     */
    public SecReports(SecHttp.Transport transport, Clock clock, int lookbackDays, int maxFilings) {
        this(transport, new SecDirectory(transport), clock, lookbackDays, maxFilings);
    }

    private SecReports(SecHttp.Transport transport, SecDirectory directory, Clock clock, int lookbackDays, int maxFilings) {
        this.transport = transport;
        this.directory = directory;
        this.symbols = new SecSymbols(directory);
        this.clock = clock;
        this.lookbackDays = lookbackDays;
        this.maxFilings = maxFilings;
    }

    /** The companies' own mandatory announcements as company news, read through the same access and symbol list. */
    public SecFilingNews filingNews() {
        return new SecFilingNews(transport, directory, java.time.Duration.ofDays(120), 40);
    }

    /** The text of a filed document with its attached press release, read through the same access. */
    public SecFilingText filingText() {
        return new SecFilingText(transport);
    }

    /** The symbol list this source reads, e.g. to find a symbol by company name. */
    public SecSymbols symbols() {
        return symbols;
    }

    /** The companies' own figures from their reports, read through the same access and symbol list. */
    public SecCompanies companies() {
        return new SecCompanies(transport, directory, symbols, clock);
    }

    /** The company name the SEC lists for a ticker symbol; empty when unknown or the list cannot be read. */
    public Optional<String> companyName(String symbol) {
        try {
            return directory.byTicker(symbol).map(SecDirectory.Company::title).filter(title -> !title.isBlank());
        } catch (IllegalStateException unavailable) {
            return Optional.empty();
        }
    }

    @Override public String provider() {
        return "sec";
    }

    @Override public String label() {
        return "SEC EDGAR";
    }

    @Override public String accessNote() {
        return "Automatischer Abruf der Originalmeldungen (Forms 4 und 144) bei der SEC, letzte " + lookbackDays + " Tage";
    }

    @Override public List<InsiderTransaction> load(String symbol, Set<String> knownFilingIds) {
        SecDirectory.Company company = directory.byTicker(symbol)
                .orElseThrow(() -> new NotCovered("Die SEC führt kein Unternehmen mit dem Symbol " + symbol + "."));
        JsonNode recent;
        try {
            recent = json.readTree(get(transport, URI.create(String.format(SUBMISSIONS, company.paddedCik()))).body())
                    .path("filings").path("recent");
        } catch (IOException unreadable) {
            throw new IllegalStateException("Meldungsverzeichnis der SEC ist nicht lesbar.");
        }
        JsonNode forms = recent.path("form");
        if (!forms.isArray()) throw new IllegalStateException("Meldungsverzeichnis der SEC hat ein unbekanntes Format.");
        LocalDate oldest = LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(lookbackDays);
        List<InsiderTransaction> result = new ArrayList<>();
        int fetched = 0;
        List<String> unreadable = new ArrayList<>();
        IllegalStateException first = null;
        for (int index = 0; index < forms.size() && fetched < maxFilings; index++) {
            String form = forms.get(index).asText("");
            if (!FORMS.contains(form)) continue;
            String accession = recent.path("accessionNumber").path(index).asText("");
            String document = recent.path("primaryDocument").path(index).asText("");
            LocalDate filed = day(recent.path("filingDate").path(index).asText(""));
            if (accession.isBlank() || document.isBlank() || filed == null || filed.isBefore(oldest)) continue;
            if (knownFilingIds != null && knownFilingIds.contains(accession)) continue;
            Instant published = instant(recent.path("acceptanceDateTime").path(index).asText(""), filed);
            String folder = accession.replace("-", "");
            // The index names the styled view (xsl…/file.xml); the report itself is the same file without that folder.
            String raw = document.contains("/") ? document.substring(document.lastIndexOf('/') + 1) : document;
            if (!raw.toLowerCase(java.util.Locale.ROOT).endsWith(".xml")) continue;
            fetched++;
            try {
                String xml = get(transport, URI.create(String.format(ARCHIVE, company.cik(), folder, raw))).body();
                result.addAll(SecFilingReader.read(xml, form, accession, company.ticker(), published,
                        String.format(ARCHIVE, company.cik(), folder, document)));
            } catch (IllegalStateException problem) {
                unreadable.add(accession);
                if (first == null) first = problem;
            }
        }
        // One unreadable report must not hide the others; when nothing at all could be read, say so.
        if (result.isEmpty() && !unreadable.isEmpty()) {
            if (first instanceof SourceTrouble refused) throw refused;
            throw new IllegalStateException(unreadable.size() + " Meldungen der SEC konnten nicht gelesen werden: " + first.getMessage());
        }
        return result;
    }

    static SecHttp.Response get(SecHttp.Transport transport, URI address) {
        return checked(answer(transport, address));
    }

    /** The text under an address; empty when the SEC has nothing there. */
    static Optional<String> find(SecHttp.Transport transport, URI address) {
        SecHttp.Response response = answer(transport, address);
        return response.status() == 404 ? Optional.empty() : Optional.of(checked(response).body());
    }

    private static SecHttp.Response answer(SecHttp.Transport transport, URI address) {
        try {
            return transport.get(address);
        } catch (IOException failure) {
            throw new IllegalStateException(unreachable(failure));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Der Abruf wurde abgebrochen.");
        }
    }

    /** What kept the request from being answered at all, e.g. no connection or no answer in time. */
    static String unreachable(IOException failure) {
        return Unreached.describe("Die SEC", failure);
    }

    static SecHttp.Response checked(SecHttp.Response response) {
        if (response.status() == 403) {
            throw SourceTrouble.refused(SourceNeed.Kind.CONTACT, "Die SEC lehnt den Abruf ab. Sie verlangt eine Kontaktangabe im Abruf; bitte unter „SEC-Kontaktangabe“ eintragen.");
        }
        if (response.status() == 429) throw new IllegalStateException("Die SEC meldet zu viele Anfragen. Bitte später erneut versuchen.");
        if (response.status() == 404) throw new IllegalStateException("Die SEC kennt die angefragte Adresse nicht.");
        if (response.status() != 200) throw new IllegalStateException("Die SEC antwortet mit Status " + response.status() + ".");
        return response;
    }

    private static LocalDate day(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }

    /** Acceptance time as the index states it; when it is missing, the end of the filing day in New York. */
    private static Instant instant(String text, LocalDate filed) {
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException unreadable) {
            return filed.plusDays(1).atStartOfDay(java.time.ZoneId.of("America/New_York")).toInstant();
        }
    }
}
