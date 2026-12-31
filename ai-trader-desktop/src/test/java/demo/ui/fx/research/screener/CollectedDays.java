package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import demo.ui.fx.DemoDesk;

import java.nio.file.Path;

/** The daily prices the running program has collected on disk, for tests that depend on how far back they reach. */
public final class CollectedDays {
    private CollectedDays() {
    }

    /**
     * Leaves only the newest days of a security, as if the program had not come any further. How far it has come when a
     * test looks is a matter of luck: the first year is there soon after the login, the years before it a second later
     * or a minute, whoever asks for them first.
     *
     * @param desk signed out, so that nobody reads the other years again
     */
    public static void keepNewest(DemoDesk desk, Path home, HomeMarket market, String isin, int days) {
        // Waits for whoever is still reading this security; without a connection nobody begins to.
        desk.services().find(DailyHistory.class).orElseThrow().series(isin, isin, market, 1);
        DailyHistoryFiles files = new DailyHistoryFiles(home.resolve("research").resolve("history"));
        files.save(market.id(), files.load(market.id(), isin, days).orElseThrow());
    }
}
