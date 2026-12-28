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
}
