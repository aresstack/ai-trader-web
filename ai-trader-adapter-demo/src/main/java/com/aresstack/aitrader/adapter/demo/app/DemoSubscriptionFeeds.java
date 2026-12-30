package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.application.subscriptions.SubscriptionFeeds;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Invented feeds for the demo mode: every address under the reserved {@code .invalid} domain answers with a few
 * invented headlines, any other address is refused. Nothing is requested outside.
 */
public final class DemoSubscriptionFeeds implements SubscriptionFeeds {
    public static final String WORLD = "https://feeds.demo.invalid/welt.xml";
    private static final String[] NEWS = {
            "Demo-Staaten vertagen ihre erfundenen Gespräche",
            "Demo-Länder unterzeichnen ein frei erdachtes Abkommen",
            "Demo-Parlament berät über neue Regeln",
            "Demo-Gipfel endet ohne Ergebnis"};
    private static final String[] POLITICS = {
            "Demo-Kabinett beschließt einen Haushalt aus Spielgeld",
            "Demo-Partei wählt ihren ausgedachten Vorstand",
            "Demo-Parlament berät über neue Regeln",
            "Demo: Wahl in einem Land, das es nicht gibt"};
    /** What a search finds; the words asked for take the place of %s. */
    private static final String[] FOUND = {
            "%s: Demo-Fachleute sind sich uneins",
            "Demo-Umfrage: %s beschäftigt jeden zweiten Anleger",
            "Demo-Rückblick: So ging es mit %s weiter",
            "%s: erdachte Demo-Zahlen besser als vermutet"};

    @Override public List<Engine> engines() {
        return List.of(new Engine("demo", "Demo-Suche", "erfundene Treffer, keine Abfrage nach außen"));
    }

    @Override public List<Suggestion> suggestions() {
        return List.of(new Suggestion("Demo-Weltnachrichten", WORLD, "de", "Weltgeschehen", "erfunden, keine Abfrage nach außen"),
                new Suggestion("Demo-Politik", "https://feeds.demo.invalid/politik.xml", "de", "Politik", "erfunden, keine Abfrage nach außen"));
    }

    @Override public String searchAddress(String engine, String query, String language, String country) {
        if (query == null || query.isBlank()) throw new IllegalArgumentException("Wonach soll gesucht werden?");
        return "https://search.demo.invalid/rss?q=" + URLEncoder.encode(query.strip(), StandardCharsets.UTF_8);
    }

    @Override public List<ExternalNewsItem> read(NewsSubscription subscription, Instant now) {
        if (!subscription.address().contains(".demo.invalid/")) {
            throw new IllegalStateException("Im Demo-Modus wird keine Adresse außerhalb gelesen.");
        }
        boolean search = !subscription.query().isEmpty();
        String[] titles = search ? FOUND : subscription.address().equalsIgnoreCase(WORLD) ? NEWS : POLITICS;
        List<ExternalNewsItem> items = new ArrayList<>();
        for (int index = 0; index < titles.length; index++) {
            String title = search ? titles[index].replace("%s", subscription.query()) : titles[index];
            items.add(new ExternalNewsItem(NewsSubscriptions.PROVIDER, NewsKind.NEWS, title, "Demo-Verlag " + (index % 2 + 1), "de",
                    "https://news.demo.invalid/" + subscription.id() + "/" + index, now.minus(Duration.ofMinutes(35L * (index + 1))),
                    null, now, List.of(NewsLink.market()), "Frei erfundener Kurztext zur Vorführung."));
        }
        return items;
    }
}
