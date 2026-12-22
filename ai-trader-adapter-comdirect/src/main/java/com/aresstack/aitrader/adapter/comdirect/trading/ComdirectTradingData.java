package com.aresstack.aitrader.adapter.comdirect.trading;

import com.aresstack.aitrader.adapter.comdirect.ComdirectConnection;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.trading.TradingMode;

import java.util.function.Supplier;

/**
 * Entry point of the live data supply (Web-ProTrader session and Informer) for the composition
 * root. The signature is fixed; the data package replaces the body with its implementation. It
 * reuses the given connection, order feed and Informer readers and opens no second login.
 */
public final class ComdirectTradingData {
    private ComdirectTradingData() {
    }

    /**
     * @param selectedAccount the account chosen in the application; {@code null} from it when none is
     * @param ownOrders       the one own-orders feed the orders panel and the chart read as well
     */
    public static TradingData create(TradingEnvironment environment, ComdirectConnection connection,
                                     Supplier<AccountId> selectedAccount, OwnOrderFeed ownOrders,
                                     SecurityInfoPort securityInfo, DerivativeFinderPort finders) {
        return TradingData.unavailable(TradingMode.LIVE, "Live-Datenversorgung noch nicht angebunden.");
    }
}
