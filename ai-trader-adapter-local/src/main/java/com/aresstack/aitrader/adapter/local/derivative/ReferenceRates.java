package com.aresstack.aitrader.adapter.local.derivative;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.trading.derivative.InterestRateSource;
import com.aresstack.aitrader.application.trading.derivative.RateTable;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reference interest rates for EUR and USD, kept in a local file and refreshed from the public
 * publications of the European Central Bank and the U.S. Treasury. A valuation never waits for the
 * network: it answers from the file and starts a refresh in the background when the file is older
 * than {@link #REFRESH_AFTER}. Offline, the last stored rates stay in use and age visibly.
 */
public final class ReferenceRates implements InterestRateSource {
    /** One GET request returning the body, or throwing when the answer is no success. */
    @FunctionalInterface
    public interface Transport {
        String get(URI address) throws IOException, InterruptedException;
    }

    static final Duration REFRESH_AFTER = Duration.ofHours(12);
    /** After a failed refresh, wait this long before the next attempt. */
    static final Duration RETRY_AFTER = Duration.ofMinutes(30);
    /** History kept for replays. */
    static final int HISTORY_YEARS = 3;
    private static final int SCHEMA = 1;
    private static final String ECB = "https://data-api.ecb.europa.eu/service/data/";
    private static final String TREASURY = "https://home.treasury.gov/resource-center/data-chart-center/interest-rates/daily-treasury-rates.csv/";

    private final VersionedJsonFile file;
    private final Clock clock;
    private final Executor worker;
    private final Transport transport;
    private final AtomicBoolean refreshing = new AtomicBoolean();
    private final Map<String, NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>>> curves = new LinkedHashMap<>();
    private volatile RateTable table = new RateTable(Map.of());
    private volatile Instant fetchedAt;
    private volatile Instant lastAttempt;
    private volatile String lastError = "";

    public ReferenceRates(Path directory, Clock clock, Executor worker) {
        this(directory, clock, worker, ReferenceRates::download);
    }

    ReferenceRates(Path directory, Clock clock, Executor worker, Transport transport) {
        this.file = new VersionedJsonFile(directory.resolve("reference-rates.json"), SCHEMA, TradingContracts.VERSION, null);
        this.clock = clock;
        this.worker = worker;
        this.transport = transport;
        load();
    }

    @Override public Sourced<BigDecimal> rate(String currency, LocalDate on, long tenorDays) {
        refreshIfDue();
        return table.rate(currency, on, tenorDays);
    }

    /** When the rates were last fetched successfully; {@code null} when never. */
    public Instant fetchedAt() {
        return fetchedAt;
    }

    /** The reason the last refresh failed; empty after a success. */
    public String lastError() {
        return lastError;
    }

    private void refreshIfDue() {
        Instant now = clock.instant();
        if (fetchedAt != null && now.isBefore(fetchedAt.plus(REFRESH_AFTER))) return;
        if (lastAttempt != null && now.isBefore(lastAttempt.plus(RETRY_AFTER))) return;
        if (!refreshing.compareAndSet(false, true)) return;
        lastAttempt = now;
        try {
            worker.execute(() -> {
                try {
                    refresh();
                } finally {
                    refreshing.set(false);
                }
            });
        } catch (RuntimeException e) {
            refreshing.set(false);
        }
    }

    /** Fetch both publications and store what could be read; one failing does not discard the other. */
    synchronized void refresh() {
        LocalDate today = LocalDate.now(clock);
        StringBuilder errors = new StringBuilder();
        boolean any = false;
        LocalDate from = startDay("EUR", today);
        String[][] euro = {{"EZB Zinskurve", "YC/B.U2.EUR.4F.G_N_A.SV_C_YM.SR_3M+SR_6M+SR_1Y+SR_2Y+SR_3Y"}, {"EZB Tagesgeld", "EST/B.EU000A2X2A25.WT"}};
        for (String[] publication : euro) {
            try {
                any |= merge("EUR", PublishedRates.ecb(transport.get(URI.create(ECB + publication[1] + "?format=csvdata&startPeriod=" + from))));
            } catch (IOException | RuntimeException e) {
                errors.append(publication[0]).append(": ").append(e.getMessage()).append(' ');
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        try {
            for (int year = startDay("USD", today).getYear(); year <= today.getYear(); year++) {
                String csv = transport.get(URI.create(TREASURY + year + "/all?type=daily_treasury_yield_curve&field_tdr_date_value=" + year + "&page&_format=csv"));
                any |= merge("USD", PublishedRates.treasury(csv));
            }
        } catch (IOException | RuntimeException e) {
            errors.append("US-Schatzamt: ").append(e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        lastError = errors.toString().strip();
        if (!any) return;
        if (lastError.isEmpty()) fetchedAt = clock.instant();
        LocalDate oldest = today.minusYears(HISTORY_YEARS + 1);
        curves.values().forEach(byDay -> byDay.headMap(oldest, false).clear());
        publish();
        save();
    }

    /** Ask only for what is missing: from a week before the latest stored day, else the whole history. */
    private LocalDate startDay(String currency, LocalDate today) {
        NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> known = curves.get(currency);
        return known == null || known.isEmpty() ? today.minusYears(HISTORY_YEARS) : known.lastKey().minusDays(7);
    }

    private boolean merge(String currency, NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> read) {
        if (read.isEmpty()) return false;
        NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> known = curves.computeIfAbsent(currency, ignored -> new TreeMap<>());
        read.forEach((day, curve) -> known.computeIfAbsent(day, ignored -> new TreeMap<>()).putAll(curve));
        return true;
    }

    private void publish() {
        Map<String, RateTable.Series> series = new LinkedHashMap<>();
        if (curves.containsKey("EUR")) series.put("EUR", new RateTable.Series(PublishedRates.ECB_SOURCE, RateTable.Convention.CONTINUOUS, curves.get("EUR")));
        if (curves.containsKey("USD")) series.put("USD", new RateTable.Series(PublishedRates.TREASURY_SOURCE, RateTable.Convention.SEMI_ANNUAL, curves.get("USD")));
        table = new RateTable(series);
    }

    private synchronized void load() {
        JsonNode data = file.read().orElse(null);
        if (data == null) return;
        if (data.hasNonNull("fetchedAt")) {
            try {
                fetchedAt = Instant.parse(data.get("fetchedAt").asText());
            } catch (RuntimeException ignored) {
                fetchedAt = null;
            }
        }
        JsonNode currencies = data.path("currencies");
        currencies.fieldNames().forEachRemaining(currency -> {
            NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> byDay = new TreeMap<>();
            currencies.get(currency).fields().forEachRemaining(day -> {
                NavigableMap<Integer, BigDecimal> curve = new TreeMap<>();
                day.getValue().fields().forEachRemaining(point -> {
                    try {
                        curve.put(Integer.parseInt(point.getKey()), point.getValue().decimalValue());
                    } catch (RuntimeException ignored) {
                        // Skip a damaged entry; the next refresh replaces it.
                    }
                });
                try {
                    if (!curve.isEmpty()) byDay.put(LocalDate.parse(day.getKey()), curve);
                } catch (RuntimeException ignored) {
                    // Skip a damaged day.
                }
            });
            if (!byDay.isEmpty()) curves.put(currency, byDay);
        });
        publish();
    }

    private void save() {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        if (fetchedAt != null) data.put("fetchedAt", fetchedAt.toString());
        ObjectNode currencies = data.putObject("currencies");
        curves.forEach((currency, byDay) -> {
            ObjectNode days = currencies.putObject(currency);
            byDay.forEach((day, curve) -> {
                ObjectNode points = days.putObject(day.toString());
                curve.forEach((tenor, rate) -> points.put(String.valueOf(tenor), rate));
            });
        });
        try {
            file.write(data);
        } catch (RuntimeException e) {
            lastError = "Zinsdatei nicht schreibbar: " + e.getMessage();
        }
    }

    private static String download(URI address) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
        HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(60))
                .header("User-Agent", "AiTrader").header("Accept", "text/csv").GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) throw new IOException("HTTP " + response.statusCode());
        return response.body();
    }
}
