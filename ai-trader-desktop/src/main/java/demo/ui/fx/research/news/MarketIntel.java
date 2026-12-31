package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess;
import com.aresstack.aitrader.adapter.finviz.news.FinvizNews;
import com.aresstack.aitrader.adapter.sec.SecHttp;
import com.aresstack.aitrader.adapter.feeds.FeedHttp;
import com.aresstack.aitrader.adapter.feeds.FeedNews;
import com.aresstack.aitrader.adapter.sec.SecReports;
import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.application.company.QuarterResults;
import com.aresstack.aitrader.application.events.PastFigures;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.insider.InsiderTradesPort;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.sources.DataSource;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceStatus;
import com.aresstack.aitrader.application.sources.Watched;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import demo.ui.fx.research.sources.DemoSources;
import demo.ui.fx.research.sources.ProviderKeys;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.research.sources.SourceHistory;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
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
    private volatile Supplier<String> finvizEntry = () -> demo.ui.fx.research.screener.FinvizAccessSettings.DEFAULT_ENTRY;
    private volatile FeedSettings feeds;
    private volatile SymbolLookup screenerSymbols = SymbolLookup.none();
    private volatile ContextSettings providers;
    private volatile com.aresstack.aitrader.application.context.MarketContext context;
    private volatile com.aresstack.aitrader.application.subscriptions.NewsSubscriptions subscriptions;
    private java.util.concurrent.ScheduledExecutorService subscriptionReader;
    /** One reader of the SEC for the whole application: it keeps the pace the SEC asks for and its list of companies. */
    private final SecReports sec = new SecReports(new SecHttp(() -> assignments.secContact()));
    /** Which providers deliver right now; there from the beginning, because the broker's ports are put on it first. */
    private final DataSources sources = new DataSources(Clock.systemUTC());
    private final ProviderKeys keys = new ProviderKeys(demo.ui.fx.connection.AccessKeys::shared);
    private final List<Runnable> changes = new java.util.concurrent.CopyOnWriteArrayList<>();

    private MarketIntel() {
    }

    public static MarketIntel get() {
        return INSTANCE;
    }

    /** The real sources: Finviz for news (export or copied list), the SEC for insider reports. */
    public synchronized void install(Path folder) {
        sources.remember(new SourceHistory(folder.resolve("sources.json")));
        JsonIntelStore store = new JsonIntelStore(folder);
        assignments = new SymbolAssignments(folder.resolve("symbols.json"));
        SymbolLookup symbols = lookup(sec.symbols());
        feeds = new FeedSettings(folder.resolve("feeds.json"));
        // sec.gov asks for the user's contact line; every other publisher only learns the application's name.
        FeedHttp feedHttp = new FeedHttp(address -> userAgent(address, assignments.secContact()));
        FeedSettings chosen = feeds;
        ExternalNewsPort filings = Watched.news(sources, SourceCatalog.SEC.id(), Watched.FILINGS, sec.filingNews());
        InsiderTradesPort insiders = Watched.insiders(sources, SourceCatalog.SEC.id(), sec);
        // Neither the figures nor the list of filings need the contact line; the documents behind them do.
        sources.add(SourceCatalog.SEC, null, () -> filings.companyNews("AAPL", Clock.systemUTC().instant()));
        List<ExternalNewsPort> usProviders = new java.util.ArrayList<>(usProviders(folder, sec));
        // The standing subscriptions of the user and the advisors: one more source for the news window and the advisors.
        feedHttp.pause(com.aresstack.aitrader.adapter.feeds.SubscribedFeeds.GOOGLE_HOST, com.aresstack.aitrader.adapter.feeds.SubscribedFeeds.GOOGLE_PAUSE)
                .pause(com.aresstack.aitrader.adapter.feeds.SubscribedFeeds.GDELT_HOST, com.aresstack.aitrader.adapter.feeds.SubscribedFeeds.GDELT_PAUSE);
        subscriptions = new com.aresstack.aitrader.application.subscriptions.NewsSubscriptions(
                new SubscriptionSettings(folder.resolve("subscriptions.json")), store.news(),
                new com.aresstack.aitrader.adapter.feeds.SubscribedFeeds(feedHttp), Clock.systemUTC(), Duration.ofMinutes(30));
        usProviders.add(subscriptions.asSource());
        var ordered = subscriptions;
        sources.add(SourceCatalog.SUBSCRIPTIONS, () -> ordered.list().isEmpty()
                ? new SourceNeed(SourceNeed.Kind.SETUP, "kein Abo eingerichtet") : SourceNeed.NOTHING, ordered::readDue);
        ordered.onChange(() -> tell(ordered));
        tell(ordered);
        readSubscriptions(subscriptions);
        ExternalNewsPort feedNews = new FeedNews(chosen::active, feedHttp, outcomes ->
                sources.together(SourceCatalog.FEEDS.id(), () -> outcomes.forEach(this::tell)));
        sources.add(SourceCatalog.FEEDS, () -> chosen.active().isEmpty()
                ? new SourceNeed(SourceNeed.Kind.SETUP, "kein Feed eingeschaltet") : SourceNeed.NOTHING, () -> feedNews.marketNews(Clock.systemUTC().instant()));
        ExternalNewsPort finviz = Watched.news(sources, SourceCatalog.FINVIZ.id(), Watched.NEWS, new FinvizNews(() -> finvizAccess.get()));
        sources.add(SourceCatalog.FINVIZ, () -> {
            if (finvizAccess.get().available()) return SourceNeed.NOTHING;
            SourceNeed key = keys.need(finvizEntry.get());
            return key.kind() == SourceNeed.Kind.KEY ? new SourceNeed(SourceNeed.Kind.KEY, "kein Zugang zum Export eingetragen") : key;
        }, () -> finviz.marketNews(Clock.systemUTC().instant()));
        List<ExternalNewsPort> more = new java.util.ArrayList<>(List.of(feedNews, filings));
        more.addAll(usProviders);
        news = new CombinedNews(finviz, more, store.news(), symbols, Clock.systemUTC(), Duration.ofMinutes(10));
        insider = new InsiderTrades(insiders, store.insider(), symbols, Clock.systemUTC(), Duration.ofMinutes(15));
        var filingText = sec.filingText();
        // Whoever asks one of these sources on their own gets the lists the news were put together from.
        context = context(usProviders.stream().map(news::shared).toList(), news.shared(filings), filingText);
    }

    /** Each feed is a part of the one source. sec.gov refuses everybody who does not name a contact. */
    private void tell(FeedNews.Outcome feed) {
        String id = SourceCatalog.FEEDS.id();
        if (feed.failure().isEmpty()) sources.answered(id, feed.feed().label(), feed.items(), feed.took());
        else {
            boolean contact = feed.feed().marketUrl().contains("sec.gov/") && assignments.secContact().isBlank();
            sources.failed(id, feed.feed().label(), contact ? "verlangt eine Kontaktangabe" : feed.failure(),
                    contact ? SourceNeed.Kind.CONTACT : null, feed.took());
        }
    }

    /** Each subscription is a part of the one source: which of them cannot be read is what the user wants to know. */
    private void tell(com.aresstack.aitrader.application.subscriptions.NewsSubscriptions ordered) {
        List<SourceStatus.Part> parts = new java.util.ArrayList<>();
        for (var subscription : ordered.list()) {
            var state = ordered.state(subscription.id());
            if (state.lastRead() == null && state.failure().isEmpty()) continue;
            SourceStatus.State shown = !state.failure().isEmpty() ? SourceStatus.State.FAILED
                    : state.items() > 0 ? SourceStatus.State.DELIVERS : SourceStatus.State.EMPTY;
            parts.add(new SourceStatus.Part(subscription.label(), shown, state.failure(), null, state.items(), state.lastRead(),
                    state.items() > 0 ? state.lastRead() : null, null));
        }
        sources.parts(SourceCatalog.SUBSCRIPTIONS.id(), parts);
        sources.waiting(SourceCatalog.SUBSCRIPTIONS.id(), ordered.list().isEmpty()
                ? new SourceNeed(SourceNeed.Kind.SETUP, "kein Abo eingerichtet") : SourceNeed.NOTHING);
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

    private com.aresstack.aitrader.adapter.context.ContextHttp contextHttp;
    private com.aresstack.aitrader.adapter.context.DailyBudget marketauxBudget;

    /** The providers for US companies, each behind the user's switch. Exchanging one means changing this list. */
    private List<ExternalNewsPort> usProviders(Path folder, SecReports sec) {
        providers = new ContextSettings(folder.resolve("context.json"));
        contextHttp = new com.aresstack.aitrader.adapter.context.ContextHttp()
                // GDELT allows one request every five seconds.
                .pause(com.aresstack.aitrader.adapter.context.GdeltNews.HOST, Duration.ofMillis(5_500));
        marketauxBudget = new com.aresstack.aitrader.adapter.context.DailyBudget(folder.resolve("marketaux-budget.properties"), 24, Clock.systemUTC());
        return List.of(
                known(SourceCatalog.GDELT, new com.aresstack.aitrader.adapter.context.GdeltNews(contextHttp::send, sec::companyName),
                        () -> SourceNeed.NOTHING),
                known(SourceCatalog.MARKETAUX, new com.aresstack.aitrader.adapter.context.MarketauxNews(contextHttp::send,
                        keys.key(com.aresstack.aitrader.adapter.context.MarketauxNews.KEY_ENTRY), marketauxBudget),
                        () -> keys.need(com.aresstack.aitrader.adapter.context.MarketauxNews.KEY_ENTRY)),
                known(SourceCatalog.FINNHUB, new com.aresstack.aitrader.adapter.context.FinnhubNews(contextHttp::send,
                        keys.key(com.aresstack.aitrader.adapter.context.FinnhubNews.KEY_ENTRY)),
                        () -> keys.need(com.aresstack.aitrader.adapter.context.FinnhubNews.KEY_ENTRY)));
    }

    /** Puts a provider behind the user's switch and makes it known with what it waits for and the small question of a check. */
    private ExternalNewsPort known(DataSource source, ExternalNewsPort port, Supplier<SourceNeed> need) {
        ContextSettings chosen = providers;
        ExternalNewsPort watched = Watched.news(sources, source.id(), Watched.NEWS, port);
        sources.add(source, () -> chosen.enabled(source.id()) ? need.get() : new SourceNeed(SourceNeed.Kind.SWITCHED_OFF, "ausgeschaltet"),
                () -> watched.marketNews(Clock.systemUTC().instant()));
        return switched(watched, chosen);
    }

    /** A provider the user switched off answers nothing and is not asked. */
    static ExternalNewsPort switched(ExternalNewsPort source, ContextSettings settings) {
        return new ExternalNewsPort() {
            @Override public String provider() { return source.provider(); }
            @Override public String label() { return source.label(); }
            @Override public String accessNote() { return settings.enabled(source.provider()) ? source.accessNote() : "ausgeschaltet"; }
            @Override public boolean scarce() { return source.scarce(); }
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
        var reader = new com.aresstack.aitrader.adapter.context.ArgosArticles(contextHttp::send, chosen::argos,
                keys.optional(com.aresstack.aitrader.adapter.context.ArgosArticles.KEY_ENTRY),
                new com.aresstack.aitrader.adapter.context.RobotsRules(contextHttp::send));
        var browser = Watched.articles(sources, SourceCatalog.ARGOS.id(), reader);
        sources.add(SourceCatalog.ARGOS, () -> chosen.argos().isBlank()
                ? new SourceNeed(SourceNeed.Kind.SETUP, "nicht eingerichtet, die Adresse fehlt") : SourceNeed.NOTHING,
                () -> sources.watch(SourceCatalog.ARGOS.id(), "Verbindung", reader::reachable, answers -> answers ? 1 : 0));
        // A filed document is read at the SEC itself; every other link goes through the user's Argos.
        com.aresstack.aitrader.application.context.ArticleReader documents = url -> sources.watch(SourceCatalog.SEC.id(), "Meldungstexte",
                () -> filingText.read(url), article -> article.text().isEmpty() ? 0 : 1);
        com.aresstack.aitrader.application.context.ArticleReader argos = url ->
                com.aresstack.aitrader.adapter.sec.SecFilingText.reads(url) ? documents.read(url) : browser.read(url);
        return new com.aresstack.aitrader.application.context.MarketContext(() -> usProviders, filings,
                List.of(known(SourceCatalog.TREASURY, new com.aresstack.aitrader.adapter.context.TreasuryYields(contextHttp::send, Clock.systemUTC())),
                        known(SourceCatalog.NEW_YORK_FED, new com.aresstack.aitrader.adapter.context.NewYorkFedRates(contextHttp::send, Clock.systemUTC())),
                        known(SourceCatalog.ECB, new com.aresstack.aitrader.adapter.context.EcbKeyRates(contextHttp::send))),
                argos, sources, Clock.systemUTC())
                .withFacts(List.of(switched(Watched.facts(sources, new com.aresstack.aitrader.adapter.context.FinnhubFacts(contextHttp::send,
                        keys.key(com.aresstack.aitrader.adapter.context.FinnhubNews.KEY_ENTRY), Clock.systemUTC())), chosen)));
    }

    private com.aresstack.aitrader.application.context.InterestRatesPort known(DataSource source,
            com.aresstack.aitrader.application.context.InterestRatesPort port) {
        var watched = Watched.rates(sources, port);
        sources.add(source, null, () -> watched.recent(5));
        return watched;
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

    /** The figures of one US company by its symbol; empty when the SEC has none of it. */
    public Optional<SecurityFundamentals> companyFigures(String symbol) {
        return Watched.about(sources, SourceCatalog.SEC.id(), Watched.FIGURES, () -> companyReports().bySymbol(symbol),
                answer -> answer.map(company -> company.figures().size()).orElse(0));
    }

    /** When US companies published their results, to the minute; empty for a company the SEC does not know. */
    public ReportDays reportDays() {
        return (symbol, most) -> {
            try {
                return Watched.about(sources, SourceCatalog.SEC.id(), Watched.REPORT_DAYS, () -> companyReports().resultReports(symbol, most), List::size).stream()
                        .map(report -> new ReportDays.ReportDay(report.published(), report.form(), report.url())).toList();
            } catch (NotCovered unknown) {
                return List.of();
            }
        };
    }

    /** The last quarters of US companies as they reported them, next to what had been expected as far as Finnhub may be asked. */
    public PastFigures pastFigures() {
        java.util.function.Supplier<java.util.Optional<String>> key = keys.optional(com.aresstack.aitrader.adapter.context.FinnhubNews.KEY_ENTRY);
        return new QuarterResults(symbol -> Watched.about(sources, SourceCatalog.SEC.id(), Watched.FIGURES, () -> companyReports().quarters(symbol, 12), List::size), symbol -> {
            var http = contextHttp;
            var chosen = providers;
            if (http == null || chosen == null || !chosen.enabled(com.aresstack.aitrader.adapter.context.FinnhubNews.PROVIDER)) return List.of();
            return Watched.about(sources, SourceCatalog.FINNHUB.id(), Watched.EXPECTED,
                    () -> new com.aresstack.aitrader.adapter.context.FinnhubQuarters(http::send, key).expected(symbol), List::size);
        }, Clock.systemUTC());
    }

    /** Analysts' ratings of US companies without the broker's login; answers nothing without a key or switched off. */
    public com.aresstack.aitrader.application.port.AnalystRatingsPort analystRatings() {
        return new com.aresstack.aitrader.application.port.AnalystRatingsPort() {
            private final java.util.function.Supplier<java.util.Optional<String>> key = keys.optional(com.aresstack.aitrader.adapter.context.FinnhubNews.KEY_ENTRY);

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

    /** Which providers deliver right now and why the others do not; without entries while nothing is installed. */
    public DataSources sources() {
        return sources;
    }

    /**
     * Called whenever the user changed the sources, wherever that was: a key, a feed, a switch, an address.
     * The listener reads again on a thread of its own.
     */
    public Subscription onSourcesChanged(Runnable listener) {
        changes.add(listener);
        return () -> changes.remove(listener);
    }

    /**
     * The user changed the sources: every source is read again with the next question, and those the change
     * may have helped are asked at once, so the user sees whether it did.
     */
    public void sourcesChanged() {
        keys.forget();
        CombinedNews current = news;
        if (current != null) current.readAgain();
        var lookedUp = context;
        if (lookedUp != null) lookedUp.readAgain();
        sources.forget(SourceCatalog.FEEDS.id());
        changes.forEach(Runnable::run);
        Thread.ofVirtual().name("sources-changed").start(() -> {
            var before = sources.all();
            sources.look();
            List<String> helped = new java.util.ArrayList<>(sources.untried());
            for (SourceStatus status : before) {
                if (status.state() == SourceStatus.State.FAILED && status.help() != SourceNeed.Kind.NOTHING && !helped.contains(status.source().id())) {
                    helped.add(status.source().id());
                }
            }
            sources.check(helped, Duration.ofMinutes(1));
        });
    }

    /** The contact line goes to sec.gov and its subdomains only, never to a host that merely ends in those letters. */
    static String userAgent(java.net.URI address, String secContact) {
        String host = address.getHost() == null ? "" : address.getHost().toLowerCase(java.util.Locale.ROOT);
        boolean sec = host.equals("sec.gov") || host.endsWith(".sec.gov");
        return sec && secContact != null && !secContact.isBlank() ? "AiTrader " + secContact.strip() : "AiTrader";
    }

    /** Given sources, e.g. synthetic ones for tests and the design preview; nothing is stored. */
    public void install(ExternalNewsPort newsSource, InsiderTradesPort insiderSource, SymbolLookup proposals) {
        install(newsSource, insiderSource, proposals, Clock.systemUTC());
    }

    /** @param clock the time these sources live in; the demo can stand still at a given moment */
    public synchronized void install(ExternalNewsPort newsSource, InsiderTradesPort insiderSource, SymbolLookup proposals, Clock clock) {
        assignments = new SymbolAssignments(null);
        feeds = null;
        SymbolLookup symbols = lookup(proposals == null ? SymbolLookup.none() : proposals);
        providers = null;
        stopReading();
        // Invented feeds: subscribing, reading and cancelling work as usual, nothing is requested outside or stored.
        subscriptions = newsSource == null ? null : demoSubscriptions(clock);
        news = newsSource == null ? null : new CombinedNews(newsSource, List.of(subscriptions.asSource()), null, symbols, clock, Duration.ofMinutes(5));
        // Synthetic sources, e.g. the demo: everybody reads the same invented headlines and no outside service.
        sources.clear();
        if (newsSource != null) DemoSources.fill(sources);
        ExternalNewsPort shared = newsSource == null ? null : news.shared(newsSource);
        context = shared == null ? null : new com.aresstack.aitrader.application.context.MarketContext(() -> List.of(shared), null, List.of(), null, sources, clock);
        insider = insiderSource == null ? null
                : new InsiderTrades(insiderSource, null, symbols, clock, Duration.ofMinutes(15));
    }

    private static com.aresstack.aitrader.application.subscriptions.NewsSubscriptions demoSubscriptions(Clock clock) {
        var demo = new com.aresstack.aitrader.application.subscriptions.NewsSubscriptions(null, null,
                new com.aresstack.aitrader.adapter.demo.app.DemoSubscriptionFeeds(), clock, Duration.ofMinutes(30));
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
        screenerSymbols = SymbolLookup.none();
        changes.clear();
        sources.clear();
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

    /** Title of the KeePass entry with the export token, to tell a closed KeePass from a missing token. */
    public void setFinvizEntry(Supplier<String> title) {
        if (title != null) finvizEntry = title;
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
