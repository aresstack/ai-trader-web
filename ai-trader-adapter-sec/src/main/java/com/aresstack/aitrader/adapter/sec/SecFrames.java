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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The SEC's answers about one figure of one period of all companies at once; each is kept for some hours. */
final class SecFrames {
    private static final String FRAME = "https://data.sec.gov/api/xbrl/frames/us-gaap/%s/USD/%s.json";
    private static final Duration FRESH = Duration.ofHours(6);

    /**
     * @param cik    the number of the filer the report is kept under
     * @param report the number of the newest report that states the figure for this period
     * @param end    the last day of the period, or the day of a balance
     */
    record Row(String cik, String report, LocalDate end) {
    }

    private record Kept(Instant read, List<Row> rows) {
    }

    private final SecHttp.Transport transport;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, Kept> kept = new HashMap<>();

    SecFrames(SecHttp.Transport transport, Clock clock) {
        this.transport = transport;
        this.clock = clock;
    }

    /**
     * Empty for a period nobody has reported yet.
     *
     * @param period as the SEC names it: "CY2026" for a year, "CY2026Q3I" for the balances at the end of a quarter
     */
    synchronized List<Row> rows(String figure, String period) {
        String frame = String.format(FRAME, figure, period);
        Kept known = kept.get(frame);
        if (known != null && Duration.between(known.read(), clock.instant()).compareTo(FRESH) < 0) return known.rows();
        String body = SecReports.find(transport, URI.create(frame)).orElse("{}");
        List<Row> rows = new ArrayList<>();
        try {
            for (JsonNode row : json.readTree(body).path("data")) {
                rows.add(new Row(row.path("cik").asText(), row.path("accn").asText(), LocalDate.parse(row.path("end").asText())));
            }
        } catch (IOException | DateTimeParseException unreadable) {
            throw new IllegalStateException("Die Geschäftszahlen der SEC sind nicht lesbar.");
        }
        kept.put(frame, new Kept(clock.instant(), List.copyOf(rows)));
        return rows;
    }
}
