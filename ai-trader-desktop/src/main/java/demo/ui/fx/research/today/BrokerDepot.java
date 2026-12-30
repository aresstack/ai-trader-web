package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.today.cards.DepotSource;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.account.OwnOrdersController;
import javafx.beans.InvalidationListener;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The user's depot at the broker as the start page reads it, never a practice account. While one of the broker's depots
 * is chosen, it is what the depot window shows. While the user looks at a practice account, the trading system still
 * follows the depot of the broker, and the page reads it there.
 *
 * <p>The controllers of the depot window live on the JavaFX thread, the cards read on others, so what they hold is
 * copied whenever it changes.
 */
final class BrokerDepot implements DepotSource, AutoCloseable {
    /**
     * What the depot window shows.
     *
     * @param bank      the depot of the broker that is meant; null without one
     * @param name      how the page calls it
     * @param owner     whose portfolio it is; the window changes its depot a moment before the new portfolio is there
     * @param portfolio null while it is loading
     */
    private record Window(AccountId bank, String name, AccountId owner, AccountPortfolio portfolio, List<BrokerOrder> orders) {
    }

    private final AccountOverviewController accounts;
    private final OwnOrdersController orders;
    private final TradingData trading;
    private final InvalidationListener listener = changed -> copy();
    private final InvalidationListener arrived = changed -> {
        owner = selected();
        copy();
    };
    private AccountId owner;
    private volatile Window window;

    /**
     * Made and closed on the JavaFX thread.
     *
     * @param trading follows the broker's depot at all times
     */
    BrokerDepot(AccountOverviewController accounts, OwnOrdersController orders, TradingData trading) {
        this.accounts = accounts;
        this.orders = orders;
        this.trading = trading;
        accounts.portfolioProperty().addListener(arrived);
        accounts.selectedProperty().addListener(listener);
        accounts.bankAccountProperty().addListener(listener);
        accounts.accounts().addListener(listener);
        if (orders != null) orders.orders().addListener(listener);
        owner = selected();
        copy();
    }

    private AccountId selected() {
        return accounts.selectedProperty().get();
    }

    @Override public Optional<Depot> read() {
        Window shown = window;
        if (shown.bank() == null) return Optional.empty();
        if (shown.bank().equals(shown.owner()) && shown.portfolio() != null) {
            AccountPortfolio portfolio = shown.portfolio();
            String currency = portfolio.currency() == null || portfolio.currency().isBlank() ? "EUR" : portfolio.currency();
            return Optional.of(new Depot(shown.name(), currency, portfolio.netValue(), portfolio.positions(), shown.orders(), List.of(), null));
        }
        if (!PracticeAccounts.isPractice(shown.owner())) return Optional.empty();
        AccountState state = trading.account();
        if (!shown.bank().equals(state.account()) || !state.positionsKnown()) return Optional.empty();
        List<AccountPosition> held = state.positions();
        BigDecimal value = held.stream().anyMatch(position -> position.netValue() == null) ? null
                : held.stream().map(AccountPosition::netValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        OwnOrderFeed.State own = orders == null ? null : orders.feed().state();
        return Optional.of(new Depot(shown.name(), "EUR", value, held,
                own != null && Objects.equals(own.account(), shown.bank()) ? own.orders() : List.of(), List.of(), null));
    }

    private void copy() {
        AccountId bank = accounts.bankAccountProperty().get();
        AccountPortfolio portfolio = accounts.portfolioProperty().get();
        // The list is read in any case: a listener hears of the next change only then.
        List<AccountId> all = accounts.accounts().stream().filter(account -> !PracticeAccounts.isPractice(account)).toList();
        List<BrokerOrder> own = orders == null ? List.of() : List.copyOf(orders.orders());
        boolean chosen = bank != null && bank.equals(selected());
        window = new Window(bank, all.size() > 1 && bank != null ? "Depot " + ending(bank.value()) : "Depotwert", owner, portfolio, chosen ? own : List.of());
    }

    /** Several depots are told apart by the last digits; the whole number has no place on a page that is stored and read out. */
    private static String ending(String number) {
        return number.length() > 5 ? "…" + number.substring(number.length() - 3) : number;
    }

    @Override public void close() {
        accounts.portfolioProperty().removeListener(arrived);
        accounts.selectedProperty().removeListener(listener);
        accounts.bankAccountProperty().removeListener(listener);
        accounts.accounts().removeListener(listener);
        if (orders != null) orders.orders().removeListener(listener);
    }
}
