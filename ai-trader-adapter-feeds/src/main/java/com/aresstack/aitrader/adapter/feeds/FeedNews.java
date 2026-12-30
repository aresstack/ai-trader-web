package com.aresstack.aitrader.adapter.feeds;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.sources.Unreached;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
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

        /** Reads an address behind which a normal web page may stand as well as a feed. */
        default Response page(URI address) throws IOException, InterruptedException {
            return get(address);
        }
    }

    /** @param from where the answer came from in the end, after every redirection; null when that is not known */
    public record Response(int status, String body, URI from) {
        public Response(int status, String body) {
            this(status, body, null);
        }
    }

    /**
     * How the reading of one feed went.
     *
     * @param failure why it gave nothing; empty when it could be read
     */
    public record Outcome(FeedSource feed, int items, String failure, Duration took) {
    }

    private final Supplier<List<FeedSource>> sources;
    private final Transport transport;
    private final Map<String, String> failures = new ConcurrentHashMap<>();
    private final Consumer<List<Outcome>> told;
    private volatile int lastRead;

    /** @param sources the feeds to read, asked again for every load so a changed selection applies at once */
    public FeedNews(Supplier<List<FeedSource>> sources, Transport transport) {
        this(sources, transport, null);
    }

    /** @param told hears after each load how every feed went; one failing feed otherwise only shows in the note */
    public FeedNews(Supplier<List<FeedSource>> sources, Transport transport, Consumer<List<Outcome>> told) {
        this.sources = sources;
        this.transport = transport;
        this.told = told == null ? outcomes -> { } : told;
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
            throw new SwitchedOff(symbol == null ? "Kein allgemeiner Feed eingeschaltet."
                    : "Kein Feed mit Unternehmensmeldungen eingeschaltet.");
        }
        List<ExternalNewsItem> items = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        List<Outcome> outcomes = new ArrayList<>();
        int read = 0;
        for (FeedSource source : wanted) {
            String key = source.id() + "|" + (symbol == null ? "" : symbol);
            long start = System.nanoTime();
            try {
                String address = symbol == null ? source.marketUrl()
                        : source.companyUrl().replace(FeedSource.SYMBOL, URLEncoder.encode(symbol, StandardCharsets.UTF_8));
                List<ExternalNewsItem> found = FeedReader.read(get(URI.create(address)), address, PROVIDER, source, symbol, now);
                items.addAll(found);
                failures.remove(key);
                read++;
                outcomes.add(new Outcome(source, found.size(), "", Duration.ofNanos(System.nanoTime() - start)));
            } catch (RuntimeException problem) {
                String reason = problem.getMessage() == null ? "nicht lesbar" : problem.getMessage();
                failures.put(key, source.label() + " (" + reason + ")");
                failed.add(source.label() + ": " + reason);
                outcomes.add(new Outcome(source, 0, reason, Duration.ofNanos(System.nanoTime() - start)));
            }
        }
        lastRead = read;
        told.accept(List.copyOf(outcomes));
        if (read == 0) throw new IllegalStateException(String.join("; ", failed));
        return items;
    }

    private String get(URI address) {
        Response response;
        try {
            response = transport.get(address);
        } catch (IOException failure) {
            String cause = Unreached.cause(failure);
            throw new IllegalStateException(cause.isEmpty() ? "nicht erreichbar" : cause);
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
