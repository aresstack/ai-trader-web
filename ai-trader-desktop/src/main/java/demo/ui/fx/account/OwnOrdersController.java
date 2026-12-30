package demo.ui.fx.account;

import com.aresstack.aitrader.application.OwnOrderBook;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.chart.TradeActivity;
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
import java.util.function.Consumer;

/**
 * Read-only own orders of the account chosen in the depot overview, for the orders panel. The
 * data comes from UI-independent {@link OwnOrderFeed}s; this controller only tells them which
 * account to follow (depot selection, connection state) and mirrors their states onto the FX
 * thread. Nothing in here can create, change or cancel an order. Used on the FX thread.
 *
 * <p>The bank and the practice accounts have a feed each. The bank's follows the depot of the
 * bank also while the user looks at a practice account, so plans and monitoring keep their
 * orders, and no practice order ever passes through it.
 */
public final class OwnOrdersController implements AutoCloseable {
    private final AccountOverviewController accounts;
    private final ConnectionController connection;
    private final OwnOrderFeed bank;
    private final OwnOrderFeed practice;
    private final ObservableList<BrokerOrder> orders = FXCollections.observableArrayList();
    private final ObservableList<BrokerOrder> readOnlyOrders = FXCollections.unmodifiableObservableList(orders);
    private final ReadOnlyObjectWrapper<List<OwnOrderBook.Change>> changes =
            new ReadOnlyObjectWrapper<List<OwnOrderBook.Change>>(List.of());
    private final ReadOnlyStringWrapper status = new ReadOnlyStringWrapper("Bitte mit dem Broker verbinden.");
    private final ReadOnlyObjectWrapper<OwnOrderFeed.Status> feedStatus =
            new ReadOnlyObjectWrapper<>(OwnOrderFeed.Status.DISCONNECTED);
    private final ChangeListener<AccountId> accountListener = (observable, oldValue, account) -> chosen();
    private final ChangeListener<AccountId> bankListener = (observable, oldValue, account) -> followBank();
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private final Subscription bankStates;
    private final Subscription practiceStates;
    /** The feed of the account on screen. */
    private OwnOrderFeed shown;
    /** The account whose states are shown; {@code null} while disconnected or without account. */
    private AccountId expected;
    /** Whether the orders can be read now: with a connection, or because they are kept by the program itself. */
    private boolean readable;
    private boolean closed;

    public OwnOrdersController(AccountDataPort provider, AccountOverviewController accounts,
                               ConnectionController connection) {
        this.accounts = accounts;
        this.connection = connection;
        bank = new OwnOrderFeed(provider);
        practice = new OwnOrderFeed(provider);
        bankStates = bank.subscribe(state -> Platform.runLater(() -> apply(bank, state)));
        practiceStates = practice.subscribe(state -> Platform.runLater(() -> apply(practice, state)));
        accounts.selectedProperty().addListener(accountListener);
        accounts.bankAccountProperty().addListener(bankListener);
        connection.stateProperty().addListener(connectionListener);
        followBank();
        chosen();
    }

    /** Orders of the selected account, newest change first. */
    public ObservableList<BrokerOrder> orders() { return readOnlyOrders; }

    /**
     * The orders of the depot of the bank, independent of any window, e.g. for plans and monitoring. The
     * orders of a practice account never pass through here.
     */
    public OwnOrderFeed feed() { return bank; }

    /**
     * These orders as the charts' trade activity, so chart markers and orders panel show the same
     * data from one broker stream. Values belong to the requested account only and say whether
     * they are current, outdated or unavailable.
     */
    public TradeActivityPort tradeActivity() {
        TradeActivityPort banks = bank.tradeActivity();
        TradeActivityPort practices = practice.tradeActivity();
        return new TradeActivityPort() {
            @Override public TradeActivity activity(AccountId account) {
                return (PracticeAccounts.isPractice(account) ? practices : banks).activity(account);
            }

            @Override public Subscription subscribe(AccountId account, Consumer<TradeActivity> onValue, Consumer<Throwable> onError) {
                return (PracticeAccounts.isPractice(account) ? practices : banks).subscribe(account, onValue, onError);
            }
        };
    }

    /** Changes of the latest live update against the previous one; empty after a fresh load. */
    public ReadOnlyObjectProperty<List<OwnOrderBook.Change>> changesProperty() { return changes.getReadOnlyProperty(); }

    public ReadOnlyStringProperty statusProperty() { return status.getReadOnlyProperty(); }

    /** Where the shown orders stand, e.g. whether live updates are interrupted. */
    public ReadOnlyObjectProperty<OwnOrderFeed.Status> feedStatusProperty() { return feedStatus.getReadOnlyProperty(); }

    /** Load the selected account's orders again from a fresh snapshot. */
    public void refresh() {
        if (accounts.practising()) chosen(); else followBank();
    }

    private void connectionChanged(ConnectionController.State state) {
        // The depot overview keeps the same account selected after a reconnect; reload anyway.
        if (state == ConnectionController.State.CONNECTED || state == ConnectionController.State.DISCONNECTED) followBank();
    }

    private void followBank() {
        if (closed) return;
        if (connection.state() == ConnectionController.State.CONNECTED) bank.follow(accounts.bankAccountProperty().get());
        else bank.disconnect();
        if (!accounts.practising()) show(bank, true);
    }

    private void chosen() {
        if (closed) return;
        AccountId account = accounts.selectedProperty().get();
        if (PracticeAccounts.isPractice(account)) {
            practice.follow(account);
            show(practice, true);
        } else {
            practice.disconnect();
            show(bank, false);
        }
    }

    /** @param loading whether the feed was just asked to load, so what it holds now is of the past */
    private void show(OwnOrderFeed feed, boolean loading) {
        // Clear at once, so no order of the previous account or connection stays visible.
        orders.clear();
        changes.set(List.of());
        shown = feed;
        readable = feed == practice || connection.state() == ConnectionController.State.CONNECTED;
        expected = readable ? accounts.selectedProperty().get() : null;
        if (!readable) {
            feedStatus.set(OwnOrderFeed.Status.DISCONNECTED);
            status.set(text(OwnOrderFeed.Status.DISCONNECTED, 0, null));
        } else if (!loading) {
            // The bank's orders were followed all along; they are there without another load.
            apply(feed, feed.state());
        }
    }

    private void apply(OwnOrderFeed source, OwnOrderFeed.State state) {
        if (closed || source != shown || !Objects.equals(state.account(), expected)) return;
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
        accounts.bankAccountProperty().removeListener(bankListener);
        connection.stateProperty().removeListener(connectionListener);
        bankStates.close();
        practiceStates.close();
        bank.close();
        practice.close();
    }
}
