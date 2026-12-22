package com.aresstack.aitrader.adapter.comdirect.trading;

import com.aresstack.aitrader.adapter.comdirect.ComdirectConnection;
import com.aresstack.aitrader.adapter.comdirect.informer.InformerProductSheets;
import com.aresstack.aitrader.adapter.comdirect.informer.PlaywrightBrowserBridge;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.trading.data.AccountReading;
import com.aresstack.aitrader.application.trading.data.DataSources;
import com.aresstack.aitrader.application.trading.data.FeedTradingData;
import com.aresstack.aitrader.application.trading.data.QuotedFxRates;
import com.aresstack.aitrader.application.trading.data.SheetUnderlyings;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.trading.DataQuality;

import java.util.function.Supplier;

/**
 * Entry point of the live data supply (Web-ProTrader session and Informer) for the composition
 * root. The signature is fixed. It reuses the given connection, order feed and Informer readers
 * and opens no second login: quotes, history, instruments and positions come from the ports of
 * the one connection, orders from the one own-orders feed, product pages from the public
 * Informer. Read only; no path from here reaches an order function.
 */
public final class ComdirectTradingData {
    public static final String SOURCE = "comdirect Web-ProTrader";
    static final String COSTS_UNCONFIRMED = "Kostenauskunft des Brokers noch nicht verfügbar: der Datenvertrag des Dienstes „costs“ "
            + "ist nicht bestätigt, deshalb wird nichts gesendet.";

    private ComdirectTradingData() {
    }

    /**
     * @param selectedAccount the account chosen in the application; {@code null} from it when none is
     * @param ownOrders       the one own-orders feed the orders panel and the chart read as well
     */
    public static TradingData create(TradingEnvironment environment, ComdirectConnection connection,
                                     Supplier<AccountId> selectedAccount, OwnOrderFeed ownOrders,
                                     SecurityInfoPort securityInfo, DerivativeFinderPort finders) {
        InstrumentSearchPort search = connection.instrumentSearchPort();
        ListingPort listings = connection.listingPort();
        AccountReading account = new AccountReading(selectedAccount, connection.accountDataPort(), ownOrders,
                environment.clock(), environment.worker());
        InformerProductSheets sheets = new InformerProductSheets(() -> new PlaywrightBrowserBridge(true), environment.clock());
        FeedTradingData[] self = new FeedTradingData[1];
        DataSources sources = new DataSources(SOURCE, search, listings, connection.marketDataPort(), connection.historicalDataPort(),
                account, OrderCostPort.unavailable(COSTS_UNCONFIRMED), connection.orderCapabilitiesPort(), sheets::read,
                new SheetUnderlyings(search, SOURCE),
                new QuotedFxRates(search, listings, listing -> self[0].quote(listing), SOURCE, DataQuality.LIVE),
                VenueCalendars::of, connection::isConnected, () -> ComdirectDataPaths.all(securityInfo.authenticated()), null, null);
        self[0] = new FeedTradingData(environment, sources);
        return self[0];
    }
}
