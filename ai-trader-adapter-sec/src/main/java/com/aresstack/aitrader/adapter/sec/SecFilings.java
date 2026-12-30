package com.aresstack.aitrader.adapter.sec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Everything a company filed as data. The SEC keeps each report under the number of one of its filers: what a company
 * files together with a subsidiary may stand under the subsidiary. So the reports that the company's own answer lacks are
 * looked for there; the answer about one figure of all companies names the number a report is kept under.
 */
final class SecFilings {
    static final String FACTS = "https://data.sec.gov/api/xbrl/companyfacts/CIK%s.json";
    private static final Set<String> PERIODIC = Set.of("10-Q", "10-K", "20-F", "40-F");
    /** As far back as the last eight quarters need it. */
    private static final int TWO_YEARS = 760;
    /** A company keeps to the same subsidiary; what is not found after these the SEC does not have as data. */
    private static final int ATTEMPTS = 3;
    private static final Duration FRESH = Duration.ofHours(6);

    /** A quarterly or yearly report as the company's list of filings names it. */
    record Report(String form, LocalDate filed, LocalDate period, String number) {
        boolean wholeYear() {
            return !form.equals("10-Q");
        }
    }

    /**
     * @param index   the company's list of filings, null where the SEC did not hand it out
     * @param missing the reports of the last two years that the SEC does not have as data, newest first
     */
    record Filed(SecFigures figures, JsonNode index, List<Report> missing) {
    }

    private record Holders(Instant read, Map<String, String> byReport) {
    }

    private final SecHttp.Transport transport;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, Holders> holders = new HashMap<>();

    SecFilings(SecHttp.Transport transport, Clock clock) {
        this.transport = transport;
        this.clock = clock;
    }

    /** Empty when the company filed nothing as data, as many foreign ones do. */
    Optional<Filed> of(SecDirectory.Company company) {
        Optional<String> body = facts(company.paddedCik());
        // After a reorganisation the years before stand under the company's earlier number.
        Optional<String> earlier = company.earlierCik().isEmpty() ? Optional.empty() : facts(SecDirectory.padded(company.earlierCik()));
        if (body.isEmpty() && earlier.isEmpty()) return Optional.empty();
        SecFigures figures = new SecFigures();
        body.ifPresent(figures::add);
        earlier.ifPresent(figures::add);
        JsonNode index;
        try {
            index = index(company.paddedCik());
        } catch (IllegalStateException without) {
            // The figures stand on their own.
            return Optional.of(new Filed(figures, null, List.of()));
        }
        return Optional.of(new Filed(figures, index, addJoint(figures, reports(index))));
    }

    /** The company's list of filings with a few lines about it. */
    JsonNode index(String cik) {
        try {
            return json.readTree(SecReports.get(transport, URI.create(String.format(SecReports.SUBMISSIONS, cik))).body());
        } catch (IOException unreadable) {
            throw new IllegalStateException("Meldungsverzeichnis der SEC ist nicht lesbar.");
        }
    }

    /** Adds what stands under a subsidiary's number and returns the reports that are missing still. */
    private List<Report> addJoint(SecFigures figures, List<Report> reports) {
        List<Report> missing = missing(figures, reports);
        Set<Report> asked = new HashSet<>();
        try {
            while (asked.size() < ATTEMPTS) {
                Report report = missing.stream().filter(one -> !asked.contains(one)).findFirst().orElse(null);
                if (report == null) break;
                asked.add(report);
                Optional<String> found = holder(report).flatMap(cik -> facts(SecDirectory.padded(cik)));
                if (found.isEmpty()) continue;
                Set<String> wanted = missing.stream().map(Report::number).collect(Collectors.toSet());
                figures.add(found.get(), wanted::contains);
                missing = missing(figures, reports);
            }
        } catch (IllegalStateException unreachable) {
            // What was read before stands; the reports count as missing.
        }
        return missing;
    }

    private static List<Report> missing(SecFigures figures, List<Report> reports) {
        Set<String> read = figures.reports();
        return reports.stream().filter(report -> !read.contains(report.number())).toList();
    }

    private List<Report> reports(JsonNode index) {
        LocalDate oldest = LocalDate.now(clock).minusDays(TWO_YEARS);
        JsonNode recent = index.path("filings").path("recent");
        List<Report> reports = new ArrayList<>();
        for (int row = 0; row < recent.path("form").size(); row++) {
            String form = recent.path("form").get(row).asText("");
            if (!PERIODIC.contains(form)) continue;
            try {
                LocalDate filed = LocalDate.parse(recent.path("filingDate").path(row).asText(""));
                if (filed.isBefore(oldest)) continue;
                reports.add(new Report(form, filed, LocalDate.parse(recent.path("reportDate").path(row).asText("")), recent.path("accessionNumber").path(row).asText("")));
            } catch (DateTimeParseException unreadable) {
                // Without its dates a report cannot be looked for.
            }
        }
        return reports;
    }

    /** The number of the filer the SEC keeps a report under. */
    private Optional<String> holder(Report report) {
        if (!report.form().startsWith("10-")) return Optional.empty();
        // A year's profit and a quarter's balance: no later report states them again, which would count there instead.
        String frame = report.form().equals("10-K") ? String.format(SecMarketFigures.FRAME, "us-gaap", "NetIncomeLoss", "USD", "CY" + report.period().minusDays(182).getYear())
                : String.format(SecMarketFigures.FRAME, "us-gaap", "Assets", "USD", quarter(report.period()));
        return Optional.ofNullable(holders(frame).get(report.number()));
    }

    /** The calendar quarter whose end is closest, as the SEC names it for a balance, e.g. "CY2026Q2I". */
    private static String quarter(LocalDate day) {
        LocalDate closest = LocalDate.of(day.getYear() - 1, 12, 31);
        for (int month = 3; month <= 12; month += 3) {
            LocalDate end = LocalDate.of(day.getYear(), month, 1).plusMonths(1).minusDays(1);
            if (Math.abs(ChronoUnit.DAYS.between(end, day)) < Math.abs(ChronoUnit.DAYS.between(closest, day))) closest = end;
        }
        return "CY" + closest.getYear() + "Q" + closest.getMonthValue() / 3 + "I";
    }

    private synchronized Map<String, String> holders(String frame) {
        Holders known = holders.get(frame);
        if (known != null && Duration.between(known.read(), clock.instant()).compareTo(FRESH) < 0) return known.byReport();
        Map<String, String> byReport = new HashMap<>();
        try {
            for (JsonNode row : json.readTree(read(frame).orElse("{}")).path("data")) byReport.put(row.path("accn").asText(), row.path("cik").asText());
        } catch (IOException unreadable) {
            throw new IllegalStateException("Die Geschäftszahlen der SEC sind nicht lesbar.");
        }
        holders.put(frame, new Holders(clock.instant(), byReport));
        return byReport;
    }

    private Optional<String> facts(String cik) {
        return read(String.format(FACTS, cik));
    }

    /** Empty when the SEC has nothing under this address. */
    private Optional<String> read(String address) {
        try {
            SecHttp.Response response = transport.get(URI.create(address));
            return response.status() == 404 ? Optional.empty() : Optional.of(SecReports.checked(response).body());
        } catch (IOException failure) {
            throw new IllegalStateException(SecReports.unreachable(failure));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Der Abruf wurde abgebrochen.");
        }
    }
}
