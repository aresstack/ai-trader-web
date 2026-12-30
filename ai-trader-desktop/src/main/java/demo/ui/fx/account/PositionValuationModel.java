package demo.ui.fx.account;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ValueAccountPositions;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.PortfolioSummary;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.practice.PracticeInstrument;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.util.Duration;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Joins the selected account's positions with instrument details and live quotes.
 *
 * <p>Instrument details and quotes are requested once per instrument while it is held and
 * released when the position disappears or the account changes. All state changes happen on the
 * FX thread; requests run on the shared worker. Without market data the broker values are still
 * shown, and the data quality says so.
 *
 * <p>A practice account names its own venue and remembers names and last prices, so its positions
 * are complete without a connection.
 */
public final class PositionValuationModel implements AutoCloseable {
    private final AccountOverviewController accounts;
    private final MarketOverview market;
    private final ListingPreference preference;
    private final Executor worker;
    private final Clock clock;
    private final ValueAccountPositions valuation;
    private final ObservableList<PositionValuation> rows = FXCollections.observableArrayList();
    private final ObservableList<PositionValuation> readOnlyRows = FXCollections.unmodifiableObservableList(rows);
    private final ReadOnlyObjectWrapper<PortfolioSummary> summary = new ReadOnlyObjectWrapper<>();
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final ChangeListener<AccountPortfolio> portfolioListener =
            (observable, oldValue, value) -> portfolioChanged(value);
    private final Timeline ageing;
    private boolean closed;

    /** Broker values only, e.g. without a market data connection. */
    public PositionValuationModel(AccountOverviewController accounts) {
        this(accounts, null, ListingPreference.first(), Runnable::run, Clock.systemUTC());
    }

    public PositionValuationModel(AccountOverviewController accounts, MarketOverview market,
                                  ListingPreference preference, Executor worker, Clock clock) {
        this(accounts, market, preference, worker, clock, CurrencyRates.none());
    }

    /** @param rates convert a position the broker states no value for and that is quoted in another currency */
    public PositionValuationModel(AccountOverviewController accounts, MarketOverview market,
                                  ListingPreference preference, Executor worker, Clock clock, CurrencyRates rates) {
        valuation = new ValueAccountPositions(rates);
        this.accounts = accounts;
        this.market = market;
        this.preference = preference == null ? ListingPreference.first() : preference;
        this.worker = worker;
        this.clock = clock;
        accounts.portfolioProperty().addListener(portfolioListener);
        // Re-evaluate quote age so a quote that stops updating turns stale without a new tick.
        ageing = new Timeline(new KeyFrame(Duration.seconds(30), event -> recompute()));
        ageing.setCycleCount(Timeline.INDEFINITE);
        ageing.play();
        portfolioChanged(accounts.portfolioProperty().get());
    }

    public ObservableList<PositionValuation> rows() { return readOnlyRows; }
    public ReadOnlyObjectProperty<PortfolioSummary> summaryProperty() { return summary.getReadOnlyProperty(); }
    public boolean hasMarketData() { return market != null; }

    private void portfolioChanged(AccountPortfolio portfolio) {
        if (closed) return;
        Set<String> held = new LinkedHashSet<>();
        if (portfolio != null) {
            for (AccountPosition position : portfolio.positions()) {
                if (position.instrumentId() != null && !position.instrumentId().isBlank()) held.add(position.instrumentId());
            }
        }
        for (String id : new ArrayList<>(entries.keySet())) {
            if (!held.contains(id) || movedToAnotherVenue(entries.get(id))) entries.remove(id).close();
        }
        for (String id : held) {
            if (!entries.containsKey(id)) {
                Entry entry = new Entry(id);
                entries.put(id, entry);
                accounts.practiceInstrument(id).ifPresent(known -> {
                    entry.instrument = known.instrument();
                    entry.listing = known.listing();
                    entry.quote = lastKnown(known);
                });
                start(entry);
            }
        }
        recompute();
    }

    /** A practice position is quoted at the venue it was traded at last. */
    private boolean movedToAnotherVenue(Entry entry) {
        return entry.listing != null && accounts.practiceInstrument(entry.id)
                .filter(known -> !known.listing().id().equals(entry.listing.id())).isPresent();
    }

    /** The price a practice account remembers, as if it had just arrived; its time tells how old it is. */
    private static MarketDataSnapshot lastKnown(PracticeInstrument known) {
        PracticeInstrument.Price price = known.price();
        if (price == null) return null;
        MarketDataSnapshot.Quote bid = new MarketDataSnapshot.Quote(price.bid(), null, price.time());
        MarketDataSnapshot.Quote last = price.last() == null ? bid : new MarketDataSnapshot.Quote(price.last(), null, price.time());
        return new MarketDataSnapshot(known.listing(), "", Optional.of(last), Optional.of(bid), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), price.time() == null ? java.time.Instant.EPOCH : price.time());
    }

    private void start(Entry entry) {
        if (market == null) return;
        Listing known = entry.listing;
        worker.execute(() -> {
            if (entry.closed) return;
            if (known != null) {
                subscribe(entry, known);
                return;
            }
            Optional<Instrument> instrument;
            try {
                instrument = market.instrument(entry.id);
            } catch (RuntimeException failure) {
                instrument = Optional.empty();
            }
            Instrument resolved = instrument.orElse(null);
            Platform.runLater(() -> {
                entry.instrument = resolved;
                recompute();
            });
            if (resolved == null || entry.closed) return;
            Listing listing;
            try {
                listing = preference.choose(resolved, market.listings(resolved)).orElse(null);
            } catch (RuntimeException failure) {
                listing = null;
            }
            if (listing == null || entry.closed) return;
            Listing chosen = listing;
            Platform.runLater(() -> {
                entry.listing = chosen;
                recompute();
            });
            subscribe(entry, chosen);
        });
    }

    private void subscribe(Entry entry, Listing listing) {
        try {
            Subscription subscription = market.subscribeMarketData(listing,
                    snapshot -> Platform.runLater(() -> quote(entry, snapshot)),
                    failure -> Platform.runLater(() -> quote(entry, null)));
            Platform.runLater(() -> {
                if (entry.closed || closed) closeOffThread(subscription);
                else entry.subscription = subscription;
            });
        } catch (UnsupportedOperationException unsupported) {
            try {
                MarketDataSnapshot snapshot = market.marketData(listing);
                Platform.runLater(() -> quote(entry, snapshot));
            } catch (RuntimeException ignored) {
                // The row keeps the broker values and reports the missing quote.
            }
        } catch (RuntimeException ignored) {
            // The row keeps the broker values and reports the missing quote.
        }
    }

    private void quote(Entry entry, MarketDataSnapshot snapshot) {
        if (entry.closed || closed) return;
        entry.quote = snapshot != null ? snapshot
                : accounts.practiceInstrument(entry.id).map(PositionValuationModel::lastKnown).orElse(null);
        recompute();
    }

    private void recompute() {
        if (closed) return;
        AccountPortfolio portfolio = accounts.portfolioProperty().get();
        if (portfolio == null) {
            rows.clear();
            summary.set(null);
            return;
        }
        List<PositionValuation> values = new ArrayList<>();
        for (AccountPosition position : portfolio.positions()) {
            Entry entry = position.instrumentId() == null ? null : entries.get(position.instrumentId());
            values.add(valuation.value(position, portfolio.currency(),
                    entry == null ? null : entry.instrument, entry == null ? null : entry.listing,
                    entry == null ? null : entry.quote, clock.instant()));
        }
        rows.setAll(values);
        summary.set(valuation.summarize(values, portfolio.currency()));
    }

    private static void closeOffThread(Subscription subscription) {
        if (subscription == null) return;
        Thread cleanup = new Thread(subscription::close, "position-quote-cleanup");
        cleanup.setDaemon(true);
        cleanup.start();
    }

    @Override public void close() {
        closed = true;
        ageing.stop();
        accounts.portfolioProperty().removeListener(portfolioListener);
        entries.values().forEach(Entry::close);
        entries.clear();
    }

    private static final class Entry {
        private final String id;
        private volatile boolean closed;
        private Instrument instrument;
        private Listing listing;
        private MarketDataSnapshot quote;
        private Subscription subscription;

        private Entry(String id) {
            this.id = id;
        }

        private void close() {
            closed = true;
            closeOffThread(subscription);
            subscription = null;
        }
    }
}
