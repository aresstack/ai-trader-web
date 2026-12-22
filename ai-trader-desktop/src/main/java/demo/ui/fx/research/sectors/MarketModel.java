package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.sectors.MarketFocus;
import com.aresstack.aitrader.application.research.sectors.MarketUniverse;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.research.sectors.SectorBoards;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import javafx.application.Platform;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What sector comparison, market map and detail area show right now: the board of the focused
 * universe with hits and events. Lives on the FX thread; loading runs on the desk's worker.
 */
public final class MarketModel {
    /** One consistent set of data for all views. */
    public record Data(SectorBoards.View view, ScreenerHits hits, UpcomingEvents events, LocalDate today) {
        Optional<SectorBoard> board() {
            return view.current();
        }
    }

    private final MarketDesk desk;
    private final MarketFocus focus;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Subscription focusEvents;
    private Data data;
    private boolean loading;
    private boolean closed;
    private MarketUniverse loadedFor;
    private java.util.function.ToIntFunction<MarketUniverse> pending = universe -> 0;
    private java.util.function.Consumer<MarketUniverse> onLoaded = universe -> { };
    private int pendingBefore = Integer.MAX_VALUE;

    public MarketModel(MarketDesk desk, MarketFocus focus) {
        this.desk = desk;
        this.focus = focus;
        this.data = data(desk.boards().view(focus.state().universe()));
        focusEvents = focus.observe(state -> {
            if (!state.universe().equals(loadedFor)) {
                pendingBefore = Integer.MAX_VALUE;
                load();
            }
        });
    }

    MarketDesk desk() {
        return desk;
    }

    MarketFocus focus() {
        return focus;
    }

    Data data() {
        return data;
    }

    boolean loading() {
        return loading;
    }

    Subscription observe(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** How many members of a universe its source has not read yet; while that shrinks, loading continues by itself. */
    void pending(java.util.function.ToIntFunction<MarketUniverse> pending) {
        this.pending = pending;
    }

    /** Called on the FX thread after a universe was read with a current board. */
    void onLoaded(java.util.function.Consumer<MarketUniverse> listener) {
        this.onLoaded = listener;
    }

    /** Members of the focused universe still to be read; 0 when complete or unknown. */
    int pending() {
        try {
            return Math.max(0, pending.applyAsInt(focus.state().universe()));
        } catch (RuntimeException unknown) {
            return 0;
        }
    }

    /** Read the focused universe from its source; the views show the kept board meanwhile. */
    void load() {
        MarketUniverse universe = focus.state().universe();
        loadedFor = universe;
        loading = true;
        data = data(desk.boards().view(universe));
        changed();
        desk.worker().execute(() -> {
            SectorBoards.View view = desk.boards().refresh(universe);
            Data next = data(view);
            Platform.runLater(() -> {
                if (closed || !universe.equals(focus.state().universe())) return;
                loading = false;
                data = next;
                changed();
                if (view.state() == SectorBoards.State.CURRENT) {
                    try {
                        onLoaded.accept(universe);
                    } catch (RuntimeException ignored) {
                        // Completing master data is an extra; the board is shown without it.
                    }
                    int left = pending();
                    // Continue only while each load makes progress, so a stuck source is not asked forever.
                    if (left > 0 && left < pendingBefore) {
                        pendingBefore = left;
                        load();
                    } else {
                        pendingBefore = Integer.MAX_VALUE;
                    }
                } else {
                    pendingBefore = Integer.MAX_VALUE;
                }
            });
        });
    }

    /** Load once when a view first needs data. */
    void ensureLoaded() {
        if (loadedFor != null) return;
        MarketUniverse universe = focus.state().universe();
        List<MarketUniverse> filled = desk.liveUniverses();
        if (!desk.serves(universe) && !filled.isEmpty()) {
            // Open on a universe that fills by itself instead of on an empty one; the focus change loads it.
            focus.universe(filled.get(0));
            if (loadedFor != null) return;
        }
        load();
    }

    /** Read again after the source came back, e.g. after the broker login; nothing happens before the first view. */
    void reloadIfShown(Runnable beforeLoad) {
        if (loadedFor == null || loading || closed) return;
        beforeLoad.run();
        load();
    }

    private Data data(SectorBoards.View view) {
        SectorBoard board = view.board();
        return new Data(view, desk.hits(board), desk.events(board), LocalDate.now(desk.clock()));
    }

    private void changed() {
        for (Runnable listener : listeners) listener.run();
    }

    void close() {
        closed = true;
        focusEvents.close();
        listeners.clear();
    }
}
