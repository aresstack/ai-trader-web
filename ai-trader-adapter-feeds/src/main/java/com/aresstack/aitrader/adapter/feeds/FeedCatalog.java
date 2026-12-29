package com.aresstack.aitrader.adapter.feeds;

import java.util.List;

/**
 * Feeds shipped with the application. Only feeds their publishers offer publicly for news readers
 * are listed; none needs a subscription or a key. Feeds of public institutions are read by
 * default. Commercial press-release wires are listed but stay off until the user switches them
 * on, because their general terms of use were not checked conclusively.
 */
public final class FeedCatalog {
    private FeedCatalog() {
    }

    public static List<FeedSource> bundled() {
        return List.of(
                new FeedSource("fed-press", "Federal Reserve", "https://www.federalreserve.gov/feeds/press_all.xml", "", "en",
                        "öffentliche Stelle der USA; Feed zum automatischen Lesen angeboten", true),
                new FeedSource("ecb-press", "Europäische Zentralbank", "https://www.ecb.europa.eu/rss/press.html", "", "en",
                        "EU-Institution; Feed zum automatischen Lesen angeboten", true),
                new FeedSource("bundesbank-press", "Deutsche Bundesbank", "https://www.bundesbank.de/service/rss/de/633286/feed.rss", "", "de",
                        "öffentliche Stelle; Pressenotizen als Feed zum Abonnieren angeboten", true),
                new FeedSource("bundesbank-topics", "Bundesbank Themen", "https://www.bundesbank.de/service/rss/de/633288/feed.rss", "", "de",
                        "öffentliche Stelle; Feed zum Abonnieren angeboten", true),
                new FeedSource("bundesbank-reports", "Bundesbank Monatsberichte", "https://www.bundesbank.de/service/rss/de/633280/feed.rss", "", "de",
                        "öffentliche Stelle; Feed zum Abonnieren angeboten", true),
                new FeedSource("destatis-press", "Statistisches Bundesamt",
                        "https://www.destatis.de/SiteGlobals/Functions/RSSFeed/DE/RSSNewsfeed/Aktuell.xml", "", "de",
                        "öffentliche Stelle; Pressemitteilungen als Feed angeboten, Wiedergabe mit Quellenangabe gestattet", true),
                new FeedSource("sec-press", "SEC", "https://www.sec.gov/rss/news/press.xml", "", "en",
                        "öffentliche Stelle der USA; die SEC verlangt eine Kontaktangabe und höchstens zehn Abrufe je Sekunde", true),
                new FeedSource("prnewswire", "PR Newswire", "https://www.prnewswire.com/rss/news-releases-list.rss", "", "en",
                        "öffentlich angebotener Feed mit Unternehmensmitteilungen; allgemeine Nutzungsbedingungen vor dem "
                                + "Einschalten selbst lesen", false),
                new FeedSource("prnewswire-finance", "PR Newswire Finanzen",
                        "https://www.prnewswire.com/rss/financial-services-latest-news/financial-services-latest-news-list.rss",
                        "", "en", "öffentlich angebotener Feed; allgemeine Nutzungsbedingungen vor dem Einschalten selbst lesen",
                        false));
    }

    private static final String PRESS = "vom Verlag öffentlich als RSS angeboten; solche Feeds sind in aller Regel nur für die "
            + "private, nicht gewerbliche Nutzung freigegeben, die Bedingungen des Verlags gelten";
    private static final String PUBLIC_BROADCAST = "öffentlich-rechtliches Angebot, als RSS zum Abonnieren angeboten; private Nutzung";

    /**
     * Feeds about what goes on in the world beyond finance, proposed for a subscription. None is read unless
     * somebody subscribes. The addresses are the ones the publishers list; they could not be requested from the
     * development environment, so a changed address shows at the first read, which refuses the subscription.
     */
    public static List<com.aresstack.aitrader.application.subscriptions.SubscriptionFeeds.Suggestion> world() {
        return List.of(
                suggestion("tagesschau", "https://www.tagesschau.de/infoservices/alle-meldungen-100~rss2.xml", "de", "Weltgeschehen und Deutschland", PUBLIC_BROADCAST),
                suggestion("tagesschau Ausland", "https://www.tagesschau.de/ausland/index~rss2.xml", "de", "Weltgeschehen", PUBLIC_BROADCAST),
                suggestion("BBC World", "https://feeds.bbci.co.uk/news/world/rss.xml", "en", "Weltgeschehen", PRESS),
                suggestion("BBC US & Canada", "https://feeds.bbci.co.uk/news/world/us_and_canada/rss.xml", "en", "USA", PRESS),
                suggestion("NPR News", "https://feeds.npr.org/1001/rss.xml", "en", "USA", PRESS),
                suggestion("NPR Politics", "https://feeds.npr.org/1014/rss.xml", "en", "US-Politik", PRESS),
                suggestion("The Guardian World", "https://www.theguardian.com/world/rss", "en", "Weltgeschehen", PRESS),
                suggestion("The Guardian US", "https://www.theguardian.com/us-news/rss", "en", "USA", PRESS),
                suggestion("New York Times World", "https://rss.nytimes.com/services/xml/rss/nyt/World.xml", "en", "Weltgeschehen", PRESS),
                suggestion("New York Times Politics", "https://rss.nytimes.com/services/xml/rss/nyt/Politics.xml", "en", "US-Politik", PRESS),
                suggestion("Deutsche Welle", "https://rss.dw.com/rdf/rss-en-all", "en", "Weltgeschehen", PUBLIC_BROADCAST),
                suggestion("Der Spiegel", "https://www.spiegel.de/schlagzeilen/index.rss", "de", "Weltgeschehen und Deutschland", PRESS),
                suggestion("FAZ", "https://www.faz.net/rss/aktuell/", "de", "Weltgeschehen und Deutschland", PRESS));
    }

    private static com.aresstack.aitrader.application.subscriptions.SubscriptionFeeds.Suggestion suggestion(
            String label, String address, String language, String topic, String terms) {
        return new com.aresstack.aitrader.application.subscriptions.SubscriptionFeeds.Suggestion(label, address, language, topic, terms);
    }
}
