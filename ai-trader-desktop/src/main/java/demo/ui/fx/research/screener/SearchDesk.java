package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.ReadySearches;
import com.aresstack.aitrader.analysis.research.screener.SearchResult;
import com.aresstack.aitrader.analysis.research.screener.SearchResult.Hit;
import com.aresstack.aitrader.analysis.research.screener.SearchRun;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.screener.StockSearch;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;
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
    }

    /** @param search id of a search, or null for just the market */
    public record Request(String market, String search) {
    }

    /** Below this part of a market a result is a beginning, not something to tell the user about. */
    private static final double COMPLETE = 0.9;
    private static final int NAMED = 4;

    private final StockDesk stocks;
    private final SearchBook book;
    private final Supplier<Optional<Notifications>> notifications;
    private final Runnable openWindow;
    private final Clock clock;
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
    private volatile Request request;

    /** @param openWindow brings the window of the searches on screen */
    SearchDesk(StockDesk stocks, SearchBook book, Supplier<Optional<Notifications>> notifications, Runnable openWindow, Clock clock) {
        this.stocks = stocks;
        this.book = book;
        this.notifications = notifications;
        this.openWindow = openWindow;
        this.clock = clock;
        stocks.listen(new StockDesk.Listener() {
            @Override public void changed(String market) {
                if (used(market)) later(market);
            }
        });
        book.onChange(() -> {
            watchBells();
            watching.values().stream().map(Request::market).distinct().forEach(this::later);
        });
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

    /** Starts looking for new hits in the markets the user wants to hear from. */
    void watchBells() {
        book.watched().forEach(stocks::need);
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
        return watching.values().stream().anyMatch(shown -> shown.market().equals(market)) || book.watched().contains(market);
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
            tell(result, facts);
        }
    }

    /** The selected searches first, the one that has to look for patterns last. */
    private List<StockSearch> wanted(String market) {
        Set<String> selected = watching.values().stream().filter(shown -> shown.market().equals(market) && shown.search() != null)
                .map(Request::search).collect(Collectors.toSet());
        boolean shown = watching.values().stream().anyMatch(one -> one.market().equals(market));
        List<StockSearch> searches = new ArrayList<>(book.all());
        if (!shown) searches.removeIf(search -> book.bell(search.id()).filter(bell -> bell.on() && bell.market().equals(market)).isEmpty());
        searches.sort(java.util.Comparator.comparingInt(search -> selected.contains(search.id()) ? 0 : search.id().equals(ReadySearches.PATTERN.id()) ? 2 : 1));
        return searches;
    }

    // ── Telling the user ────────────────────────────────────────

    /** Switches the notices of a search on or off for this market; hits that are there already are no news. */
    public void ring(String search, String market, boolean on) {
        if (on) result(market, search).filter(result -> result.session() != null)
                .ifPresent(result -> book.tell(search, result.session(), fresh(result).stream().map(hit -> hit.stock().isin()).collect(Collectors.toSet())));
        book.ring(search, market, on);
    }

    private static List<Hit> fresh(SearchResult result) {
        return result.hits().stream().filter(Hit::fresh).toList();
    }

    private void tell(SearchResult result, MarketFacts facts) {
        String search = result.search().id();
        if (book.bell(search).filter(bell -> bell.on() && bell.market().equals(result.market())).isEmpty()) return;
        long current = facts.stocks().stream().filter(facts::current).count();
        if (result.session() == null || current < COMPLETE * facts.members()) return;
        List<Hit> fresh = fresh(result);
        Set<String> news = book.tell(search, result.session(), fresh.stream().map(hit -> hit.stock().isin()).collect(Collectors.toSet()));
        if (news.isEmpty()) return;
        List<Hit> told = fresh.stream().filter(hit -> news.contains(hit.stock().isin())).toList();
        notifications.get().ifPresent(center -> center.tell(notice(result, told)));
    }

    private Notice notice(SearchResult result, List<Hit> hits) {
        String name = result.search().name();
        Request place = new Request(result.market(), result.search().id());
        boolean single = hits.size() == 1;
        String title = single ? hits.getFirst().stock().name() + ": " + name : name + ": " + hits.size() + " neue Treffer";
        String text = single ? hits.getFirst().reason()
                : hits.stream().limit(NAMED).map(Hit::stock).map(StockFacts::name).collect(Collectors.joining(", "))
                  + (hits.size() > NAMED ? " und " + (hits.size() - NAMED) + " weitere" : "") + " (" + result.marketLabel() + ")";
        return new Notice("search:" + place.market() + ":" + place.search(), Notice.Kind.NEWS, title, text, null, clock.instant(), () -> open(place));
    }

    @Override public void close() {
        worker.shutdownNow();
    }
}
