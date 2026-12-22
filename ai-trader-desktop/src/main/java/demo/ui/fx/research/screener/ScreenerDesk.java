package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.finviz.screener.FinvizScreener;
import com.aresstack.aitrader.adapter.finviz.shared.FinvizHttp;
import com.aresstack.aitrader.application.research.screener.EarningsCalendarPort;
import com.aresstack.aitrader.application.research.screener.InMemoryScreenerStore;
import com.aresstack.aitrader.application.research.screener.Screeners;

import com.aresstack.aitrader.analysis.research.screener.LocalScreener;
import com.aresstack.aitrader.application.research.screener.ScreenerPort;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The screener services of the running application: stored profiles and runs, the Finviz access
 * and the broker's earnings dates. Installed once by the composition root; without a data
 * directory (design previews, tests) everything is kept in memory.
 */
public final class ScreenerDesk {
    private static ScreenerDesk instance;

    private final Screeners screeners;
    private final FinvizAccessSettings access;
    private final EarningsCalendarPort brokerEarnings;
    private final Clock clock;
    private final List<Consumer<LocalScreener.Progress>> progressListeners = new CopyOnWriteArrayList<>();
    private Executor computing;

    public ScreenerDesk(Screeners screeners, FinvizAccessSettings access, EarningsCalendarPort brokerEarnings, Clock clock) {
        this.screeners = screeners;
        this.access = access;
        this.brokerEarnings = brokerEarnings;
        this.clock = clock;
    }

    /** Services over the feature's data directory. */
    public static synchronized ScreenerDesk install(Path root, Clock clock) {
        return install(root, clock, null);
    }

    /**
     * @param local the screener the application computes itself; null when its data are not available
     */
    public static synchronized ScreenerDesk install(Path root, Clock clock, LocalScreener local) {
        FinvizAccessSettings access = new FinvizAccessSettings(root.resolve("finviz-access.json"));
        access.warmUp();
        List<ScreenerPort> ports = new ArrayList<>();
        ports.add(new FinvizScreener(access::get, FinvizHttp::get, clock));
        if (local != null) ports.add(local);
        ScreenerDesk desk = new ScreenerDesk(new Screeners(ports, new JsonScreenerStore(root), clock), access,
                EarningsCalendarPort.none("comdirect"), clock);
        if (local != null) local.onProgress(update -> desk.progressListeners.forEach(listener -> listener.accept(update)));
        instance = desk;
        return instance;
    }

    /** Replace the services, e.g. with synthetic data in tests. */
    public static synchronized void install(ScreenerDesk desk) {
        instance = desk;
    }

    public static synchronized ScreenerDesk get() {
        if (instance == null) {
            Clock clock = Clock.systemUTC();
            instance = new ScreenerDesk(new Screeners(new FinvizScreener(com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess::none),
                    new InMemoryScreenerStore(), clock), null, EarningsCalendarPort.none("comdirect"), clock);
        }
        return instance;
    }

    public Screeners screeners() {
        return screeners;
    }

    /** The stored Finviz access; null when the services run without a data directory. */
    public FinvizAccessSettings access() {
        return access;
    }

    public EarningsCalendarPort brokerEarnings() {
        return brokerEarnings;
    }

    public Clock clock() {
        return clock;
    }

    /** Be told how far a computed run is; called on the computing thread. Returns the way to stop listening. */
    public Runnable onProgress(Consumer<LocalScreener.Progress> listener) {
        progressListeners.add(listener);
        return () -> progressListeners.remove(listener);
    }

    /**
     * Runs computed screeners one after the other on a thread of their own: the first run reads
     * several hundred price histories and must not hold up the loading of everything else.
     */
    public synchronized Executor computing() {
        if (computing == null) {
            computing = Executors.newSingleThreadExecutor(task -> {
                Thread thread = new Thread(task, "screener-computing");
                thread.setDaemon(true);
                return thread;
            });
        }
        return computing;
    }

    /** Replace the thread for computed runs, e.g. with a direct executor in tests. */
    public synchronized void computing(Executor executor) {
        computing = executor;
    }
}
