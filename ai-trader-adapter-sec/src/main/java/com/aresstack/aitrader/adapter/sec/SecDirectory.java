package com.aresstack.aitrader.adapter.sec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * The companies the SEC knows, with ticker symbol, company number and name. The SEC hands its current list only
 * to a client that names a contact; filings and figures themselves need none. So without a contact, or when the
 * SEC does not answer, the list shipped with the application stands in, and a US company is found either way.
 */
final class SecDirectory {
    static final URI TICKERS = URI.create("https://www.sec.gov/files/company_tickers.json");
    /** Day of the shipped list. */
    static final LocalDate SHIPPED_ON = LocalDate.of(2026, 12, 25);
    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.adapter.sec");
    private static final long PAUSE_AFTER_FAILURE = 600_000;

    /**
     * @param cik        the company number without leading zeros
     * @param earlierCik the number the company reported under before a reorganisation; empty when it always was the same
     */
    record Company(String cik, String ticker, String title, String earlierCik) {
        /** The number as the SEC's addresses want it. */
        String paddedCik() {
            return padded(cik);
        }
    }

    private final SecHttp.Transport transport;
    private final BooleanSupplier contactKnown;
    private final ObjectMapper json = new ObjectMapper();
    private Map<String, Company> current;
    private long failedAt;

    SecDirectory(SecHttp.Transport transport) {
        this(transport, () -> true);
    }

    /** @param contactKnown whether requests carry a contact; without one the current list is not even asked for */
    SecDirectory(SecHttp.Transport transport, BooleanSupplier contactKnown) {
        this.transport = transport;
        this.contactKnown = contactKnown;
    }

    Optional<Company> byTicker(String ticker) {
        String key = key(ticker);
        Company company = companies().get(key);
        return Optional.ofNullable(company != null ? company : Shipped.BY_TICKER.get(key));
    }

    /** The company behind a share of the shipped list, whatever country its ISIN names; exact, not guessed from a name. */
    Optional<Company> byIsin(String isin) {
        String[] share = isin == null ? null : Shipped.BY_ISIN.get(isin.strip().toUpperCase(Locale.ROOT));
        if (share == null) return Optional.empty();
        return Optional.of(byTicker(share[0]).filter(company -> company.cik().equals(share[1]))
                // The share's ticker changed since: the company number stays.
                .or(() -> all().stream().filter(company -> company.cik().equals(share[1])).findFirst())
                .orElseGet(() -> new Company(share[1], share[0], "", "")));
    }

    /** Every company with the ISIN of its shares as far as the shipped list knows it, otherwise empty. */
    List<Map.Entry<Company, String>> withIsin() {
        Map<String, String> isins = new LinkedHashMap<>();
        Shipped.BY_ISIN.forEach((isin, share) -> isins.putIfAbsent(key(share[0]), isin));
        List<Map.Entry<Company, String>> result = new ArrayList<>();
        for (Company company : all()) result.add(Map.entry(company, isins.getOrDefault(key(company.ticker()), "")));
        return result;
    }

    List<Company> all() {
        return new ArrayList<>(companies().values());
    }

    /** Whether the current list of the SEC is in use; otherwise the one shipped with the application. */
    synchronized boolean live() {
        return current != null;
    }

    private synchronized Map<String, Company> companies() {
        if (current != null) return current;
        // After a failure the list is not asked again for ten minutes, so an unreachable SEC costs one wait, not one per window.
        if (!contactKnown.getAsBoolean() || failedAt != 0 && System.currentTimeMillis() - failedAt < PAUSE_AFTER_FAILURE) {
            return Shipped.BY_TICKER;
        }
        try {
            current = read(SecReports.get(transport, TICKERS).body());
            return current;
        } catch (IllegalStateException failure) {
            failedAt = System.currentTimeMillis();
            LOG.log(System.Logger.Level.INFO, "Aktuelle Symbolliste der SEC nicht gelesen ({0}); es gilt die mitgelieferte vom {1}.",
                    failure.getMessage(), SHIPPED_ON);
            return Shipped.BY_TICKER;
        }
    }

    private Map<String, Company> read(String body) {
        Map<String, Company> result = new LinkedHashMap<>();
        try {
            JsonNode root = json.readTree(body);
            for (JsonNode node : root) {
                String ticker = node.path("ticker").asText("");
                if (ticker.isBlank() || !node.path("cik_str").canConvertToLong()) continue;
                String cik = String.valueOf(node.path("cik_str").asLong());
                result.putIfAbsent(key(ticker), new Company(cik, ticker, node.path("title").asText(""),
                        Shipped.EARLIER.getOrDefault(cik, "")));
            }
        } catch (IOException unreadable) {
            throw new IllegalStateException("Symbolliste der SEC ist nicht lesbar.");
        }
        if (result.isEmpty()) throw new IllegalStateException("Symbolliste der SEC ist leer.");
        return result;
    }

    /** Share classes are written BRK.B, BRK-B or BRK/B depending on the source. */
    static String key(String ticker) {
        return ticker == null ? "" : ticker.strip().toUpperCase(Locale.ROOT).replace('.', '-').replace('/', '-');
    }

    static String padded(String cik) {
        return "0".repeat(Math.max(0, 10 - cik.length())) + cik;
    }

    /** The lists in this module's resources, read once when first needed. */
    private static final class Shipped {
        static final Map<String, Company> BY_TICKER = new LinkedHashMap<>();
        static final Map<String, String[]> BY_ISIN = new LinkedHashMap<>();
        static final Map<String, String> EARLIER = new LinkedHashMap<>();

        static {
            for (String[] row : rows("company-tickers.tsv", 3)) {
                String earlier = row.length > 3 ? row[3] : "";
                BY_TICKER.putIfAbsent(key(row[0]), new Company(row[1], row[0], row[2], earlier));
                if (!earlier.isEmpty()) EARLIER.put(row[1], earlier);
            }
            for (String[] row : rows("us-shares.tsv", 3)) BY_ISIN.put(row[0], new String[]{row[1], row[2]});
        }

        private static List<String[]> rows(String resource, int columns) {
            List<String[]> rows = new ArrayList<>();
            try (InputStream stream = SecDirectory.class.getResourceAsStream(resource)) {
                if (stream == null) throw new IllegalStateException(resource + " fehlt im Programm.");
                BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    String[] row = line.split("\t", -1);
                    if (row.length >= columns) rows.add(row);
                }
            } catch (IOException unreadable) {
                throw new IllegalStateException(resource + " ist nicht lesbar.", unreadable);
            }
            return rows;
        }
    }
}
