package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.livetrading.LiveTrading;
import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.account.OwnOrdersController;
import demo.ui.fx.connection.ConnectionController;

import java.util.concurrent.Executor;

/** Services shared by all perspectives; created once by the composition root. */
public record DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles,
                             Watchlists watchlists, AccountOverviewController accountOverview,
                             ConnectionController connection, ListingPreference listingPreference,
                             Executor worker, IndexDirectory indices, OrderCapabilitiesPort orderCapabilities,
                             LiveTrading liveTrading, OwnOrdersController orders) {
    public DesktopContext {
        if (orderCapabilities == null) {
            orderCapabilities = OrderCapabilitiesPort.unknown("Keine Quelle für Ordermöglichkeiten angebunden.");
        }
        liveTrading = liveTrading == null ? LiveTrading.unavailable() : liveTrading;
    }

    /**
     * Without venue order capabilities, LiveTrading and own orders, e.g. in tests; the order ticket
     * then reports them as unavailable and the orders panel shows a hint.
     */
    public DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles, Watchlists watchlists,
                          AccountOverviewController accountOverview, ConnectionController connection,
                          ListingPreference listingPreference, Executor worker, IndexDirectory indices) {
        this(overview, news, articles, watchlists, accountOverview, connection, listingPreference, worker, indices, null, null, null);
    }

    /** Without the Informer collection, e.g. in tests; the index browser then shows a hint. */
    public DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles, Watchlists watchlists,
                          AccountOverviewController accountOverview, ConnectionController connection,
                          ListingPreference listingPreference, Executor worker) {
        this(overview, news, articles, watchlists, accountOverview, connection, listingPreference, worker, null, null, null, null);
    }
}
