package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.context.InterestRatesPort;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The overnight reference rates the Federal Reserve Bank of New York publishes: the effective federal funds
 * rate, the Fed's target range for it, and SOFR. Public, without a key; the bank's terms allow automatic reading
 * and ask for the notice returned by {@link #notice()} wherever the figures are shown.
 */
public final class NewYorkFedRates implements InterestRatesPort {
    public static final String HOST = "markets.newyorkfed.org";
    static final String ADDRESS = "https://" + HOST + "/api/rates/all/search.json";
    /** The range the Federal Reserve sets for the federal funds rate: what is meant by the US key rate. */
    public static final String TARGET_LOW = "FEDLOW";
    public static final String TARGET_HIGH = "FEDHIGH";
    private static final Map<String, String> NAMES = new LinkedHashMap<>();

    static {
        NAMES.put(TARGET_LOW, "Leitzins der USA, untere Grenze des Zielbands der Fed");
        NAMES.put(TARGET_HIGH, "Leitzins der USA, obere Grenze des Zielbands der Fed");
        NAMES.put("EFFR", "Effektiver Leitzins der USA (Federal Funds Rate)");
        NAMES.put("SOFR", "SOFR (besicherter Tagesgeldsatz in Dollar)");
    }

    private final ContextHttp.Transport transport;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();

    public NewYorkFedRates(ContextHttp.Transport transport, Clock clock) {
        this.transport = transport;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    @Override public String provider() {
        return "ny-fed";
    }

    @Override public String label() {
        return "Tagesgeldsätze (Federal Reserve Bank of New York)";
    }

    @Override public String notice() {
        return "Die Referenzzinssätze unterliegen den Nutzungsbedingungen auf newyorkfed.org. Die New York Fed ist für "
                + "die Wiedergabe durch AiTrader nicht verantwortlich und billigt oder empfiehlt sie nicht.";
    }

    @Override public List<RateQuote> recent(int days) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        // Weekends and holidays have no rate: ask for a span that surely holds the wanted number of days.
        URI address = URI.create(ADDRESS + "?startDate=" + today.minusDays(days * 2L + 7) + "&endDate=" + today);
        ContextHttp.Response response = ContextHttp.ask(transport, ContextHttp.Request.get(address), "Die New York Fed");
        if (response.status() != 200) throw new IllegalStateException("Die New York Fed antwortet mit Status " + response.status());
        List<RateQuote> all = parse(response.body());
        if (all.isEmpty()) throw new IllegalStateException("Die New York Fed hat keine Sätze geliefert");
        List<RateQuote> result = new ArrayList<>();
        for (String id : NAMES.keySet()) {
            all.stream().filter(rate -> rate.id().equals(id)).sorted(Comparator.comparing(RateQuote::day).reversed())
                    .limit(days).forEach(result::add);
        }
        return result;
    }

    List<RateQuote> parse(String body) {
        JsonNode rates;
        try {
            rates = json.readTree(body).path("refRates");
        } catch (IOException unreadable) {
            throw new IllegalStateException("Antwort der New York Fed ist nicht lesbar");
        }
        List<RateQuote> result = new ArrayList<>();
        for (JsonNode node : rates) {
            String type = node.path("type").asText("").toUpperCase(Locale.ROOT);
            if (!NAMES.containsKey(type) || !node.path("percentRate").isNumber()) continue;
            String note = "";
            if (node.path("targetRateFrom").isNumber() && node.path("targetRateTo").isNumber()) {
                note = String.format(Locale.ROOT, "Zielband der Fed %.2f bis %.2f %%", node.path("targetRateFrom").asDouble(),
                        node.path("targetRateTo").asDouble());
            }
            try {
                LocalDate day = LocalDate.parse(node.path("effectiveDate").asText(""));
                if (!note.isEmpty()) {
                    result.add(new RateQuote(TARGET_LOW, NAMES.get(TARGET_LOW), "Leitzins USA", day, node.path("targetRateFrom").asDouble(), ""));
                    result.add(new RateQuote(TARGET_HIGH, NAMES.get(TARGET_HIGH), "Leitzins USA", day, node.path("targetRateTo").asDouble(), ""));
                }
                result.add(new RateQuote(type, NAMES.get(type), "Tagesgeldsätze USA", day, node.path("percentRate").asDouble(), note));
            } catch (RuntimeException unreadable) {
                // A row without a readable day is left out.
            }
        }
        return result;
    }
}
