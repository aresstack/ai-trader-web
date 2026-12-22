package com.aresstack.aitrader.adapter.feeds;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The feeds the user has switched on, read as one additional news source. One unreadable feed does
 * not hide the others; the source only fails when no feed at all could be read.
 */
public final class FeedNews implements ExternalNewsPort {
    public static final String PROVIDER = "feeds";

    /** One GET request. */
    public interface Transport {
        Response get(URI address) throws IOException, InterruptedException;
    }

    public record Response(int status, String body) {
    }

    private final Supplier<List<FeedSource>> sources;
    private final Transport transport;
    private final Map<String, String> failures = new ConcurrentHashMap<>();
    private volatile int lastRead;

    /** @param sources the feeds to read, asked again for every load so a changed selection applies at once */
    public FeedNews(Supplier<List<FeedSource>> sources, Transport transport) {
        this.sources = sources;
        this.transport = transport;
    }

    @Override public String provider() {
        return PROVIDER;
    }

    @Override public String label() {
        return "Feeds";
    }

    @Override public String accessNote() {
        StringBuilder text = new StringBuilder("Automatischer Abruf öffentlich angebotener RSS-Feeds ohne Abonnement");
        if (lastRead > 0) text.append(", zuletzt ").append(lastRead).append(" gelesen");
        if (!failures.isEmpty()) text.append("; nicht lesbar: ").append(String.join(", ", new java.util.TreeSet<>(failures.values())));
        return text.toString();
    }

    @Override public List<ExternalNewsItem> marketNews(Instant now) {
        return read(null, now);
    }

    @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
        if (symbol == null || symbol.isBlank()) throw new IllegalStateException("Kein Symbol für die Unternehmens-Feeds.");
        return read(symbol.strip().toUpperCase(Locale.ROOT), now);
    }

    private List<ExternalNewsItem> read(String symbol, Instant now) {
        List<FeedSource> wanted = new ArrayList<>();
        for (FeedSource source : sources.get()) {
            if (!(symbol == null ? source.marketUrl() : source.companyUrl()).isEmpty()) wanted.add(source);
        }
        if (wanted.isEmpty()) {
            throw new IllegalStateException(symbol == null ? "Kein allgemeiner Feed eingeschaltet."
                    : "Kein Feed mit Unternehmensmeldungen eingeschaltet.");
        }
        List<ExternalNewsItem> items = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        int read = 0;
        for (FeedSource source : wanted) {
            String key = source.id() + "|" + (symbol == null ? "" : symbol);
            try {
                String address = symbol == null ? source.marketUrl()
                        : source.companyUrl().replace(FeedSource.SYMBOL, URLEncoder.encode(symbol, StandardCharsets.UTF_8));
                items.addAll(FeedReader.read(get(URI.create(address)), PROVIDER, source, symbol, now));
                failures.remove(key);
                read++;
            } catch (RuntimeException problem) {
                String reason = problem.getMessage() == null ? "nicht lesbar" : problem.getMessage();
                failures.put(key, source.label() + " (" + reason + ")");
                failed.add(source.label() + ": " + reason);
            }
        }
        lastRead = read;
        if (read == 0) throw new IllegalStateException(String.join("; ", failed));
        return items;
    }

    private String get(URI address) {
        Response response;
        try {
            response = transport.get(address);
        } catch (IOException failure) {
            throw new IllegalStateException("nicht erreichbar");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf abgebrochen");
        }
        if (response.status() == 403 || response.status() == 429) {
            throw new IllegalStateException("Abruf abgelehnt (HTTP " + response.status() + ")");
        }
        if (response.status() != 200) throw new IllegalStateException("HTTP " + response.status());
        return response.body();
    }
}
