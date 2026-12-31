package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.screener.StockDesk;

/**
 * Entry point of the index list of the market overview. Installed after the shared state of whole markets, whose stored days it
 * shows; the window, the tools of the advisors and the search in the title bar read one state, that of the {@link IndexDesk}.
 */
public final class IndexesFeature {
    private IndexesFeature() {
    }

    public static void install(ResearchSetup setup) {
        ResearchServices services = setup.services();
        IndexDesk desk = IndexDesk.create(setup.context(), services.find(IndexUniverses.class).orElse(null), services.find(StockDesk.class).orElse(null), setup.environment().clock());
        services.provide(IndexDesk.class, desk);
        // Whoever opens the list for the first time should find prices in it.
        services.find(HistoryKeeper.class).ifPresent(keeper -> setup.environment().worker().execute(() -> {
            desk.read();
            keeper.want("indexes", IndexDesk.ALL, HistoryKeeper.FIRST_SESSIONS);
        }));
    }
}
