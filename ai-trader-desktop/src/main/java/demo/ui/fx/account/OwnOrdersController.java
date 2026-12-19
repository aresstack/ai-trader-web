package demo.ui.fx.account;

import com.aresstack.aitrader.application.OwnOrderBook;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Read-only own orders of the account chosen in the depot overview. Loads a snapshot, then
 * follows the broker's live updates; every update replaces the whole list, and a reconnect or an
 * account switch starts from an empty list, so no order of an earlier state survives. Nothing in
 * here can create, change or cancel an order. Used on the FX thread.
 */
public final class OwnOrdersController implements AutoCloseable {
    private final AccountDataPort provider;
    private final AccountOverviewController accounts;
    private final ConnectionController connection;
    private final OwnOrderBook book = new OwnOrderBook();
    private final ObservableList<BrokerOrder> orders = FXCollections.observableArrayList();
    private final ObservableList<BrokerOrder> readOnlyOrders = FXCollections.unmodifiableObservableList(orders);
    private final ReadOnlyObjectWrapper<List<OwnOrderBook.Change>> changes =
            new ReadOnlyObjectWrapper<List<OwnOrderBook.Change>>(List.of());
    private final ReadOnlyStringWrapper status = new ReadOnlyStringWrapper("Bitte mit dem Broker verbinden.");
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "own-orders");
        thread.setDaemon(true);
        return thread;
    });
    private final ChangeListener<AccountId> accountListener = (observable, oldValue, account) -> load(account);
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private Subscription stream;
    private long version;
    private boolean closed;

    public OwnOrdersController(AccountDataPort provider, AccountOverviewController accounts,
                               ConnectionController connection) {
        this.provider = provider;
        this.accounts = accounts;
        this.connection = connection;
        accounts.selectedProperty().addListener(accountListener);
        connection.stateProperty().addListener(connectionListener);
        load(accounts.selectedProperty().get());
    }

    /** Orders of the selected account, newest change first. */
    public ObservableList<BrokerOrder> orders() { return readOnlyOrders; }

    /**
     * These orders as the charts' trade activity, so chart markers and orders panel show the same
     * data from one broker stream. Both follow the depot's selected account; the subscription
     * delivers the current orders at once and every later change.
     */
    public com.aresstack.aitrader.application.port.TradeActivityPort tradeActivity() {
        return new com.aresstack.aitrader.application.port.TradeActivityPort() {
            @Override public com.aresstack.aitrader.application.chart.TradeActivity activity(AccountId account) {
                return com.aresstack.aitrader.application.chart.TradeActivity.EMPTY;
            }

            @Override public Subscription subscribe(AccountId account,
                                                    java.util.function.Consumer<com.aresstack.aitrader.application.chart.TradeActivity> onValue,
                                                    java.util.function.Consumer<Throwable> onError) {
                javafx.collections.ListChangeListener<BrokerOrder> listener = change ->
                        onValue.accept(com.aresstack.aitrader.application.chart.BrokerOrderActivity.of(List.copyOf(orders)));
                Platform.runLater(() -> {
                    orders.addListener(listener);
                    onValue.accept(com.aresstack.aitrader.application.chart.BrokerOrderActivity.of(List.copyOf(orders)));
                });
                return () -> Platform.runLater(() -> orders.removeListener(listener));
            }
        };
    }

    /** Changes of the latest live update against the previous one; empty after a fresh load. */
    public ReadOnlyObjectProperty<List<OwnOrderBook.Change>> changesProperty() { return changes.getReadOnlyProperty(); }

    public ReadOnlyStringProperty statusProperty() { return status.getReadOnlyProperty(); }

    /** Load the selected account's orders again from a fresh snapshot. */
    public void refresh() {
        load(accounts.selectedProperty().get());
    }

    private void connectionChanged(ConnectionController.State state) {
        // The depot overview keeps the same account selected after a reconnect; reload anyway.
        if (state == ConnectionController.State.CONNECTED) refresh();
        else if (state == ConnectionController.State.DISCONNECTED) load(null);
    }

    private void load(AccountId account) {
        retireStream();
        long request = ++version;
        book.clear();
        orders.clear();
        changes.set(List.of());
        if (connection.state() != ConnectionController.State.CONNECTED) {
            status.set("Bitte mit dem Broker verbinden.");
            return;
        }
        if (account == null) {
            status.set("Kein Konto ausgewählt.");
            return;
        }
        status.set("Orders werden geladen …");
        worker.submit(() -> {
            List<BrokerOrder> snapshot;
            try {
                snapshot = provider.orders(account);
            } catch (UnsupportedOperationException unsupported) {
                Platform.runLater(() -> {
                    if (current(request)) status.set("Orders werden von diesem Broker nicht angeboten.");
                });
                return;
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (current(request)) status.set("Orders: " + errorCategory(failure));
                });
                return;
            }
            Platform.runLater(() -> {
                if (!current(request)) return;
                book.replace(snapshot);
                orders.setAll(book.orders());
                status.set(loadedText());
            });
            startStream(account, request);
        });
    }

    private void startStream(AccountId account, long request) {
        Subscription created;
        try {
            created = provider.subscribeOrders(account,
                    value -> Platform.runLater(() -> {
                        if (!current(request)) return;
                        List<OwnOrderBook.Change> changed = book.replace(value);
                        orders.setAll(book.orders());
                        changes.set(changed);
                        status.set(loadedText());
                    }),
                    failure -> Platform.runLater(() -> {
                        if (current(request)) {
                            status.set("Orderaktualisierung unterbrochen; Stand der letzten Meldung.");
                        }
                    }));
        } catch (UnsupportedOperationException ignored) {
            return;
        } catch (RuntimeException failure) {
            Platform.runLater(() -> {
                if (current(request)) status.set("Orderaktualisierung nicht verfügbar; Stand beim Laden.");
            });
            return;
        }
        Platform.runLater(() -> {
            if (current(request)) stream = created;
            else worker.submit(created::close);
        });
    }

    private String loadedText() {
        if (orders.isEmpty()) return "Der Broker meldet keine Orders.";
        return orders.size() + (orders.size() == 1 ? " Order" : " Orders")
                + "; Darstellung noch nicht mit echten Orders verifiziert.";
    }

    private boolean current(long request) {
        return !closed && version == request;
    }

    private void retireStream() {
        Subscription previous = stream;
        stream = null;
        if (previous != null) worker.submit(previous::close);
    }

    private static String errorCategory(RuntimeException failure) {
        String message = failure.getMessage();
        if (message != null && message.contains("Zeitüberschreitung")) return "Zeitüberschreitung";
        if (message != null && message.contains("abgelehnt")) return "vom Server abgelehnt";
        if (message != null && message.contains("Ungültige")) return "Antwortformat nicht unterstützt";
        return "Abruf fehlgeschlagen";
    }

    @Override public void close() {
        closed = true;
        version++;
        accounts.selectedProperty().removeListener(accountListener);
        connection.stateProperty().removeListener(connectionListener);
        retireStream();
        worker.shutdown();
    }
}
