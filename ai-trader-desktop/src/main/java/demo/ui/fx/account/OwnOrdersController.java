package demo.ui.fx.account;

import com.aresstack.aitrader.application.OwnOrderBook;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TradeActivityPort;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.List;
import java.util.Objects;

/**
 * Read-only own orders of the account chosen in the depot overview, for the orders panel. The
 * data comes from a UI-independent {@link OwnOrderFeed}; this controller only tells it which
 * account to follow (depot selection, connection state) and mirrors its states onto the FX
 * thread. The orders of a practice account need no connection. Nothing in here can create, change
 * or cancel an order. Used on the FX thread.
 */
public final class OwnOrdersController implements AutoCloseable {
    private final AccountOverviewController accounts;
    private final ConnectionController connection;
    private final OwnOrderFeed feed;
    private final ObservableList<BrokerOrder> orders = FXCollections.observableArrayList();
    private final ObservableList<BrokerOrder> readOnlyOrders = FXCollections.unmodifiableObservableList(orders);
    private final ReadOnlyObjectWrapper<List<OwnOrderBook.Change>> changes =
            new ReadOnlyObjectWrapper<List<OwnOrderBook.Change>>(List.of());
    private final ReadOnlyStringWrapper status = new ReadOnlyStringWrapper("Bitte mit dem Broker verbinden.");
    private final ReadOnlyObjectWrapper<OwnOrderFeed.Status> feedStatus =
            new ReadOnlyObjectWrapper<>(OwnOrderFeed.Status.DISCONNECTED);
    private final ChangeListener<AccountId> accountListener = (observable, oldValue, account) -> load(account);
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private final Subscription feedSubscription;
    /** The account whose states are shown; {@code null} while disconnected or without account. */
    private AccountId expected;
    /** Whether the orders can be read now: with a connection, or because they are kept by the program itself. */
    private boolean readable;
    private boolean closed;

    public OwnOrdersController(AccountDataPort provider, AccountOverviewController accounts,
                               ConnectionController connection) {
        this.accounts = accounts;
        this.connection = connection;
        this.feed = new OwnOrderFeed(provider);
        feedSubscription = feed.subscribe(state -> Platform.runLater(() -> apply(state)));
        accounts.selectedProperty().addListener(accountListener);
        connection.stateProperty().addListener(connectionListener);
        load(accounts.selectedProperty().get());
    }

    /** Orders of the selected account, newest change first. */
    public ObservableList<BrokerOrder> orders() { return readOnlyOrders; }

    /** The UI-independent source behind this panel, e.g. for agents. */
    public OwnOrderFeed feed() { return feed; }

    /**
     * These orders as the charts' trade activity, so chart markers and orders panel show the same
     * data from one broker stream. Values belong to the requested account only and say whether
     * they are current, outdated or unavailable.
     */
    public TradeActivityPort tradeActivity() {
        return feed.tradeActivity();
    }

    /** Changes of the latest live update against the previous one; empty after a fresh load. */
    public ReadOnlyObjectProperty<List<OwnOrderBook.Change>> changesProperty() { return changes.getReadOnlyProperty(); }

    public ReadOnlyStringProperty statusProperty() { return status.getReadOnlyProperty(); }

    /** Where the shown orders stand, e.g. whether live updates are interrupted. */
    public ReadOnlyObjectProperty<OwnOrderFeed.Status> feedStatusProperty() { return feedStatus.getReadOnlyProperty(); }

    /** Load the selected account's orders again from a fresh snapshot. */
    public void refresh() {
        load(accounts.selectedProperty().get());
    }

    private void connectionChanged(ConnectionController.State state) {
        // A practice account does not care about the connection.
        if (PracticeAccounts.isPractice(expected)) return;
        // The depot overview keeps the same account selected after a reconnect; reload anyway.
        if (state == ConnectionController.State.CONNECTED) refresh();
        else if (state == ConnectionController.State.DISCONNECTED) load(null);
    }

    private void load(AccountId account) {
        if (closed) return;
        // Clear at once, so no order of the previous account or connection stays visible.
        orders.clear();
        changes.set(List.of());
        readable = PracticeAccounts.isPractice(account) || connection.state() == ConnectionController.State.CONNECTED;
        expected = readable ? account : null;
        if (!readable) {
            feedStatus.set(OwnOrderFeed.Status.DISCONNECTED);
            status.set(text(OwnOrderFeed.Status.DISCONNECTED, 0, null));
            feed.disconnect();
            return;
        }
        feed.follow(account);
    }

    private void apply(OwnOrderFeed.State state) {
        if (closed || !Objects.equals(state.account(), expected)) return;
        if (readable == (state.status() == OwnOrderFeed.Status.DISCONNECTED)) return;
        orders.setAll(state.orders());
        changes.set(state.changes());
        feedStatus.set(state.status());
        status.set(text(state.status(), state.orders().size(), state.failure()));
    }

    static String text(OwnOrderFeed.Status state, int count, String failure) {
        return switch (state) {
            case DISCONNECTED -> "Bitte mit dem Broker verbinden.";
            case NO_ACCOUNT -> "Kein Konto ausgewählt.";
            case LOADING -> "Orders werden geladen …";
            case NOT_OFFERED -> "Orders werden von diesem Broker nicht angeboten.";
            case FAILED -> "Orders: " + (failure == null ? "Abruf fehlgeschlagen" : failure);
            case LIVE -> loadedText(count);
            case SNAPSHOT_ONLY -> loadedText(count) + " Stand beim Laden, keine Live-Aktualisierung.";
            case UPDATES_UNAVAILABLE -> "Orderaktualisierung nicht verfügbar; Stand beim Laden.";
            case INTERRUPTED -> "Orderaktualisierung unterbrochen; Stand der letzten Meldung.";
        };
    }

    private static String loadedText(int count) {
        return count == 0 ? "Keine Orders." : count + (count == 1 ? " Order." : " Orders.");
    }

    @Override public void close() {
        closed = true;
        accounts.selectedProperty().removeListener(accountListener);
        connection.stateProperty().removeListener(connectionListener);
        feedSubscription.close();
        feed.close();
    }
}
