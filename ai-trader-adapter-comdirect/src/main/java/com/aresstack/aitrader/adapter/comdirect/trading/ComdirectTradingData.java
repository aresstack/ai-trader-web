package com.aresstack.aitrader.adapter.comdirect.trading;

import com.aresstack.aitrader.adapter.comdirect.ComdirectConnection;
import com.aresstack.aitrader.adapter.comdirect.informer.InformerProductSheets;
import com.aresstack.aitrader.adapter.comdirect.informer.PlaywrightBrowserBridge;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.sources.RequestReport;
import com.aresstack.aitrader.application.trading.data.AccountReading;
import com.aresstack.aitrader.application.trading.data.DataSources;
import com.aresstack.aitrader.application.trading.data.FeedTradingData;
import com.aresstack.aitrader.application.trading.data.FxSource;
import com.aresstack.aitrader.application.trading.data.QuotedFxRates;
import com.aresstack.aitrader.application.trading.data.SheetUnderlyings;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.trading.DataQuality;

import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Entry point of the live data supply (Web-ProTrader session and Informer) for the composition
 * root. The signature is fixed. It reuses the given connection, order feed and Informer readers
 * and opens no second login: quotes, history, instruments and positions come from the ports of
 * the one connection, orders from the one own-orders feed, product pages from the public
 * Informer. Read only; no path from here reaches an order function.
 */
public final class ComdirectTradingData {
    public static final String SOURCE = "comdirect Web-ProTrader";
    private ComdirectTradingData() {
    }

    /**
     * @param selectedAccount the account chosen in the application; {@code null} from it when none is
     * @param ownOrders       the one own-orders feed the orders panel and the chart read as well
     */
    public static TradingData create(TradingEnvironment environment, ComdirectConnection connection,
                                     Supplier<AccountId> selectedAccount, OwnOrderFeed ownOrders,
                                     SecurityInfoPort securityInfo, DerivativeFinderPort finders) {
        return create(environment, connection, selectedAccount, ownOrders, securityInfo, finders, pairs -> pairs, RequestReport.none());
    }

    /**
     * The same with exchange rates completed from another source.
     *
     * @param exchangeRates takes the currency pairs this access quotes and gives back what the desk reads
     * @param sheetReport   hears how reading the master data of a warrant or certificate went
     */
    public static TradingData create(TradingEnvironment environment, ComdirectConnection connection,
                                     Supplier<AccountId> selectedAccount, OwnOrderFeed ownOrders,
                                     SecurityInfoPort securityInfo, DerivativeFinderPort finders, UnaryOperator<FxSource> exchangeRates,
                                     RequestReport sheetReport) {
        InstrumentSearchPort search = connection.instrumentSearchPort();
        ListingPort listings = connection.listingPort();
        AccountReading account = new AccountReading(selectedAccount, connection.accountDataPort(), ownOrders,
                environment.clock(), environment.worker());
        InformerProductSheets sheets = new InformerProductSheets(() -> new PlaywrightBrowserBridge(true), environment.clock(), sheetReport);
        FeedTradingData[] self = new FeedTradingData[1];
        DataSources sources = new DataSources(SOURCE, search, listings, connection.marketDataPort(), connection.historicalDataPort(),
                account, connection.orderCostPort(), connection.orderCapabilitiesPort(), sheets::read,
                new SheetUnderlyings(search, SOURCE),
                exchangeRates.apply(new QuotedFxRates(search, listings, listing -> self[0].quote(listing), SOURCE, DataQuality.LIVE)),
                VenueCalendars::of, connection::isConnected, () -> ComdirectDataPaths.all(securityInfo.authenticated()), null, null);
        self[0] = new FeedTradingData(environment, sources);
        return self[0];
    }
}
