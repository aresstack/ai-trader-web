package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.DerivativeFinder;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.livetrading.LiveTrading;
import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.application.profiles.IndicatorProfiles;
import com.aresstack.aitrader.application.timesales.TimeAndSales;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.account.OwnOrdersController;
import demo.ui.fx.account.TradeActivityController;
import demo.ui.fx.connection.ConnectionController;

import java.util.concurrent.Executor;

/** Services shared by all perspectives; created once by the composition root. */
public record DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles,
                             Watchlists watchlists, AccountOverviewController accountOverview,
                             ConnectionController connection, ListingPreference listingPreference,
                             Executor worker, IndexDirectory indices, OrderCapabilitiesPort orderCapabilities,
                             LiveTrading liveTrading, OwnOrdersController orders,
                             TradeActivityController trades,
                             IndicatorProfiles indicatorProfiles,
                             TimeAndSales timeAndSales,
                             SecurityInformation securityInfo,
                             DerivativeFinder derivatives,
                             TradingDesk trading,
                             com.aresstack.aitrader.application.research.ResearchServices research) {
    public DesktopContext {
        trading = trading == null ? TradingDesk.unavailable() : trading;
        research = research == null ? new com.aresstack.aitrader.application.research.ResearchServices() : research;
        if (orderCapabilities == null) {
            orderCapabilities = OrderCapabilitiesPort.unknown("Keine Quelle für Ordermöglichkeiten angebunden.");
        }
        liveTrading = liveTrading == null ? LiveTrading.unavailable() : liveTrading;
    }

    /** Without the research features, e.g. in tests; their windows then show a hint. */
    public DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles, Watchlists watchlists,
                          AccountOverviewController accountOverview, ConnectionController connection,
                          ListingPreference listingPreference, Executor worker, IndexDirectory indices,
                          OrderCapabilitiesPort orderCapabilities, LiveTrading liveTrading, OwnOrdersController orders,
                          TradeActivityController trades, IndicatorProfiles indicatorProfiles, TimeAndSales timeAndSales,
                          SecurityInformation securityInfo, DerivativeFinder derivatives, TradingDesk trading) {
        this(overview, news, articles, watchlists, accountOverview, connection, listingPreference, worker, indices,
                orderCapabilities, liveTrading, orders, trades, indicatorProfiles, timeAndSales, securityInfo, derivatives,
                trading, null);
    }

    /** Without the trading system, e.g. in tests of other features; its panels then show a hint. */
    public DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles, Watchlists watchlists,
                          AccountOverviewController accountOverview, ConnectionController connection,
                          ListingPreference listingPreference, Executor worker, IndexDirectory indices,
                          OrderCapabilitiesPort orderCapabilities, LiveTrading liveTrading, OwnOrdersController orders,
                          TradeActivityController trades, IndicatorProfiles indicatorProfiles, TimeAndSales timeAndSales,
                          SecurityInformation securityInfo, DerivativeFinder derivatives) {
        this(overview, news, articles, watchlists, accountOverview, connection, listingPreference, worker, indices,
                orderCapabilities, liveTrading, orders, trades, indicatorProfiles, timeAndSales, securityInfo, derivatives, (TradingDesk) null);
    }

    /** Without the security information and the derivative finders; the Informer panels then show a hint. */
    public DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles, Watchlists watchlists,
                          AccountOverviewController accountOverview, ConnectionController connection,
                          ListingPreference listingPreference, Executor worker, IndexDirectory indices,
                          OrderCapabilitiesPort orderCapabilities, LiveTrading liveTrading, OwnOrdersController orders,
                          TradeActivityController trades, IndicatorProfiles indicatorProfiles, TimeAndSales timeAndSales) {
        this(overview, news, articles, watchlists, accountOverview, connection, listingPreference, worker, indices,
                orderCapabilities, liveTrading, orders, trades, indicatorProfiles, timeAndSales, null, null, (TradingDesk) null);
    }

    /**
     * Without venue order capabilities, LiveTrading, own orders and trade activity, e.g. in tests; the
     * order ticket then reports them as unavailable, the orders panel shows a hint and charts
     * draw no trading activity.
     */
    public DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles, Watchlists watchlists,
                          AccountOverviewController accountOverview, ConnectionController connection,
                          ListingPreference listingPreference, Executor worker, IndexDirectory indices) {
        this(overview, news, articles, watchlists, accountOverview, connection, listingPreference, worker, indices,
                null, null, null, null, null, null, null, null, (TradingDesk) null);
    }

    /** With the Informer services but without the trading services, e.g. in UI tests. */
    public DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles, Watchlists watchlists,
                          AccountOverviewController accountOverview, ConnectionController connection,
                          ListingPreference listingPreference, Executor worker, IndexDirectory indices,
                          SecurityInformation securityInfo, DerivativeFinder derivatives) {
        this(overview, news, articles, watchlists, accountOverview, connection, listingPreference, worker, indices,
                null, null, null, null, null, null, securityInfo, derivatives, (TradingDesk) null);
    }

    /** Without the Informer collection, e.g. in tests; the index browser then shows a hint. */
    public DesktopContext(MarketOverview overview, LiveNews news, ReadNewsArticle articles, Watchlists watchlists,
                          AccountOverviewController accountOverview, ConnectionController connection,
                          ListingPreference listingPreference, Executor worker) {
        this(overview, news, articles, watchlists, accountOverview, connection, listingPreference, worker, null,
                null, null, null, null, null, null, null, null, (TradingDesk) null);
    }
}
