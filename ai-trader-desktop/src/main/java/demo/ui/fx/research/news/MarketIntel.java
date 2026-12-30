package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess;
import com.aresstack.aitrader.adapter.finviz.news.FinvizNews;
import com.aresstack.aitrader.adapter.sec.SecHttp;
import com.aresstack.aitrader.adapter.feeds.FeedHttp;
import com.aresstack.aitrader.adapter.feeds.FeedNews;
import com.aresstack.aitrader.adapter.sec.SecReports;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.insider.InsiderTradesPort;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.news.SymbolLookup;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

/**
 * Additional market information next to the broker: international news and published insider
 * reports. Installed once by the composition root; panels ask {@link #get()}. While nothing is
 * installed, e.g. in tests of other features, the news window shows the broker feed only and the
 * insider window a hint, so a missing or failing module never touches the broker functions.
 */
public final class MarketIntel {
    private static final MarketIntel INSTANCE = new MarketIntel();

    private volatile CombinedNews news;
    private volatile InsiderTrades insider;
    private volatile SymbolAssignments assignments = new SymbolAssignments(null);
    private volatile Supplier<FinvizAccess> finvizAccess = FinvizAccess::none;
    private volatile FeedSettings feeds;
    private volatile SymbolLookup screenerSymbols = SymbolLookup.none();
    private volatile ContextSettings providers;
    private volatile com.aresstack.aitrader.application.context.MarketContext context;
    private volatile com.aresstack.aitrader.application.subscriptions.NewsSubscriptions subscriptions;
    private java.util.concurrent.ScheduledExecutorService subscriptionReader;
    /** One reader of the SEC for the whole application: it keeps the pace the SEC asks for and its list of companies. */
    private final SecReports sec = new SecReports(new SecHttp(() -> assignments.secContact()));

    private MarketIntel() {
    }

    public static MarketIntel get() {
        return INSTANCE;
    }

    /** The real sources: Finviz for news (export or copied list), the SEC for insider reports. */
    public synchronized void install(Path folder) {
        JsonIntelStore store = new JsonIntelStore(folder);
        assignments = new SymbolAssignments(folder.resolve("symbols.json"));
        SymbolLookup symbols = lookup(sec.symbols());
        feeds = new FeedSettings(folder.resolve("feeds.json"));
        // sec.gov asks for the user's contact line; every other publisher only learns the application's name.
        FeedHttp feedHttp = new FeedHttp(address -> userAgent(address, assignments.secContact()));
        FeedSettings chosen = feeds;
        ExternalNewsPort filings = sec.filingNews();
        List<ExternalNewsPort> usProviders = new java.util.ArrayList<>(usProviders(folder, sec));
        // The standing subscriptions of the user and the advisors: one more source for the news window and the advisors.
        feedHttp.pause(com.aresstack.aitrader.adapter.feeds.SubscribedFeeds.GOOGLE_HOST, com.aresstack.aitrader.adapter.feeds.SubscribedFeeds.GOOGLE_PAUSE)
                .pause(com.aresstack.aitrader.adapter.feeds.SubscribedFeeds.GDELT_HOST, com.aresstack.aitrader.adapter.feeds.SubscribedFeeds.GDELT_PAUSE);
        subscriptions = new com.aresstack.aitrader.application.subscriptions.NewsSubscriptions(
                new SubscriptionSettings(folder.resolve("subscriptions.json")), store.news(),
                new com.aresstack.aitrader.adapter.feeds.SubscribedFeeds(feedHttp), Clock.systemUTC(), Duration.ofMinutes(30));
        usProviders.add(subscriptions.asSource());
        readSubscriptions(subscriptions);
        List<ExternalNewsPort> more = new java.util.ArrayList<>(List.of(new FeedNews(chosen::active, feedHttp), filings));
        more.addAll(usProviders);
        news = new CombinedNews(new FinvizNews(() -> finvizAccess.get()), more, store.news(), symbols, Clock.systemUTC(),
                Duration.ofMinutes(10));
        insider = new InsiderTrades(sec, store.insider(), symbols, Clock.systemUTC(), Duration.ofMinutes(15));
        var filingText = sec.filingText();
        context = context(usProviders, filings, filingText);
    }

    /** Every few minutes the subscriptions whose half hour is over are read, on one background thread. */
    private void readSubscriptions(com.aresstack.aitrader.application.subscriptions.NewsSubscriptions wanted) {
        stopReading();
        subscriptionReader = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "news-subscriptions");
            thread.setDaemon(true);
            return thread;
        });
        subscriptionReader.scheduleWithFixedDelay(() -> {
            try {
                wanted.readDue();
            } catch (RuntimeException failure) {
                java.util.logging.Logger.getLogger(MarketIntel.class.getName()).warning("Abos nicht gelesen: " + failure.getMessage());
            }
        }, 20, 300, java.util.concurrent.TimeUnit.SECONDS);
    }

    private void stopReading() {
        if (subscriptionReader == null) return;
        subscriptionReader.shutdownNow();
        try {
            // A read under way still writes its list; the folder is only free once it is done.
            subscriptionReader.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        subscriptionReader = null;
    }

    /** The standing news subscriptions; null while nothing is installed. */
    public com.aresstack.aitrader.application.subscriptions.NewsSubscriptions subscriptions() {
        return subscriptions;
    }

    /** KeePass entries are read on a worker and asked again after five minutes at the earliest, not with every headline. */
    private static java.util.function.Supplier<java.util.Optional<String>> key(String entry) {
        return new java.util.function.Supplier<>() {
            private java.util.Optional<String> value = java.util.Optional.empty();
            private long readAt;

            @Override public synchronized java.util.Optional<String> get() {
                if (readAt == 0 || readAt <= keysChanged || System.currentTimeMillis() - readAt > 300_000) {
                    value = demo.ui.fx.connection.AccessKeys.shared().read(entry);
                    readAt = System.currentTimeMillis();
                }
                return value;
            }
        };
    }

    /** When the user last changed the sources; a key read before that is asked from KeePass again. */
    private static volatile long keysChanged;

    private com.aresstack.aitrader.adapter.context.ContextHttp contextHttp;
    private com.aresstack.aitrader.adapter.context.DailyBudget marketauxBudget;

    /** The providers for US companies, each behind the user's switch. Exchanging one means changing this list. */
    private List<ExternalNewsPort> usProviders(Path folder, SecReports sec) {
        providers = new ContextSettings(folder.resolve("context.json"));
        contextHttp = new com.aresstack.aitrader.adapter.context.ContextHttp()
                // GDELT allows one request every five seconds.
                .pause(com.aresstack.aitrader.adapter.context.GdeltNews.HOST, Duration.ofMillis(5_500));
        marketauxBudget = new com.aresstack.aitrader.adapter.context.DailyBudget(folder.resolve("marketaux-budget.properties"), 24, Clock.systemUTC());
        ContextSettings chosen = providers;
        return List.of(
                switched(new com.aresstack.aitrader.adapter.context.GdeltNews(contextHttp::send, sec::companyName), chosen),
                switched(new com.aresstack.aitrader.adapter.context.MarketauxNews(contextHttp::send,
                        key(com.aresstack.aitrader.adapter.context.MarketauxNews.KEY_ENTRY), marketauxBudget), chosen),
                switched(new com.aresstack.aitrader.adapter.context.FinnhubNews(contextHttp::send,
                        key(com.aresstack.aitrader.adapter.context.FinnhubNews.KEY_ENTRY)), chosen));
    }

    /** A provider the user switched off answers nothing and is not asked. */
    static ExternalNewsPort switched(ExternalNewsPort source, ContextSettings settings) {
        return new ExternalNewsPort() {
            @Override public String provider() { return source.provider(); }
            @Override public String label() { return source.label(); }
            @Override public String accessNote() { return settings.enabled(source.provider()) ? source.accessNote() : "ausgeschaltet"; }
            @Override public List<com.aresstack.aitrader.domain.news.ExternalNewsItem> marketNews(java.time.Instant now) {
                if (!settings.enabled(source.provider())) throw new SwitchedOff("ausgeschaltet");
                return source.marketNews(now);
            }
            @Override public List<com.aresstack.aitrader.domain.news.ExternalNewsItem> companyNews(String symbol, java.time.Instant now) {
                if (!settings.enabled(source.provider())) throw new SwitchedOff("ausgeschaltet");
                return source.companyNews(symbol, now);
            }
        };
    }

    /** What the advisors look up without a window: the same providers, the SEC, interest rates and Argos. */
    private com.aresstack.aitrader.application.context.MarketContext context(List<ExternalNewsPort> usProviders, ExternalNewsPort filings,
                                                                             com.aresstack.aitrader.application.context.ArticleReader filingText) {
        ContextSettings chosen = providers;
        var browser = new com.aresstack.aitrader.adapter.context.ArgosArticles(contextHttp::send, chosen::argos,
                key(com.aresstack.aitrader.adapter.context.ArgosArticles.KEY_ENTRY),
                new com.aresstack.aitrader.adapter.context.RobotsRules(contextHttp::send));
        // A filed document is read at the SEC itself; every other link goes through the user's Argos.
        com.aresstack.aitrader.application.context.ArticleReader argos = url ->
                com.aresstack.aitrader.adapter.sec.SecFilingText.reads(url) ? filingText.read(url) : browser.read(url);
        java.util.function.Function<String, java.util.function.Supplier<String>> needsKey = entry -> () ->
                demo.ui.fx.connection.AccessKeys.shared().read(entry).isPresent() ? "" : "kein Schlüssel: KeePass-Eintrag „" + entry + "“ fehlt";
        java.util.function.BiFunction<String, java.util.function.Supplier<String>, java.util.function.Supplier<String>> ifOn =
                (provider, state) -> () -> chosen.enabled(provider) ? state.get() : "ausgeschaltet";
        var sources = List.of(
                new com.aresstack.aitrader.application.context.MarketContext.Source("gdelt", "GDELT",
                        "Schlagzeilen aus Nachrichtenseiten weltweit, Suche über den Firmennamen, drei Monate zurück",
                        "kostenlos, ohne Schlüssel, eine Abfrage alle fünf Sekunden; nur Überschrift und Link",
                        ifOn.apply("gdelt", () -> "")),
                new com.aresstack.aitrader.application.context.MarketContext.Source("marketaux", "Marketaux",
                        "Finanznachrichten zu US-Werten mit Textauszug und gemessener Stimmung je Unternehmen",
                        "kostenlos 25 Abfragen am Tag mit je 3 Artikeln, danach ab 29 $ im Monat; eigener Schlüssel",
                        ifOn.apply("marketaux", () -> {
                            String missing = needsKey.apply(com.aresstack.aitrader.adapter.context.MarketauxNews.KEY_ENTRY).get();
                            return missing.isEmpty() ? "bereit, heute noch " + marketauxBudget.left() + " Abfragen frei" : missing;
                        })),
                new com.aresstack.aitrader.application.context.MarketContext.Source("finnhub", "Finnhub",
                        "Unternehmens- und Marktnachrichten aus Nordamerika mit Kurzfassung; dazu Quartalsergebnisse gegen Schätzungen, Analystenempfehlungen, Zahlentermine",
                        "kostenloser Zugang mit eigenem Schlüssel für die private Nutzung, laut Anbieter 60 Abfragen je Minute; welche Teile er einschließt, zeigt erst der Schlüssel",
                        ifOn.apply("finnhub", needsKey.apply(com.aresstack.aitrader.adapter.context.FinnhubNews.KEY_ENTRY))),
                new com.aresstack.aitrader.application.context.MarketContext.Source("abo", "Nachrichten-Abos",
                        "Feeds und Suchen, die der Nutzer oder ein Berater abonniert hat, auch zum Weltgeschehen ohne Finanzbezug; news_subscriptions nennt sie",
                        "je Abo die Bedingungen seines Anbieters; gelesen höchstens alle 30 Minuten, nur Überschrift, Kurztext und Link",
                        () -> subscriptions.list().isEmpty() ? "kein Abo eingerichtet" : subscriptions.list().size() + " laufen"),
                new com.aresstack.aitrader.application.context.MarketContext.Source("sec-filings", "SEC EDGAR",
                        "Pflichtmeldungen der Unternehmen (8-K, 10-Q, 10-K) im Original, auf Wunsch mit Text und beigefügter Pressemitteilung", "öffentlich, kostenlos; die SEC bittet um eine Kontaktangabe",
                        () -> assignments.secContact().isBlank() ? "ohne Kontaktangabe kann die SEC ablehnen" : ""),
                new com.aresstack.aitrader.application.context.MarketContext.Source("us-treasury", "US-Finanzministerium",
                        "Renditen der US-Staatsanleihen je Laufzeit, täglich", "öffentlich, kostenlos, ohne Schlüssel", () -> ""),
                new com.aresstack.aitrader.application.context.MarketContext.Source("ny-fed", "Federal Reserve Bank of New York",
                        "Tagesgeldsätze: effektiver Leitzins mit Zielband, SOFR", "öffentlich, kostenlos; Hinweis des Herausgebers ist mitzugeben", () -> ""),
                new com.aresstack.aitrader.application.context.MarketContext.Source("ecb", "Europäische Zentralbank",
                        "Leitzinsen des Euroraums: Einlagesatz und Hauptrefinanzierungssatz", "öffentlich, kostenlos, ohne Schlüssel; die Quelle ist zu nennen", () -> ""),
                new com.aresstack.aitrader.application.context.MarketContext.Source("argos", "Argos",
                        "liest auf Wunsch einen einzelnen Artikel hinter einer Überschrift im eigenen Browser",
                        "nur frei lesbare Seiten; robots.txt des Verlags wird beachtet; nichts wird gespeichert",
                        () -> chosen.argos().isBlank() ? "nicht eingerichtet: Adresse fehlt unter „Nachrichtenquellen“" : ""));
        return new com.aresstack.aitrader.application.context.MarketContext(() -> usProviders, filings,
                List.of(new com.aresstack.aitrader.adapter.context.TreasuryYields(contextHttp::send, Clock.systemUTC()),
                        new com.aresstack.aitrader.adapter.context.NewYorkFedRates(contextHttp::send, Clock.systemUTC()),
                        new com.aresstack.aitrader.adapter.context.EcbKeyRates(contextHttp::send)),
                argos, sources, Clock.systemUTC())
                .withFacts(List.of(switched(new com.aresstack.aitrader.adapter.context.FinnhubFacts(contextHttp::send,
                        key(com.aresstack.aitrader.adapter.context.FinnhubNews.KEY_ENTRY), Clock.systemUTC()), chosen)));
    }

    /** Company figures follow the switch of their provider as its news does: switched off, nothing is asked there. */
    static com.aresstack.aitrader.application.context.CompanyFactsPort switched(
            com.aresstack.aitrader.application.context.CompanyFactsPort source, ContextSettings settings) {
        return new com.aresstack.aitrader.application.context.CompanyFactsPort() {
            @Override public String provider() { return source.provider(); }
            @Override public String label() { return source.label(); }
            @Override public List<Part> facts(String symbol) {
                if (!settings.enabled(source.provider())) throw new IllegalStateException("ausgeschaltet");
                return source.facts(symbol);
            }
        };
    }

    /** What companies themselves reported to the SEC; needs neither a key nor a contact line. */
    public com.aresstack.aitrader.adapter.sec.SecCompanies companyReports() {
        return sec.companies();
    }

    /** Analysts' ratings of US companies without the broker's login; answers nothing without a key or switched off. */
    public com.aresstack.aitrader.application.port.AnalystRatingsPort analystRatings() {
        return new com.aresstack.aitrader.application.port.AnalystRatingsPort() {
            private final java.util.function.Supplier<java.util.Optional<String>> key = key(com.aresstack.aitrader.adapter.context.FinnhubNews.KEY_ENTRY);

            @Override public String label() { return "Finnhub"; }

            @Override public java.util.Optional<com.aresstack.aitrader.domain.AnalystOpinions> ratings(String isin, String name) {
                var http = contextHttp;
                var chosen = providers;
                if (http == null || chosen == null || !chosen.enabled(com.aresstack.aitrader.adapter.context.FinnhubNews.PROVIDER)) return java.util.Optional.empty();
                return new com.aresstack.aitrader.adapter.context.FinnhubRatings(http::send, key, sec.companies()::certainSymbol, Clock.systemUTC())
                        .ratings(isin, name);
            }
        };
    }

    /** The user's choice of providers for US companies; null while synthetic sources are installed. */
    public ContextSettings providers() {
        return providers;
    }

    /** What the advisors look up without a window; null while nothing is installed. */
    public com.aresstack.aitrader.application.context.MarketContext context() {
        return context;
    }

    /** The user changed the sources: every source is read again with the next question. */
    public void sourcesChanged() {
        keysChanged = System.currentTimeMillis();
        CombinedNews current = news;
        if (current != null) current.readAgain();
        var lookedUp = context;
        if (lookedUp != null) lookedUp.readAgain();
    }

    /** The contact line goes to sec.gov and its subdomains only, never to a host that merely ends in those letters. */
    static String userAgent(java.net.URI address, String secContact) {
        String host = address.getHost() == null ? "" : address.getHost().toLowerCase(java.util.Locale.ROOT);
        boolean sec = host.equals("sec.gov") || host.endsWith(".sec.gov");
        return sec && secContact != null && !secContact.isBlank() ? "AiTrader " + secContact.strip() : "AiTrader";
    }

    /** Given sources, e.g. synthetic ones for tests and the design preview; nothing is stored. */
    public synchronized void install(ExternalNewsPort newsSource, InsiderTradesPort insiderSource, SymbolLookup proposals) {
        assignments = new SymbolAssignments(null);
        feeds = null;
        SymbolLookup symbols = lookup(proposals == null ? SymbolLookup.none() : proposals);
        news = newsSource == null ? null : new CombinedNews(newsSource, null, symbols, Clock.systemUTC(), Duration.ofMinutes(5));
        providers = null;
        stopReading();
        // Invented feeds: subscribing, reading and cancelling work as usual, nothing is requested outside or stored.
        subscriptions = newsSource == null ? null : demoSubscriptions();
        // Synthetic sources, e.g. the demo: the advisors read the same invented headlines and no outside service.
        context = newsSource == null ? null : new com.aresstack.aitrader.application.context.MarketContext(() -> List.of(newsSource),
                null, List.of(), null, List.of(new com.aresstack.aitrader.application.context.MarketContext.Source(newsSource.provider(),
                newsSource.label(), "erfundene Meldungen für die Vorführung", "keine Abfrage nach außen", () -> "")), Clock.systemUTC());
        insider = insiderSource == null ? null
                : new InsiderTrades(insiderSource, null, symbols, Clock.systemUTC(), Duration.ofMinutes(15));
    }

    private static com.aresstack.aitrader.application.subscriptions.NewsSubscriptions demoSubscriptions() {
        var demo = new com.aresstack.aitrader.application.subscriptions.NewsSubscriptions(null, null,
                new com.aresstack.aitrader.adapter.demo.app.DemoSubscriptionFeeds(), Clock.systemUTC(), Duration.ofMinutes(30));
        demo.subscribeFeed(com.aresstack.aitrader.adapter.demo.app.DemoSubscriptionFeeds.WORLD, "Demo-Weltnachrichten",
                "Überblick über das Weltgeschehen", com.aresstack.aitrader.application.subscriptions.NewsSubscription.USER);
        demo.subscribeSearch("", "Zölle Halbleiter", "de", "DE", "", "Du hältst Chipwerte; neue Zölle träfen sie zuerst.", "Berater Politik");
        return demo;
    }

    public synchronized void uninstall() {
        stopReading();
        subscriptions = null;
        news = null;
        insider = null;
        feeds = null;
        providers = null;
        context = null;
        assignments = new SymbolAssignments(null);
    }

    /** Assigned by hand first, then assigned through a screener hit, then a proposal by company name. */
    private SymbolLookup lookup(SymbolLookup proposals) {
        SymbolLookup manual = instrument -> assignments.symbolOf(instrument);
        SymbolLookup screener = instrument -> screenerSymbols.symbolOf(instrument);
        return manual.or(screener).or(proposals);
    }

    /** The user's Finviz export access as the screener settings hold it. */
    public void setFinvizAccess(Supplier<FinvizAccess> access) {
        finvizAccess = access == null ? FinvizAccess::none : access;
    }

    /** Symbols the screener assigned to instruments. */
    public void setScreenerSymbols(SymbolLookup lookup) {
        screenerSymbols = lookup == null ? SymbolLookup.none() : lookup;
    }

    /** Null while no additional news source is installed. */
    public CombinedNews news() {
        return news;
    }

    /** Null while no insider source is installed. */
    public InsiderTrades insider() {
        return insider;
    }

    /** The user's choice of automatically read feeds; null while synthetic sources are installed. */
    public FeedSettings feeds() {
        return feeds;
    }

    public SymbolAssignments assignments() {
        return assignments;
    }
}
