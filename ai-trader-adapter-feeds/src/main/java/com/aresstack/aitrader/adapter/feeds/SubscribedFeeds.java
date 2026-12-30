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
import java.util.List;
import java.util.Locale;

/**
 * Reads what a news subscription points at: any RSS or Atom feed, and searches through the two services that
 * answer a search as a feed. Nothing but the subscribed address is ever requested, each at most about twice an
 * hour, and of an article only headline, time, link and the feed's own short teaser are taken over.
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

    @Override public List<ExternalNewsItem> read(NewsSubscription subscription, Instant now) {
        FeedNews.Response response;
        try {
            response = transport.get(URI.create(subscription.address()));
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
        FeedSource source = new FeedSource(subscription.id(), subscription.label(), subscription.address(), "", "", "", true);
        return FeedReader.read(response.body(), subscription.address(), NewsSubscriptions.PROVIDER, source, null, now, true);
    }
}
