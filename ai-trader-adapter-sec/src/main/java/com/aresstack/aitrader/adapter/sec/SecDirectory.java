package com.aresstack.aitrader.adapter.sec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** The SEC's list of ticker symbols with company number and name, read once per session. */
final class SecDirectory {
    static final URI TICKERS = URI.create("https://www.sec.gov/files/company_tickers.json");

    record Company(String cik, String ticker, String title) {
    }

    private final SecHttp.Transport transport;
    private final ObjectMapper json = new ObjectMapper();
    private Map<String, Company> byTicker;
    private String lastFailure;
    private long failedAt;

    SecDirectory(SecHttp.Transport transport) {
        this.transport = transport;
    }

    synchronized Optional<Company> byTicker(String ticker) {
        return Optional.ofNullable(companies().get(key(ticker)));
    }

    synchronized List<Company> all() {
        return new ArrayList<>(companies().values());
    }

    private Map<String, Company> companies() {
        if (byTicker != null) return byTicker;
        // After a failure the list is not asked again for ten minutes, so an unreachable SEC costs one wait, not one per window.
        if (lastFailure != null && System.currentTimeMillis() - failedAt < 600_000) throw new IllegalStateException(lastFailure);
        SecHttp.Response response;
        try {
            response = SecReports.get(transport, TICKERS);
        } catch (IllegalStateException failure) {
            lastFailure = failure.getMessage();
            failedAt = System.currentTimeMillis();
            throw failure;
        }
        lastFailure = null;
        Map<String, Company> result = new LinkedHashMap<>();
        try {
            JsonNode root = json.readTree(response.body());
            for (JsonNode node : root) {
                String ticker = node.path("ticker").asText("");
                if (ticker.isBlank() || !node.path("cik_str").canConvertToLong()) continue;
                result.putIfAbsent(key(ticker), new Company(String.valueOf(node.path("cik_str").asLong()), ticker,
                        node.path("title").asText("")));
            }
        } catch (IOException unreadable) {
            throw new IllegalStateException("Symbolliste der SEC ist nicht lesbar.");
        }
        if (result.isEmpty()) throw new IllegalStateException("Symbolliste der SEC ist leer.");
        byTicker = result;
        return result;
    }

    /** Share classes are written BRK.B, BRK-B or BRK/B depending on the source. */
    static String key(String ticker) {
        return ticker == null ? "" : ticker.strip().toUpperCase(Locale.ROOT).replace('.', '-').replace('/', '-');
    }
}
