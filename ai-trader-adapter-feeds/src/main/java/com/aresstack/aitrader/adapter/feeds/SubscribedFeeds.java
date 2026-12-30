package com.aresstack.aitrader.adapter.feeds;

import com.aresstack.aitrader.application.sources.Unreached;
import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.application.subscriptions.SubscriptionFeeds;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reads what a news subscription points at: any RSS or Atom feed, and searches through the two services that
 * answer a search as a feed. Nothing but the subscribed address is ever requested, each at most about twice an
 * hour, and of an article only headline, time, link and the feed's own short teaser are taken over.
 *
 * <p>Somebody who wants to follow a site gives the address of any of its pages. That page is read once to find the
 * feed it names, and never again: what is subscribed is the address of the feed.
 */
public final class SubscribedFeeds implements SubscriptionFeeds {
    public static final String GOOGLE = "google";
    public static final String GDELT = "gdelt";
    public static final String GOOGLE_HOST = "news.google.com";
    public static final String GDELT_HOST = "api.gdeltproject.org";
    /** Room between two requests to the same search service; Google answers faster series with refusals. */
    public static final Duration GOOGLE_PAUSE = Duration.ofSeconds(15);
    public static final Duration GDELT_PAUSE = Duration.ofMillis(5_500);

    private static final List<Engine> ENGINES = List.of(
            new Engine(GOOGLE, "Google News",
                    "Google stellt die Suche als Feed bereit und schreibt in den Feed, er sei allein für die Anzeige in "
                            + "einem persönlichen Feedreader zur privaten, nicht gewerblichen Nutzung gedacht. Automatische "
                            + "Programme schließt Googles robots.txt von dieser Adresse aus. Ohne Schlüssel, kein "
                            + "zugesagtes Limit; zu dichte Abrufe werden abgelehnt. Nur Überschrift, Verlag und ein Link "
                            + "über Google."),
            new Engine(GDELT, "GDELT",
                    "frei und ohne Schlüssel, vom Anbieter für automatische Abfragen gedacht, höchstens eine Abfrage "
                            + "alle fünf Sekunden; Nachrichtenseiten weltweit in vielen Sprachen, drei Tage zurück; nur "
                            + "Überschrift und Link"));

    /** From a page over the site's list of its feeds to the feed itself; a longer way is not worth asking for. */
    private static final int STEPS = 3;

    private final FeedNews.Transport transport;

    public SubscribedFeeds(FeedNews.Transport transport) {
        this.transport = transport;
    }

    @Override public List<Engine> engines() {
        return ENGINES;
    }

    @Override public List<Suggestion> suggestions() {
        return FeedCatalog.world();
    }

    @Override public String searchAddress(String engine, String query, String language, String country) {
        String words = query == null ? "" : query.strip().replaceAll("\\s+", " ");
        if (words.isEmpty()) throw new IllegalArgumentException("Wonach soll gesucht werden?");
        String lang = code(language, "en").toLowerCase(Locale.ROOT);
        String land = code(country, lang.equals("de") ? "DE" : "US").toUpperCase(Locale.ROOT);
        String encoded = URLEncoder.encode(words, StandardCharsets.UTF_8);
        if (GOOGLE.equals(engine)) {
            String edition = lang.equalsIgnoreCase(land) ? lang : lang + "-" + land;
            return "https://" + GOOGLE_HOST + "/rss/search?q=" + encoded + "&hl=" + edition + "&gl=" + land + "&ceid=" + land + ":" + lang;
        }
        if (GDELT.equals(engine)) {
            return "https://" + GDELT_HOST + "/api/v2/doc/doc?query=" + encoded.replace("+", "%20")
                    + "&mode=artlist&format=rss&maxrecords=75&sort=datedesc&timespan=3d";
        }
        throw new IllegalArgumentException("Kein Suchdienst heißt „" + engine + "“. Es gibt: " + GOOGLE + ", " + GDELT + ".");
    }

    private static String code(String value, String fallback) {
        String text = value == null ? "" : value.strip();
        if (text.isEmpty()) return fallback;
        if (!text.matches("[A-Za-z]{2,3}")) throw new IllegalArgumentException("„" + text + "“ ist kein Sprach- oder Ländercode.");
        return text;
    }

    @Override public Opened open(String address) {
        Set<URI> read = new HashSet<>();
        String next = address;
        for (int step = 0; step < STEPS; step++) {
            FeedNews.Response response = answer(next, transport::page);
            Optional<String> title = FeedReader.title(response.body());
            if (title.isPresent()) return new Feed(next, title.get(), response.body());
            if (!FeedLinks.page(response.body())) throw new IllegalStateException("Unter der Adresse steht kein lesbarer Feed.");
            read.add(URI.create(next));
            if (response.from() != null) read.add(response.from());
            Optional<URI> further = FeedLinks.in(response.body(), response.from() == null ? URI.create(next) : response.from(), read);
            if (further.isEmpty()) break;
            next = further.get().toString();
        }
        throw new IllegalStateException("Diese Seite nennt keinen Feed. Suche das Thema stattdessen mit "
                + ENGINES.stream().map(Engine::label).collect(Collectors.joining(" oder ")) + ".");
    }

    /** A feed as it was just read. */
    private record Feed(String address, String title, String text) implements Opened {
        @Override public List<ExternalNewsItem> items(NewsSubscription subscription, Instant now) {
            return headlines(text, subscription, now);
        }
    }

    @Override public List<ExternalNewsItem> read(NewsSubscription subscription, Instant now) {
        return headlines(answer(subscription.address(), transport::get).body(), subscription, now);
    }

    private static List<ExternalNewsItem> headlines(String feed, NewsSubscription subscription, Instant now) {
        FeedSource source = new FeedSource(subscription.id(), subscription.label(), subscription.address(), "", "", "", true);
        return FeedReader.read(feed, subscription.address(), NewsSubscriptions.PROVIDER, source, null, now, true);
    }

    /** One of the two ways to ask for an address. */
    private interface Request {
        FeedNews.Response of(URI address) throws IOException, InterruptedException;
    }

    private static FeedNews.Response answer(String address, Request request) {
        FeedNews.Response response;
        try {
            response = request.of(URI.create(address));
        } catch (IOException | IllegalArgumentException failure) {
            throw new IllegalStateException(Unreached.describe("Die Adresse", failure));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf abgebrochen.");
        }
        if (response.status() == 403 || response.status() == 429) {
            throw new IllegalStateException("Der Anbieter hat den Abruf abgelehnt (HTTP " + response.status() + ").");
        }
        if (response.status() != 200) throw new IllegalStateException("Der Anbieter antwortet mit HTTP " + response.status() + ".");
        return response;
    }
}
