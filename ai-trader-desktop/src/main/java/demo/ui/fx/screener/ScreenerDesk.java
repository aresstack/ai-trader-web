package demo.ui.fx.screener;

import com.aresstack.aitrader.adapter.finviz.FinvizScreener;
import com.aresstack.aitrader.application.port.EarningsCalendarPort;
import com.aresstack.aitrader.application.screener.InMemoryScreenerStore;
import com.aresstack.aitrader.application.screener.Screeners;

import java.nio.file.Path;
import java.time.Clock;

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

    public ScreenerDesk(Screeners screeners, FinvizAccessSettings access, EarningsCalendarPort brokerEarnings, Clock clock) {
        this.screeners = screeners;
        this.access = access;
        this.brokerEarnings = brokerEarnings;
        this.clock = clock;
    }

    /** Services over the data directory. */
    public static synchronized ScreenerDesk install(Path home) {
        Path root = home.resolve("screener");
        FinvizAccessSettings access = new FinvizAccessSettings(root.resolve("finviz-access.json"));
        Clock clock = Clock.systemUTC();
        instance = new ScreenerDesk(new Screeners(new FinvizScreener(access::get), new JsonScreenerStore(root), clock), access,
                EarningsCalendarPort.none("comdirect"), clock);
        return instance;
    }

    /** Replace the services, e.g. with synthetic data in tests. */
    public static synchronized void install(ScreenerDesk desk) {
        instance = desk;
    }

    public static synchronized ScreenerDesk get() {
        if (instance == null) {
            Clock clock = Clock.systemUTC();
            instance = new ScreenerDesk(new Screeners(new FinvizScreener(com.aresstack.aitrader.adapter.finviz.FinvizAccess::none),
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
}
