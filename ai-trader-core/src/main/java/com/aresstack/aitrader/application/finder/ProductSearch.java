package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.DerivativeFinder;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Looks for fitting products in the provider's two finders. It fills in the criteria somebody with experience
 * would take, reads the lists, works out what every product means for the expectation and puts the best first.
 *
 * <p>One question at a time goes to the provider. When searches wait for each other, the latest goes first,
 * and an older one goes on afterwards without asking anything twice.
 */
public final class ProductSearch implements FittingProducts {
    private static final System.Logger LOG = System.getLogger(ProductSearch.class.getName());
    private static final Duration PATIENCE = Duration.ofSeconds(5);

    private final Supplier<TraderProfile> profile;
    private final Supplier<String> usualIssuer;
    private final Consumer<String> rememberIssuer;
    private final Executor worker;
    private final FinderRows finder;
    private final SearchRun.Sources sources;
    private final ProductQuotes quotes;
    private final ProductByNumber numbers;
    /** Newest first. */
    private final Deque<Search> searches = new ArrayDeque<>();
    private boolean working;
    private volatile Search current;

    /**
     * @param profile        what the user usually trades
     * @param venues         the venue the user prefers for an instrument
     * @param usualIssuer    the issuer chosen last, by its name or the provider's key; empty for all
     * @param rememberIssuer keeps the user's choice of an issuer
     */
    public ProductSearch(DerivativeFinder finder, TradingData data, DerivativeAnalysis derivatives, Supplier<CurrencyRates> rates, Supplier<TraderProfile> profile, ListingPreference venues,
                         Supplier<String> usualIssuer, Consumer<String> rememberIssuer, Clock clock, Executor worker) {
        this(finder, data, derivatives, rates, profile, venues, usualIssuer, rememberIssuer, clock, worker, PATIENCE);
    }

    /** @param patience how long to wait for an exchange rate that is still being loaded */
    ProductSearch(DerivativeFinder finder, TradingData data, DerivativeAnalysis derivatives, Supplier<CurrencyRates> rates, Supplier<TraderProfile> profile, ListingPreference venues,
                  Supplier<String> usualIssuer, Consumer<String> rememberIssuer, Clock clock, Executor worker, Duration patience) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.usualIssuer = usualIssuer;
        this.rememberIssuer = rememberIssuer;
        this.worker = worker;
        this.finder = new FinderRows(finder, derivatives, this::giveWay, clock);
        UnderlyingReader reader = new UnderlyingReader(data, rates, venues, clock);
        this.sources = new SearchRun.Sources(new Markets(reader, clock), reader, this.finder, new ProductEvaluation(derivatives, reader, clock), patience, clock);
        this.quotes = new ProductQuotes(data, clock);
        this.numbers = new ProductByNumber(finder, data, derivatives, quotes, clock);
    }

    /** One search and who wants to hear of it. */
    private static final class Search implements Subscription {
        private final SearchRun run;
        private final Consumer<Result> listener;
        private volatile boolean closed;

        Search(SearchRun run, Consumer<Result> listener) {
            this.run = run;
            this.listener = listener;
        }

        @Override public void close() {
            closed = true;
        }

        void tell(Result result) {
            if (closed) return;
            try {
                listener.accept(result);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Ein Empfänger der Produktsuche ist gescheitert.", e);
            }
        }
    }

    /** Calls off a question to the provider because its search was closed or a later one waits. */
    private static final class CalledOff extends RuntimeException {
        CalledOff() {
            super(null, null, false, false);
        }
    }

    @Override public Subscription search(Request request, Consumer<Result> onResult) {
        Search search = new Search(run(request), onResult);
        synchronized (searches) {
            searches.push(search);
            if (working) return search;
            working = true;
        }
        try {
            worker.execute(this::work);
        } catch (RejectedExecutionException closing) {
            synchronized (searches) {
                working = false;
            }
        }
        return search;
    }

    @Override public Optional<Result> known(Request request) {
        SearchRun run = run(request);
        if (!run.recall(FinderRows.USABLE)) return Optional.empty();
        run.finish();
        return Optional.of(run.result());
    }

    @Override public Result value(Request request, List<Picked> products) {
        SearchRun run = run(request);
        try {
            return run.value(products, quotes);
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Gewählte Produkte ließen sich nicht berechnen.", e);
            run.fail("Die Berechnung ist an einem Fehler gescheitert.");
            return run.result();
        }
    }

    @Override public Numbered numbered(InstrumentRef number) {
        return numbers.find(number);
    }

    @Override public List<String> issuers() {
        return finder.issuers();
    }

    @Override public String usualIssuer() {
        return finder.issuerName(issuer());
    }

    private String issuer() {
        String issuer = usualIssuer.get();
        return issuer == null ? "" : issuer.strip();
    }

    @Override public void chooseIssuer(String issuer) {
        rememberIssuer.accept(issuer == null ? "" : issuer.strip());
    }

    private SearchRun run(Request request) {
        return new SearchRun(request, profile.get(), issuer(), sources);
    }

    private void work() {
        while (true) {
            synchronized (searches) {
                searches.removeIf(search -> search.closed || search.run.finished());
                current = searches.peek();
                if (current == null) {
                    working = false;
                    return;
                }
            }
            try {
                current.run.step();
                current.tell(current.run.result());
            } catch (CalledOff e) {
                // Whoever waits goes first; what was asked so far is remembered.
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Produktsuche abgebrochen.", e);
                current.run.fail("Die Suche ist an einem Fehler gescheitert.");
                current.tell(current.run.result());
            }
        }
    }

    private void giveWay() {
        Search asking = current;
        synchronized (searches) {
            if (asking == null || asking.closed || searches.peek() != asking) throw new CalledOff();
        }
    }
}
