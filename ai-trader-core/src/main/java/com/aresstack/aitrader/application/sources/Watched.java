package com.aresstack.aitrader.application.sources;

import com.aresstack.aitrader.application.context.ArticleReader;
import com.aresstack.aitrader.application.context.CompanyFactsPort;
import com.aresstack.aitrader.application.context.InterestRatesPort;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.insider.InsiderTradesPort;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.port.AnalystRatingsPort;
import com.aresstack.aitrader.application.port.CompanyReportsPort;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.screener.StockFiguresPort;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.HouseComparison;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.NewsHistoryMode;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.research.screener.StockFigures;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * The program's ports to outside data with an ear on them: each works as before and tells the
 * {@link DataSources} how every request went. They are put on once, where the program is composed, so no
 * adapter has to know that anybody listens.
 */
public final class Watched {
    /** The parts of a provider in the user's words. */
    public static final String NEWS = "Nachrichten";
    public static final String RATES = "Zinssätze";
    public static final String FACTS = "Schätzungen und Termine";
    public static final String RATINGS = "Analystenbewertungen";
    public static final String REPORTS = "Begründungen der Analysten";
    public static final String HOUSES = "Trefferquoten der Analysten";
    public static final String FIGURES = "Geschäftszahlen";
    public static final String MARKET_FIGURES = "Zahlen für den Screener";
    public static final String REPORT_DAYS = "Berichtstage";
    public static final String EXPECTED = "Erwartungen früherer Quartale";
    public static final String FORECAST = "Bilanzprognose";
    public static final String EVENTS = "Termine";
    public static final String ARTICLES = "Artikel";
    public static final String QUOTES = "Kurse";
    public static final String COURSES = "Kursverläufe";
    public static final String FILINGS = "Pflichtmeldungen";
    public static final String INSIDERS = "Insidergeschäfte";
    public static final String PRODUCTS = "Optionsscheine und Zertifikate";
    public static final String SHEETS = "Stammdaten der Scheine";
    public static final String INDEXES = "Indizes";
    public static final String EXCHANGE = "Wechselkurse";
    public static final String CURVES = "Zinskurve";
    public static final String UNDERLYINGS = "Kurs des Basiswerts";
    private static final Duration TELL_AGAIN = Duration.ofSeconds(30);
    private static final Duration STILL_GOOD = Duration.ofMinutes(10);

    private Watched() {
    }

    /** For a reader that asks on its own schedule. It may begin before its provider is made known. */
    public static RequestReport requests(DataSources sources, String id, String part) {
        return new RequestReport() {
            @Override public void answered(int items, Duration took) {
                sources.answered(id, part, items, took);
            }

            @Override public void failed(String reason, Duration took) {
                sources.failed(id, part, reason, null, took);
            }
        };
    }

    /**
     * One question about one company or one product. That the provider does not keep it, which are no items or
     * {@link NotCovered}, is no word about its service; an answer and a failure are.
     */
    public static <T> T about(DataSources sources, String id, String part, Supplier<T> question, ToIntFunction<T> items) {
        long start = System.nanoTime();
        try {
            T answer = question.get();
            int found = items.applyAsInt(answer);
            if (found > 0) sources.answered(id, part, found, Duration.ofNanos(System.nanoTime() - start));
            return answer;
        } catch (NotCovered other) {
            throw other;
        } catch (RuntimeException failure) {
            sources.failed(id, part, DataSources.message(failure), failure instanceof SourceTrouble trouble ? trouble.help() : null,
                    Duration.ofNanos(System.nanoTime() - start));
            throw failure;
        }
    }

    public static ExternalNewsPort news(DataSources sources, String id, String part, ExternalNewsPort port) {
        return new ExternalNewsPort() {
            @Override public String provider() {
                return port.provider();
            }

            @Override public String label() {
                return port.label();
            }

            @Override public String accessNote() {
                return port.accessNote();
            }

            @Override public boolean scarce() {
                return port.scarce();
            }

            @Override public List<ExternalNewsItem> marketNews(Instant now) {
                return sources.watch(id, part, () -> port.marketNews(now), List::size);
            }

            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
                return sources.watch(id, part, () -> port.companyNews(symbol, now), List::size);
            }
        };
    }

    public static InterestRatesPort rates(DataSources sources, InterestRatesPort port) {
        return new InterestRatesPort() {
            @Override public String provider() {
                return port.provider();
            }

            @Override public String label() {
                return port.label();
            }

            @Override public String notice() {
                return port.notice();
            }

            @Override public List<RateQuote> recent(int days) {
                return sources.watch(port.provider(), RATES, () -> port.recent(days), List::size);
            }
        };
    }

    /** Each part the provider releases counts on its own: one it withholds does not make the others fail. */
    public static CompanyFactsPort facts(DataSources sources, CompanyFactsPort port) {
        return new CompanyFactsPort() {
            @Override public String provider() {
                return port.provider();
            }

            @Override public String label() {
                return port.label();
            }

            @Override public List<Part> facts(String symbol) {
                long start = System.nanoTime();
                List<Part> parts;
                try {
                    parts = port.facts(symbol);
                } catch (SourceTrouble trouble) {
                    if (!trouble.asked()) sources.waiting(port.provider(), new SourceNeed(trouble.help(), trouble.getMessage()));
                    else sources.failed(port.provider(), FACTS, trouble.getMessage(), trouble.help(), Duration.ofNanos(System.nanoTime() - start));
                    throw trouble;
                }
                Duration took = Duration.ofNanos(System.nanoTime() - start);
                for (Part part : parts) {
                    if (part.failure().isEmpty()) sources.answered(port.provider(), part.title(), part.lines().size(), took);
                    else sources.failed(port.provider(), part.title(), part.failure(), SourceNeed.Kind.NOTHING, took);
                }
                return parts;
            }
        };
    }

    public static AnalystRatingsPort ratings(DataSources sources, String id, AnalystRatingsPort port) {
        return new AnalystRatingsPort() {
            @Override public String label() {
                return port.label();
            }

            @Override public Optional<AnalystOpinions> ratings(String isin, String name) {
                return about(sources, id, RATINGS, () -> port.ratings(isin, name), answer -> answer.map(opinions -> Math.max(1, opinions.ratings().size())).orElse(0));
            }
        };
    }

    public static CompanyReportsPort reports(DataSources sources, String id, CompanyReportsPort port) {
        return new CompanyReportsPort() {
            @Override public String label() {
                return port.label();
            }

            @Override public Optional<Reports> reports(String isin, String name) {
                return about(sources, id, FIGURES, () -> port.reports(isin, name), answer -> answer.map(reports -> reports.figures().figures().size()).orElse(0));
            }
        };
    }

    /** The figures of a whole market. Those known before count as delivered: the provider has said that nobody reported since. */
    public static StockFiguresPort market(DataSources sources, String id, StockFiguresPort port) {
        return new StockFiguresPort() {
            @Override public Map<String, StockFigures> shipped() {
                return port.shipped();
            }

            @Override public void load(Collection<String> isins, Map<String, StockFigures> known, Consumer<StockFigures> found) {
                Set<String> there = new HashSet<>(isins);
                there.retainAll(known.keySet());
                about(sources, id, MARKET_FIGURES, () -> {
                    port.load(isins, known, one -> {
                        there.add(one.isin());
                        found.accept(one);
                    });
                    return there;
                }, Set::size);
            }
        };
    }

    /**
     * The broker's information pages: what everybody can read and what only the login opens are two sources for the
     * user, because only the second one waits for them.
     *
     * @param open     id of the public pages
     * @param customer id of the pages behind the login
     */
    public static SecurityInfoPort pages(DataSources sources, String open, String customer, SecurityInfoPort port) {
        return new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                long start = System.nanoTime();
                SecurityFundamentals snapshot;
                try {
                    snapshot = port.collectFundamentals(isin);
                } catch (RuntimeException failure) {
                    sources.failed(open, FIGURES, failure.getMessage(), null, Duration.ofNanos(System.nanoTime() - start));
                    throw failure;
                }
                Duration took = Duration.ofNanos(System.nanoTime() - start);
                if (snapshot.availability() == DataAvailability.ERROR) sources.failed(open, FIGURES, snapshot.error(), null, took);
                else if (snapshot.availability() == DataAvailability.AVAILABLE) sources.answered(open, FIGURES, snapshot.figures().size(), took);
                if (snapshot.authenticated() && snapshot.forecast() == DataAvailability.AVAILABLE) {
                    sources.answered(customer, FORECAST, (int) snapshot.figures().stream()
                            .filter(figure -> figure.kind() == com.aresstack.aitrader.domain.FundamentalFigure.Kind.ESTIMATE).count(), took);
                } else if (snapshot.authenticated() && snapshot.forecast() == DataAvailability.LOGIN_REQUIRED) {
                    sources.failed(customer, FORECAST, "comdirect hat die Anmeldung für die Firmendaten nicht angenommen.", SourceNeed.Kind.LOGIN, took);
                }
                return snapshot;
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                long start = System.nanoTime();
                AnalystOpinions snapshot;
                try {
                    snapshot = port.collectAnalysts(isin);
                } catch (RuntimeException failure) {
                    sources.failed(customer, RATINGS, failure.getMessage(), null, Duration.ofNanos(System.nanoTime() - start));
                    throw failure;
                }
                Duration took = Duration.ofNanos(System.nanoTime() - start);
                if (!snapshot.authenticated()) return snapshot;
                int found = snapshot.ratings().size() + (snapshot.provider().isPresent() ? 1 : 0);
                switch (snapshot.availability()) {
                    case AVAILABLE -> {
                        if (found > 0) sources.answered(customer, RATINGS, found, took);
                        else sources.failed(customer, RATINGS, "Seite gelesen, aber keine Bewertung erkannt; Einzelheiten stehen im Protokoll", null, took);
                    }
                    case UNAVAILABLE -> sources.answered(customer, RATINGS, 0, took);
                    case LOGIN_REQUIRED -> sources.failed(customer, RATINGS, "comdirect hat die Anmeldung für die Firmendaten nicht angenommen.",
                            SourceNeed.Kind.LOGIN, took);
                    case ERROR -> sources.failed(customer, RATINGS, snapshot.error(), null, took);
                }
                return snapshot;
            }

            @Override public AnalystReport collectReport(String isin, AnalystRating rating) {
                return told(REPORTS, () -> port.collectReport(isin, rating), report -> report.text().isEmpty() ? 0 : 1);
            }

            @Override public HouseComparison compareHouses(String isin, AnalystRating rating) {
                return told(HOUSES, () -> port.compareHouses(isin, rating), comparison -> comparison.houses().size() + (comparison.explanation().isEmpty() ? 0 : 1));
            }

            /** Pages of the customer area that are read one by one; a call without a page says nothing about the source. */
            private <T> T told(String part, Supplier<T> read, ToIntFunction<T> found) {
                long start = System.nanoTime();
                T answer;
                try {
                    answer = read.get();
                } catch (NotCovered nothing) {
                    throw nothing;
                } catch (RuntimeException failure) {
                    // Without a login nothing was asked, and the register knows that already.
                    if (!(failure instanceof SourceTrouble trouble) || trouble.asked()) {
                        sources.failed(customer, part, failure.getMessage(), failure instanceof SourceTrouble known ? known.help() : null,
                                Duration.ofNanos(System.nanoTime() - start));
                    }
                    throw failure;
                }
                Duration took = Duration.ofNanos(System.nanoTime() - start);
                int items = found.applyAsInt(answer);
                if (items > 0) sources.answered(customer, part, items, took);
                else sources.failed(customer, part, "Seite nicht erkannt; Einzelheiten stehen im Protokoll", null, took);
                return answer;
            }

            @Override public Duration pause() {
                return port.pause();
            }

            @Override public boolean authenticated() {
                return port.authenticated();
            }

            @Override public boolean partial(SecurityFundamentals snapshot) {
                return port.partial(snapshot);
            }

            @Override public boolean incomplete(SecurityFundamentals snapshot) {
                return port.incomplete(snapshot);
            }

            @Override public boolean mayHoldMore(SecurityFundamentals snapshot) {
                return port.mayHoldMore(snapshot);
            }

            @Override public boolean mayHoldMore(AnalystOpinions snapshot) {
                return port.mayHoldMore(snapshot);
            }

            @Override public Optional<Instant> authenticatedSince() {
                return port.authenticatedSince();
            }
        };
    }

    /** The finders for warrants and certificates. A search that failed says so in its page. */
    public static DerivativeFinderPort finders(DataSources sources, String id, DerivativeFinderPort port) {
        return new DerivativeFinderPort() {
            @Override public FinderForm form(FinderKind kind, String productType) {
                return sources.watch(id, PRODUCTS, () -> port.form(kind, productType), form -> 1);
            }

            @Override public FinderResultPage search(FinderQuery query) {
                long start = System.nanoTime();
                FinderResultPage page = port.search(query);
                Duration took = Duration.ofNanos(System.nanoTime() - start);
                if (page.failed()) sources.failed(id, PRODUCTS, page.error(), null, took);
                else sources.answered(id, PRODUCTS, page.hits().size(), took);
                return page;
            }

            @Override public List<FinderOption> underlyings(FinderKind kind, String text) {
                return port.underlyings(kind, text);
            }
        };
    }

    public static IndexCatalogPort indexes(DataSources sources, String id, IndexCatalogPort port) {
        return progress -> sources.watch(id, INDEXES, () -> port.collectCatalog(progress), catalog -> catalog.indexes().size());
    }

    /** The members of an index; an index the provider lists no members of says nothing about the provider. */
    public static IndexMembersPort members(DataSources sources, String id, IndexMembersPort port) {
        return new IndexMembersPort() {
            @Override public IndexComposition collectMembers(MarketIndex index) {
                long start = System.nanoTime();
                IndexComposition members;
                try {
                    members = port.collectMembers(index);
                } catch (RuntimeException failure) {
                    sources.failed(id, INDEXES, failure.getMessage(), null, Duration.ofNanos(System.nanoTime() - start));
                    throw failure;
                }
                Duration took = Duration.ofNanos(System.nanoTime() - start);
                if (members.status() == IndexComposition.Status.ERROR) sources.failed(id, INDEXES, members.error(), null, took);
                else if (!members.members().isEmpty()) sources.answered(id, INDEXES, members.members().size(), took);
                return members;
            }

            @Override public IndexComposition.Change compare(IndexComposition from, IndexComposition to) {
                return port.compare(from, to);
            }
        };
    }

    /** A calendar source answers properly without events when nothing is due; only a refusal is one. */
    public static EventCalendarSource calendar(DataSources sources, String id, EventCalendarSource port) {
        return new EventCalendarSource() {
            @Override public String name() {
                return port.name();
            }

            @Override public EventFeed load(EventQuery query) {
                long start = System.nanoTime();
                EventFeed feed;
                try {
                    feed = port.load(query);
                } catch (RuntimeException | LinkageError failure) {
                    String reason = failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage();
                    sources.failed(id, EVENTS, reason, failure instanceof SourceTrouble trouble ? trouble.help() : null,
                            Duration.ofNanos(System.nanoTime() - start));
                    throw failure;
                }
                Duration took = Duration.ofNanos(System.nanoTime() - start);
                if (feed == null) sources.failed(id, EVENTS, "Die Quelle lieferte nichts.", null, took);
                else if (!feed.problem().isEmpty()) sources.failed(id, EVENTS, "Abruf unvollständig: " + feed.problem(), null, took);
                // A calendar that has nothing to read again asks nobody. After an outage that is no sign that the provider is back.
                else if (!feed.events().isEmpty() || !failing(sources, id, EVENTS)) sources.answered(id, EVENTS, feed.events().size(), took);
                return feed;
            }
        };
    }

    /** The broker's public news pages; a list that is not due yet is no request and says nothing about them. */
    public static PublicNews pages(DataSources sources, String id, PublicNews port) {
        return new PublicNews() {
            @Override public Page about(String isin, Kind kind, int page) {
                return sources.watch(id, NEWS, () -> port.about(isin, kind, page), read -> read.headlines().size());
            }

            @Override public Optional<Listing> next(boolean everything) {
                long start = System.nanoTime();
                try {
                    Optional<Listing> list = port.next(everything);
                    list.ifPresent(read -> sources.answered(id, NEWS, read.headlines().size(), Duration.ofNanos(System.nanoTime() - start)));
                    return list;
                } catch (RuntimeException | LinkageError failure) {
                    String reason = failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage();
                    sources.failed(id, NEWS, reason, null, Duration.ofNanos(System.nanoTime() - start));
                    throw failure;
                }
            }
        };
    }

    private static boolean failing(DataSources sources, String id, String part) {
        return sources.of(id).stream().flatMap(status -> status.parts().stream())
                .anyMatch(known -> known.name().equals(part) && known.state() == SourceStatus.State.FAILED);
    }

    /** A company without reports of its insiders answers properly with nothing. */
    public static InsiderTradesPort insiders(DataSources sources, String id, InsiderTradesPort port) {
        return new InsiderTradesPort() {
            @Override public String provider() {
                return port.provider();
            }

            @Override public String label() {
                return port.label();
            }

            @Override public String accessNote() {
                return port.accessNote();
            }

            @Override public List<InsiderTransaction> load(String symbol, Set<String> knownFilingIds) {
                return sources.watch(id, INSIDERS, () -> port.load(symbol, knownFilingIds), List::size);
            }
        };
    }

    /**
     * The broker's quotes. They arrive many times a second, so the register hears of them now and then only. An
     * error of one listing says little about the broker: it counts while no other listing delivers.
     *
     * @param open whether the user is signed in. A question without a login never reached the broker; the register
     *             then says what the broker waits for instead of a failure
     */
    public static MarketDataPort quotes(DataSources sources, String id, BooleanSupplier open, MarketDataPort port) {
        Pulse pulse = new Pulse(sources, id, QUOTES, open);
        return new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing listing) {
                return pulse.ask(() -> port.load(listing), snapshot -> 1);
            }

            @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                return port.subscribe(listing, snapshot -> {
                    pulse.good(1, Duration.ZERO);
                    onSnapshot.accept(snapshot);
                }, failure -> {
                    pulse.bad(failure);
                    onError.accept(failure);
                });
            }

            @Override public Subscription subscribeDepth(Listing listing, int levels, Consumer<MarketDepthUpdate> onUpdate, Consumer<Throwable> onError) {
                return port.subscribeDepth(listing, levels, onUpdate, onError);
            }
        };
    }

    /** The broker's candles, told like its quotes. */
    public static HistoricalDataPort courses(DataSources sources, String id, BooleanSupplier open, HistoricalDataPort port) {
        Pulse pulse = new Pulse(sources, id, COURSES, open);
        return new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
                return pulse.ask(() -> port.load(listing, request), snapshot -> snapshot.candles().size());
            }

            @Override public Subscription subscribe(Listing listing, HistoryRequest request, Consumer<HistoricalDataSnapshot> onSnapshot,
                                                    Consumer<Throwable> onError) {
                return port.subscribe(listing, request, snapshot -> {
                    if (!snapshot.candles().isEmpty()) pulse.good(snapshot.candles().size(), Duration.ZERO);
                    onSnapshot.accept(snapshot);
                }, failure -> {
                    pulse.bad(failure);
                    onError.accept(failure);
                });
            }
        };
    }

    /** The broker's headlines, told like its quotes. */
    public static NewsPort headlines(DataSources sources, String id, BooleanSupplier open, NewsPort port) {
        Pulse pulse = new Pulse(sources, id, NEWS, open);
        return new NewsPort() {
            @Override public List<NewsHeadline> loadNews() {
                return pulse.ask(port::loadNews, List::size);
            }

            @Override public List<NewsHeadline> loadNews(Instant since) {
                return pulse.ask(() -> port.loadNews(since), List::size);
            }

            // An extra beside the general list: whether it answers says nothing about the news as a whole.
            @Override public List<NewsHeadline> about(String instrumentId) {
                return port.about(instrumentId);
            }

            @Override public NewsHistoryMode historyMode() {
                return port.historyMode();
            }
        };
    }

    /** Tells the register of a stream of answers without telling it of each one. */
    private static final class Pulse {
        private final DataSources sources;
        private final String id;
        private final String part;
        private final BooleanSupplier open;
        private final AtomicLong good = new AtomicLong();
        private final AtomicLong told = new AtomicLong();

        private Pulse(DataSources sources, String id, String part, BooleanSupplier open) {
            this.sources = sources;
            this.id = id;
            this.part = part;
            this.open = open;
        }

        private <T> T ask(Supplier<T> request, ToIntFunction<T> items) {
            long start = System.nanoTime();
            T answer;
            try {
                answer = request.get();
            } catch (RuntimeException failure) {
                bad(failure);
                throw failure;
            }
            int found = answer == null ? 0 : items.applyAsInt(answer);
            if (found > 0) good(found, Duration.ofNanos(System.nanoTime() - start));
            return answer;
        }

        private void good(int items, Duration took) {
            long now = System.nanoTime();
            good.set(now);
            long before = told.get();
            if (before != 0 && now - before < TELL_AGAIN.toNanos() || !told.compareAndSet(before, now)) return;
            sources.answered(id, part, items, took);
        }

        private void bad(Throwable failure) {
            if (!open.getAsBoolean()) {
                told.set(0);
                sources.look(id);
                return;
            }
            long last = good.get();
            if (last != 0 && System.nanoTime() - last < STILL_GOOD.toNanos()) return;
            // The name of the broker's protocol means nothing to the user.
            String reason = failure == null || failure.getMessage() == null || failure.getMessage().isBlank() ? "Abruf fehlgeschlagen"
                    : failure.getMessage().replace("TBMX-", "").replace("TBMX", "comdirect");
            told.set(0);
            sources.failed(id, part, reason, failure instanceof SourceTrouble trouble ? trouble.help() : null, Duration.ZERO);
        }
    }

    public static ArticleReader articles(DataSources sources, String id, ArticleReader port) {
        return url -> sources.watch(id, ARTICLES, () -> port.read(url), article -> article.text().isEmpty() ? 0 : 1);
    }
}
