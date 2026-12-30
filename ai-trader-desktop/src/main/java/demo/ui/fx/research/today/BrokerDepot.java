package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.cards.DepotSource;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.BrokerOrder;
import demo.ui.fx.account.AccountDisplay;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.account.OwnOrdersController;
import javafx.beans.InvalidationListener;

import java.util.List;
import java.util.Optional;

/**
 * The user's depot at the broker as the start page reads it. The controllers of the depot window live on the JavaFX
 * thread, the cards read on others, so what they hold is copied whenever it changes.
 */
final class BrokerDepot implements DepotSource, AutoCloseable {
    private final AccountOverviewController accounts;
    private final OwnOrdersController orders;
    private final InvalidationListener listener = changed -> copy();
    private volatile Depot depot;

    /** Made and closed on the JavaFX thread. */
    BrokerDepot(AccountOverviewController accounts, OwnOrdersController orders) {
        this.accounts = accounts;
        this.orders = orders;
        accounts.portfolioProperty().addListener(listener);
        accounts.selectedProperty().addListener(listener);
        accounts.accounts().addListener(listener);
        if (orders != null) orders.orders().addListener(listener);
        copy();
    }

    @Override public Optional<Depot> read() {
        return Optional.ofNullable(depot);
    }

    private void copy() {
        AccountPortfolio portfolio = accounts.portfolioProperty().get();
        if (portfolio == null) {
            depot = null;
            return;
        }
        String currency = portfolio.currency() == null || portfolio.currency().isBlank() ? "EUR" : portfolio.currency();
        // With one depot its number says nothing; with several it says which one this is.
        String name = accounts.accounts().size() > 1 ? "Depot " + AccountDisplay.identifier(accounts.selectedProperty().get()) : "Depotwert";
        List<BrokerOrder> own = orders == null ? List.of() : List.copyOf(orders.orders());
        depot = new Depot(name, currency, portfolio.netValue(), portfolio.positions(), own, List.of());
    }

    @Override public void close() {
        accounts.portfolioProperty().removeListener(listener);
        accounts.selectedProperty().removeListener(listener);
        accounts.accounts().removeListener(listener);
        if (orders != null) orders.orders().removeListener(listener);
    }
}
