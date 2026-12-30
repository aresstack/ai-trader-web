package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.sectors.SectorFunds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.research.screener.StockDesk;
import javafx.application.Platform;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The sectors of every market in use: a market is taken apart once for each of its states, for all windows and tools
 * together. It also leads to the windows, e.g. from the search in the title bar to the sector somebody typed.
 */
public final class SectorDesk {
    /**
     * What a window should show.
     *
     * @param market id of a market; null for the one the window shows anyway
     * @param key    of a row in the {@link SectorTree}
     */
    public record Request(String market, String key) {
        public Request {
            Objects.requireNonNull(key, "key");
        }
    }

    private record Known(MarketFacts facts, CompletableFuture<SectorTree> tree) {
    }

    private final StockDesk stocks;
    private final SectorFunds funds;
    private final Executor worker;
    private final Function<PanelKind, String> opener;
    private final Function<String, Optional<Instrument>> finder;
    private final Map<String, Instrument> found = new ConcurrentHashMap<>();
    private final Map<String, Known> known = new ConcurrentHashMap<>();
    private final Map<String, Consumer<Request>> windows = new ConcurrentHashMap<>();

    /**
     * @param opener brings a window of this kind on screen and returns its id; called on a worker thread
     * @param finder asks the broker for the security with this ISIN; called on a worker thread
     */
    public SectorDesk(StockDesk stocks, SectorFunds funds, Executor worker, Function<PanelKind, String> opener, Function<String, Optional<Instrument>> finder) {
        this.stocks = stocks;
        this.funds = funds;
        this.worker = worker;
        this.opener = opener;
        this.finder = finder;
    }

    public StockDesk stocks() {
        return stocks;
    }

    /** This state of a market taken apart, on a worker thread unless somebody has asked for it before. */
    public CompletableFuture<SectorTree> tree(MarketFacts facts) {
        return known.compute(facts.code(), (market, before) -> before != null && before.facts() == facts ? before
                : new Known(facts, CompletableFuture.supplyAsync(() -> SectorTree.of(facts), worker))).tree();
    }

    /** For worker threads, e.g. a tool of the advisors: waits a little for a market nobody has looked at yet. */
    public Optional<SectorTree> await(String market, Duration patience) {
        return stocks.await(market, patience).map(facts -> {
            Known now = known.get(market);
            if (now != null && now.facts() == facts && now.tree().isDone() && !now.tree().isCompletedExceptionally()) return now.tree().join();
            SectorTree tree = SectorTree.of(facts);
            known.put(market, new Known(facts, CompletableFuture.completedFuture(tree)));
            return tree;
        });
    }

    /** The fund with the shares of the group's sector, where most of them are at home; empty without a sector. */
    public Optional<SectorFunds.Fund> fund(SectorTree.Row row) {
        String currency = row.stocks().stream().collect(Collectors.groupingBy(StockFacts::currency, Collectors.counting())).entrySet().stream()
                .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
        return row.sector().flatMap(sector -> funds.find(sector, SectorFunds.Region.of(currency)));
    }

    /** The fund as the broker knows it, asked for once; empty when it does not know it or cannot be reached. */
    public CompletableFuture<Optional<Instrument>> instrument(SectorFunds.Fund fund) {
        Instrument before = found.get(fund.isin());
        if (before != null) return CompletableFuture.completedFuture(Optional.of(before));
        return CompletableFuture.supplyAsync(() -> {
            Optional<Instrument> now = finder.apply(fund.isin());
            now.ifPresent(instrument -> found.put(fund.isin(), instrument));
            return now;
        }, worker);
    }

    // ── Windows ─────────────────────────────────────────────────

    /** Brings the window of the sectors or the map on screen and shows this there. */
    public void open(PanelKind kind, Request wanted) {
        worker.execute(() -> {
            String id = opener.apply(kind);
            Consumer<Request> window = id == null ? null : windows.get(id);
            if (window != null) Platform.runLater(() -> window.accept(wanted));
        });
    }

    /** A window that can be told what to show; called on the FX thread. */
    Subscription follow(String panelId, Consumer<Request> window) {
        if (panelId == null) return () -> { };
        windows.put(panelId, window);
        return () -> windows.remove(panelId, window);
    }
}
