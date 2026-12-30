package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.research.screener.Condition;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.SearchResult;
import com.aresstack.aitrader.analysis.research.screener.SearchRun;
import com.aresstack.aitrader.analysis.research.screener.StockSearch;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Collectors;

/**
 * Runs the searches. While a window shows a market all of them are kept up to date, so their number of hits can stand
 * beside their names; without a window only those that tell the user about new hits.
 *
 * <p>May be used from any thread; listeners are called on the desk's own thread.
 */
public final class SearchDesk implements AutoCloseable {
    public interface Listener {
        /** A search has a newer result in this market. */
        default void found(String market, SearchResult result) {
        }

        /** Somebody wants the user to see a search, e.g. a notice about a new hit. */
        default void asked(Request request) {
        }

        /** A search was added, changed or deleted, or its bell was switched. */
        default void searchesChanged() {
        }
    }

    /** @param search id of a search, or null for just the market */
    public record Request(String market, String search) {
    }

    /** Below this part of a market a result is a beginning, not something to tell the user about. */
    private static final double COMPLETE = 0.9;

    private final StockDesk stocks;
    private final SearchBook book;
    private final SearchBells bells;
    private final Runnable openWindow;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    /** Owner to the market its window shows and the search selected there. */
    private final Map<String, Request> watching = new ConcurrentHashMap<>();
    private final Map<Request, SearchResult> results = new ConcurrentHashMap<>();
    private final Set<String> waiting = ConcurrentHashMap.newKeySet();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "stock-search");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });
    private final Runnable rules;
    private volatile Request request;

    /** @param openWindow brings the window of the searches on screen */
    SearchDesk(StockDesk stocks, SearchBook book, SearchBells bells, Runnable openWindow) {
        this.stocks = stocks;
        this.book = book;
        this.bells = bells;
        this.openWindow = openWindow;
        stocks.listen(new StockDesk.Listener() {
            @Override public void changed(String market) {
                if (used(market)) later(market);
            }
        });
        book.onChange(() -> {
            watching.values().stream().map(Request::market).distinct().forEach(this::later);
            listeners.forEach(Listener::searchesChanged);
        });
        bells.onChange(() -> {
            // What somebody waits for is looked for without any window.
            bells.watched().forEach(place -> {
                stocks.need(place.market());
                if (result(place.market(), place.search()).isEmpty()) later(place.market());
            });
            listeners.forEach(Listener::searchesChanged);
        });
        rules = PatternRules.observe(() -> {
            // How strictly patterns are recognised has changed: what was found by them no longer holds.
            Set<String> markets = results.keySet().stream().map(Request::market).collect(Collectors.toSet());
            results.keySet().removeIf(place -> book.find(place.search()).filter(SearchDesk::seeks).isPresent());
            markets.stream().filter(this::used).forEach(this::later);
        });
    }

    private static boolean seeks(StockSearch search) {
        return search.conditions().stream().anyMatch(Condition.PatternSeen.class::isInstance);
    }

    public StockDesk stocks() {
        return stocks;
    }

    public SearchBook book() {
        return book;
    }

    public void listen(Listener listener) {
        listeners.add(listener);
    }

    public void forget(Listener listener) {
        listeners.remove(listener);
    }

    /** The owner's window shows this market with this search; the search is run first. */
    public void show(String owner, String market, String search) {
        if (market == null) return;
        Request before = watching.put(owner, new Request(market, search));
        stocks.show(owner, market);
        if (before == null || !market.equals(before.market())) later(market);
    }

    public void hide(String owner) {
        watching.remove(owner);
        stocks.hide(owner);
    }

    /** The newest result; empty while the search has not been run in this market. */
    public Optional<SearchResult> result(String market, String search) {
        return market == null || search == null ? Optional.empty() : Optional.ofNullable(results.get(new Request(market, search)));
    }

    /** Runs a search now, on the caller's thread; waits a little for a market nobody has looked at yet. */
    public Optional<SearchResult> run(StockSearch search, String market, Duration patience) {
        return stocks.await(market, patience).map(facts -> SearchRun.run(search, facts));
    }

    /** Brings the searches on screen with this one selected. */
    public void open(Request wanted) {
        request = wanted;
        openWindow.run();
        listeners.forEach(listener -> listener.asked(wanted));
    }

    /** What a window that is just opening should show; only the first one gets the answer. */
    Optional<Request> takeRequest() {
        Request wanted = request;
        request = null;
        return Optional.ofNullable(wanted);
    }

    private boolean used(String market) {
        return watching.values().stream().anyMatch(shown -> shown.market().equals(market)) || bells.watched().stream().anyMatch(place -> place.market().equals(market));
    }

    private void later(String market) {
        if (!waiting.add(market)) return;
        try {
            worker.execute(() -> {
                waiting.remove(market);
                try {
                    runAll(market);
                } catch (RuntimeException failure) {
                    System.getLogger(SearchDesk.class.getName()).log(System.Logger.Level.WARNING, "Suche fehlgeschlagen", failure);
                }
            });
        } catch (RejectedExecutionException closed) {
            waiting.remove(market);
        }
    }

    private void runAll(String market) {
        MarketFacts facts = stocks.facts(market).orElse(null);
        if (facts == null) return;
        for (StockSearch search : wanted(market)) {
            // Something newer is there already: the rest would be run for nothing.
            if (stocks.facts(market).orElse(facts) != facts) {
                later(market);
                return;
            }
            SearchResult result = SearchRun.run(search, facts);
            results.put(new Request(market, search.id()), result);
            listeners.forEach(listener -> listener.found(market, result));
            // Below that part of a market the hits are remembered, but nobody is told yet.
            bells.found(result, facts.stocks().stream().filter(facts::current).count() >= COMPLETE * facts.members());
        }
    }

    /** The selected searches first, the one that has to look for patterns last. */
    private List<StockSearch> wanted(String market) {
        Set<String> selected = watching.values().stream().filter(shown -> shown.market().equals(market) && shown.search() != null)
                .map(Request::search).collect(Collectors.toSet());
        boolean shown = watching.values().stream().anyMatch(one -> one.market().equals(market));
        List<StockSearch> searches = new ArrayList<>(book.all());
        if (!shown) {
            Set<Request> waited = bells.watched();
            searches.removeIf(search -> !waited.contains(new Request(market, search.id())));
        }
        searches.sort(Comparator.comparingInt(search -> selected.contains(search.id()) ? 0 : seeks(search) ? 2 : 1));
        return searches;
    }

    // ── The user's own searches and the bells ───────────────────

    /** Whether the user is told about new hits of this search in this market. */
    public boolean rings(String market, String search) {
        return market != null && search != null && bells.on(new Request(market, search));
    }

    /** Switches the notices of a search on or off for this market; hits that are there already are no news. */
    public void ring(String search, String market, boolean on) {
        Request place = new Request(market, search);
        bells.ring(place, label(place), on);
    }

    /** What the user calls a search in a market, e.g. "Stark gefallen, DAX". */
    public String label(Request place) {
        return book.find(place.search()).map(StockSearch::name).orElse("Suche")
                + stocks.markets().find(place.market()).map(market -> ", " + market.label()).orElse("");
    }

    /**
     * Keeps an own search. A new one tells about new hits in the market it was made for until the user switches that off.
     *
     * @return the search as it is kept; its name may have got a number so that no two have the same
     */
    public StockSearch save(StockSearch search, String market) {
        boolean fresh = !book.isOwn(search.id());
        StockSearch kept = book.save(search, market);
        if (fresh && market != null) ring(kept.id(), market, true);
        else bells.renamed(kept.id(), this::label);
        return kept;
    }

    /** Takes a deletion back, with its bell. */
    public void restore(StockSearch search, String market, boolean rang) {
        StockSearch kept = book.save(search, market);
        if (rang && market != null) ring(kept.id(), market, true);
    }

    public void delete(String search) {
        bells.forget(search);
        book.delete(search);
    }

    /** What an alarm can wait for: every search in the markets on screen, the own ones where they were made, and what has one. */
    public List<Request> places() {
        Set<Request> places = new LinkedHashSet<>();
        List<String> markets = watching.values().stream().map(Request::market).distinct().toList();
        if (markets.isEmpty()) markets = stocks.markets().all().stream().limit(1).map(StockMarkets.Market::id).toList();
        for (StockSearch search : book.all()) {
            for (String market : markets) places.add(new Request(market, search.id()));
            book.market(search.id()).ifPresent(market -> places.add(new Request(market, search.id())));
        }
        places.addAll(bells.watched());
        return List.copyOf(places);
    }

    @Override public void close() {
        rules.run();
        bells.close();
        worker.shutdownNow();
    }
}
