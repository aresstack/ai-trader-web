package demo.ui.fx;

import com.aresstack.aitrader.adapter.comdirect.ComdirectConnection;
import com.aresstack.aitrader.adapter.comdirect.informer.InformerCollector;
import com.aresstack.aitrader.adapter.comdirect.informer.InformerDerivativeFinder;
import com.aresstack.aitrader.adapter.comdirect.informer.InformerSecurityInfo;
import com.aresstack.aitrader.adapter.comdirect.informer.PlaywrightBrowserBridge;
import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.application.company.JoinedSecurityInfo;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.NewsArticlePort;
import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.TickHistoryPort;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.Watched;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.research.sources.SourceCatalog;

import java.nio.file.Path;

/**
 * Every outside source of the application in one bundle: the broker session with its data
 * ports and the information sources (indexes, company data, derivative finders). The
 * composition root builds the application on this bundle only, so the live sources and the
 * demo sources are interchangeable as a whole and no window can end up half on each.
 *
 * @param comdirect the broker connection of a normal start; null in the demo mode
 * @param demo      the demo broker; null in a normal start
 * @param resources what has to be closed at the end besides the session, may be null
 */
record AppSources(BrokerSessionPort session, AccountDataPort accounts, InstrumentSearchPort instruments, ListingPort listings,
                  HistoricalDataPort history, MarketDataPort quotes, NewsPort news, NewsArticlePort articles, TickHistoryPort ticks,
                  OrderCapabilitiesPort orderCapabilities, com.aresstack.aitrader.application.port.OrderCostPort orderCosts,
                  com.aresstack.aitrader.application.port.OrderTradingPort orderTrading, IndexCatalogPort indexCatalog, IndexMembersPort indexMembers,
                  SecurityInfoPort securityInfo, DerivativeFinderPort finders, ComdirectConnection comdirect, DemoBroker demo,
                  AutoCloseable resources) {

    boolean isDemo() {
        return demo != null;
    }

    /**
     * The broker session and the public Informer pages: the stock project's Python collectors in
     * GraalPy, Playwright as browser. Customer-only pages use the login's web session. Company data joins
     * those pages with what the companies reported to the SEC and with Finnhub's ratings. Everything the
     * program lives on tells the register of data sources whether it delivers.
     */
    static AppSources live(ComdirectConnection broker, Path informerHome) {
        InformerCollector informer = new InformerCollector(informerHome.resolve("python"), () -> new PlaywrightBrowserBridge(true));
        MarketIntel outside = MarketIntel.get();
        DataSources told = outside.sources();
        InformerSecurityInfo company = new InformerSecurityInfo(session -> new PlaywrightBrowserBridge(true, session), broker::webSession);
        SecurityInfoPort securityInfo = new JoinedSecurityInfo(
                Watched.pages(told, SourceCatalog.INFORMER.id(), SourceCatalog.CUSTOMER.id(), company),
                Watched.reports(told, SourceCatalog.SEC.id(), outside.companyReports()),
                Watched.ratings(told, SourceCatalog.FINNHUB.id(), outside.analystRatings()), java.time.Clock.systemUTC());
        String pages = SourceCatalog.INFORMER.id();
        InformerDerivativeFinder finder = new InformerDerivativeFinder(() -> new PlaywrightBrowserBridge(true));
        DerivativeFinderPort finders = Watched.finders(told, pages, finder);
        // One list of trades for the charts and for the quotes, which check their last trade against it.
        TickHistoryPort ticks = broker.tickHistoryPort();
        MarketDataPort quotes = new com.aresstack.aitrader.application.NewestTradeQuotes(
                Watched.quotes(told, SourceCatalog.COMDIRECT.id(), broker::isConnected, broker.marketDataPort()), ticks);
        return new AppSources(broker, broker.accountDataPort(), broker.instrumentSearchPort(), broker.listingPort(),
                Watched.courses(told, SourceCatalog.COMDIRECT.id(), broker::isConnected, broker.historicalDataPort()), quotes,
                Watched.headlines(told, SourceCatalog.COMDIRECT.id(), broker::isConnected, broker.newsPort()), broker.newsArticlePort(), ticks,
                broker.orderCapabilitiesPort(), broker.orderCostPort(), broker.orderTradingPort(), Watched.indexes(told, pages, informer),
                Watched.members(told, pages, informer), securityInfo, finders, broker, null, () -> {
                    finder.close();
                    company.close();
                    informer.close();
                });
    }

    /** Everything from the demo broker: invented data, no login, no network. */
    static AppSources demo(DemoBroker broker) {
        return new AppSources(broker, broker.accountDataPort(), broker.instrumentSearchPort(), broker.listingPort(),
                broker.historicalDataPort(), broker.marketDataPort(), broker.newsPort(), broker.newsArticlePort(), broker.tickHistoryPort(),
                broker.orderCapabilitiesPort(), broker.orderCostPort(), broker.orderTradingPort(), broker.indexCatalogPort(), broker.indexMembersPort(), broker.securityInfoPort(),
                broker.derivativeFinderPort(), null, broker, broker::shutdown);
    }
}
