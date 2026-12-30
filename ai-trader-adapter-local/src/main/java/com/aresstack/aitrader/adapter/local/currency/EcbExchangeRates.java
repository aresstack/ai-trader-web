package com.aresstack.aitrader.adapter.local.currency;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.sources.RequestReport;
import com.aresstack.aitrader.application.sources.Unreached;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;

/**
 * The euro reference rates of the European Central Bank since 1999, kept in a local file. The file is read
 * and refreshed in the background; whoever asks gets the rates at hand at once. The first time the whole
 * history is fetched (1.5 MB), later only the last days, and only after a working day whose rates are not
 * here yet. Offline, the stored rates stay in use with their day.
 *
 * <p>The bank allows free use of its statistics when the source is named; every rate carries {@link #LABEL}.
 */
public final class EcbExchangeRates implements ReferenceRateSource {
    public static final String LABEL = "Referenzkurs der EZB";
    static final String FILE = "exchange-rates.json";
    private static final String ADDRESS = "https://data-api.ecb.europa.eu/service/data/EXR/D..EUR.SP00.A?detail=dataonly&format=csvdata";
    private static final int SCHEMA = 1;
    /** The rates of a working day are published at about 16:00. */
    private static final LocalTime PUBLISHED = LocalTime.of(16, 15);
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    static final Duration RETRY_AFTER_FAILURE = Duration.ofMinutes(30);
    /** The bank had nothing newer: it publishes late, or the day is a bank holiday. */
    static final Duration RETRY_AFTER_NOTHING_NEW = Duration.ofHours(2);
    /** Days read again with every refresh, for the rare correction of a published rate. */
    private static final int OVERLAP_DAYS = 7;
    private static final System.Logger LOG = System.getLogger(EcbExchangeRates.class.getName());

    /** One GET request returning the text of a successful answer; fails otherwise. */
    @FunctionalInterface
    interface Transport {
        BufferedReader get(URI address) throws IOException, InterruptedException;
    }

    private final VersionedJsonFile file;
    private final Clock clock;
    private final Executor worker;
    private final RequestReport requests;
    private final Transport transport;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile ReferenceRateTable table = ReferenceRateTable.empty();
    private volatile Instant nextAttempt = Instant.MIN;
    private volatile String problem = "";
    private volatile boolean loaded;

    /** @param requests told how every request to the bank went */
    public EcbExchangeRates(Path directory, Clock clock, Executor worker, RequestReport requests) {
        this(directory, clock, worker, requests, EcbExchangeRates::download);
    }

    EcbExchangeRates(Path directory, Clock clock, Executor worker, RequestReport requests, Transport transport) {
        this.file = new VersionedJsonFile(directory.resolve(FILE), SCHEMA, TradingContracts.VERSION, null);
        this.clock = clock;
        this.worker = worker;
        this.requests = requests;
        this.transport = transport;
        refreshIfDue();
    }

    @Override public ReferenceRateTable table() {
        refreshIfDue();
        return table;
    }

    @Override public String problem() {
        return problem;
    }

    @Override public void readAgain() {
        if (problem.isEmpty()) return;
        nextAttempt = Instant.MIN;
        refreshIfDue();
    }

    @Override public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void refreshIfDue() {
        Instant now = clock.instant();
        if (loaded && !due(now) || !busy.compareAndSet(false, true)) return;
        try {
            worker.execute(() -> {
                try {
                    if (!loaded) load();
                    if (due(clock.instant())) refresh();
                } finally {
                    busy.set(false);
                }
            });
        } catch (RuntimeException refused) {
            // The worker is closing down.
            busy.set(false);
        }
    }

    /** Whether a working day has been published that is not here, and the last attempt was a while ago. */
    private boolean due(Instant now) {
        if (now.isBefore(nextAttempt)) return false;
        LocalDate newest = table.lastDay().orElse(null);
        return newest == null || newest.isBefore(lastPublished(now));
    }

    /** The newest working day whose rates are out; bank holidays are not known here and cost a small request. */
    static LocalDate lastPublished(Instant now) {
        ZonedDateTime local = now.atZone(ZONE);
        LocalDate day = local.toLocalTime().isBefore(PUBLISHED) ? local.toLocalDate().minusDays(1) : local.toLocalDate();
        while (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) day = day.minusDays(1);
        return day;
    }

    private void refresh() {
        nextAttempt = clock.instant().plus(RETRY_AFTER_FAILURE);
        LocalDate newest = table.lastDay().orElse(null);
        String address = newest == null ? ADDRESS : ADDRESS + "&startPeriod=" + newest.minusDays(OVERLAP_DAYS);
        PublishedExchangeRates rates = copy(table);
        long asked = System.nanoTime();
        try (BufferedReader csv = transport.get(URI.create(address))) {
            if (rates.read(csv) == 0) {
                failed("Die Antwort der EZB enthält keine Wechselkurse.", asked);
                return;
            }
        } catch (IOException unreachable) {
            failed(Unreached.describe("Die EZB", unreachable), asked);
            return;
        } catch (RuntimeException unreadable) {
            failed("Die Antwort der EZB war nicht lesbar.", asked);
            return;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return;
        }
        problem = "";
        requests.answered(rates.rows().size(), Duration.ofNanos(System.nanoTime() - asked));
        if (rates.lastDay().equals(newest)) {
            // A correction of an earlier day comes along with the next new day.
            nextAttempt = clock.instant().plus(RETRY_AFTER_NOTHING_NEW);
            return;
        }
        publish(rates);
        save(rates);
    }

    private void failed(String reason, long asked) {
        problem = "Die Wechselkurse der EZB sind gerade nicht erreichbar.";
        requests.failed(reason, Duration.ofNanos(System.nanoTime() - asked));
    }

    private void publish(PublishedExchangeRates rates) {
        table = ReferenceRateTable.of(LABEL, rates.days(), rates.rows());
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Ein Empfänger der Referenzkurse ist gescheitert", failure);
            }
        }
    }

    private static PublishedExchangeRates copy(ReferenceRateTable table) {
        PublishedExchangeRates rates = new PublishedExchangeRates();
        table.forEach((day, currency, rate) -> rates.put(day, currency, rate));
        return rates;
    }

    private void load() {
        try {
            JsonNode data = file.read().orElse(null);
            if (data != null) {
                PublishedExchangeRates rates = new PublishedExchangeRates();
                List<LocalDate> days = new ArrayList<>();
                data.path("days").forEach(day -> days.add(LocalDate.parse(day.asText())));
                for (Map.Entry<String, JsonNode> row : data.path("perEuro").properties()) {
                    for (int i = 0; i < row.getValue().size() && i < days.size(); i++) {
                        double rate = row.getValue().get(i).asDouble(Double.NaN);
                        if (rate > 0) rates.put(days.get(i), row.getKey(), rate);
                    }
                }
                if (!rates.isEmpty()) publish(rates);
            }
        } catch (RuntimeException damaged) {
            LOG.log(System.Logger.Level.WARNING, "Gespeicherte Referenzkurse nicht lesbar, sie werden neu geladen: " + damaged.getMessage());
        } finally {
            loaded = true;
        }
    }

    private void save(PublishedExchangeRates rates) {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        data.put("source", "Europäische Zentralbank, Euro-Referenzkurse");
        ArrayNode days = data.putArray("days");
        rates.days().forEach(day -> days.add(day.toString()));
        ObjectNode perEuro = data.putObject("perEuro");
        for (Map.Entry<String, double[]> row : rates.rows().entrySet()) {
            ArrayNode values = perEuro.putArray(row.getKey());
            for (double rate : row.getValue()) {
                if (Double.isNaN(rate)) values.addNull();
                else values.add(rate);
            }
        }
        try {
            file.write(data);
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Referenzkurse nicht gespeichert: " + failure.getMessage());
        }
    }

    private static BufferedReader download(URI address) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
        HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(60)).header("User-Agent", "AiTrader")
                .header("Accept", "text/csv").header("Accept-Encoding", "gzip").GET().build();
        HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        InputStream body = response.body();
        if (response.statusCode() != 200) {
            body.close();
            throw new Unreached.Refused(response.statusCode());
        }
        boolean packed = response.headers().firstValue("Content-Encoding").map(encoding -> encoding.toLowerCase().contains("gzip")).orElse(false);
        return new BufferedReader(new InputStreamReader(packed ? new GZIPInputStream(body) : body, StandardCharsets.UTF_8));
    }
}
