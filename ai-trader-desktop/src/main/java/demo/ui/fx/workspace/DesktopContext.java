package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.livetrading.LiveTrading;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;

import java.util.concurrent.Executor;

/** Services shared by all perspectives; created once by the composition root. */
public record DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles,
                             Watchlists watchlists, AccountOverviewController accountOverview,
                             ConnectionController connection, ListingPreference listingPreference,
                             Executor worker, IndexDirectory indices, LiveTrading liveTrading) {
    public DesktopContext {
        liveTrading = liveTrading == null ? LiveTrading.unavailable() : liveTrading;
    }

    /** Without LiveTrading: the order ticket then reports that no quote requests are available. */
    public DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles, Watchlists watchlists,
                          AccountOverviewController accountOverview, ConnectionController connection,
                          ListingPreference listingPreference, Executor worker, IndexDirectory indices) {
        this(overview, news, articles, watchlists, accountOverview, connection, listingPreference, worker, indices, null);
    }

    /** Without the Informer collection, e.g. in tests; the index browser then shows a hint. */
    public DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles, Watchlists watchlists,
                          AccountOverviewController accountOverview, ConnectionController connection,
                          ListingPreference listingPreference, Executor worker) {
        this(overview, news, articles, watchlists, accountOverview, connection, listingPreference, worker, null, null);
    }
}
