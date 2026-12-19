package demo.ui.fx.account;

import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AccountOverviewController implements AutoCloseable {
    private final AccountDataPort provider;
    private final ConnectionController connection;
    private final ObservableList<AccountId> accounts = FXCollections.observableArrayList();
    private final ObservableList<AccountId> readOnlyAccounts = FXCollections.unmodifiableObservableList(accounts);
    private final ReadOnlyObjectWrapper<AccountId> selected = new ReadOnlyObjectWrapper<AccountId>();
    private final ReadOnlyObjectWrapper<AccountPortfolio> portfolio = new ReadOnlyObjectWrapper<AccountPortfolio>();
    private final ObservableList<AccountCash> cash = FXCollections.observableArrayList();
    private final ObservableList<AccountCash> readOnlyCash = FXCollections.unmodifiableObservableList(cash);
    private final List<com.aresstack.aitrader.application.port.Subscription> subscriptions =
            new ArrayList<com.aresstack.aitrader.application.port.Subscription>();
    private final ReadOnlyStringWrapper status = new ReadOnlyStringWrapper("Bitte mit dem Broker verbinden.");
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "account-overview");
        thread.setDaemon(true);
        return thread;
    });
    private final javafx.beans.value.ChangeListener<ConnectionController.State> listener =
            (observable, oldValue, state) -> connectionChanged(state);
    private long version;
    private boolean closed;

    public AccountOverviewController(AccountDataPort provider, ConnectionController connection) {
        this.provider = provider;
        this.connection = connection;
        connection.stateProperty().addListener(listener);
        if (connection.state() == ConnectionController.State.CONNECTED) refreshAccounts();
    }

    public ObservableList<AccountId> accounts() { return readOnlyAccounts; }
    public ObservableList<AccountCash> cash() { return readOnlyCash; }
    public ReadOnlyObjectProperty<AccountId> selectedProperty() { return selected.getReadOnlyProperty(); }
    public ReadOnlyObjectProperty<AccountPortfolio> portfolioProperty() { return portfolio.getReadOnlyProperty(); }
    public ReadOnlyStringProperty statusProperty() { return status.getReadOnlyProperty(); }

    public void select(AccountId account) {
        if (account == null || !accounts.contains(account)) return;
        selected.set(account);
        loadAccount(account);
    }

    public void refreshAccounts() {
        retireSubscriptions();
        long request = ++version;
        clearValues();
        if (connection.state() != ConnectionController.State.CONNECTED) {
            status.set("Bitte mit dem Broker verbinden.");
            return;
        }
        AccountId previous = selected.get();
        status.set("Konten werden geladen …");
        worker.submit(() -> {
            try {
                List<AccountId> result = provider.accounts();
                Platform.runLater(() -> {
                    if (closed || version != request) return;
                    accounts.setAll(result);
                    AccountId chosen = result.isEmpty() ? null
                            : previous != null && result.contains(previous) ? previous : result.get(0);
                    if (chosen == null) {
                        selected.set(null);
                        status.set("Keine Konten verfügbar.");
                    } else {
                        select(chosen);
                    }
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (!closed && version == request) status.set("Konten: " + errorCategory(failure));
                });
            }
        });
    }

    private void connectionChanged(ConnectionController.State state) {
        if (state == ConnectionController.State.CONNECTED) refreshAccounts();
        else if (state == ConnectionController.State.RECONNECTING) {
            // Values stay visible; the refresh after the resume replaces them and their subscriptions once.
            status.set("Verbindung wird wiederhergestellt · Depotwerte veraltet");
        }
        else if (state == ConnectionController.State.DISCONNECTED) {
            retireSubscriptions();
            version++;
            accounts.clear();
            selected.set(null);
            clearValues();
            status.set("Bitte mit dem Broker verbinden.");
        }
    }

    private void loadAccount(AccountId account) {
        retireSubscriptions();
        long request = ++version;
        clearValues();
        status.set("Depot und Guthaben werden geladen …");
        worker.submit(() -> {
            AccountPortfolio loadedPortfolio = null;
            List<AccountCash> loadedCash = null;
            String portfolioError = null;
            String cashError = null;
            try { loadedPortfolio = provider.portfolio(account); }
            catch (RuntimeException failure) { portfolioError = errorCategory(failure); }
            try { loadedCash = provider.cash(account); }
            catch (RuntimeException failure) { cashError = errorCategory(failure); }
            AccountPortfolio result = loadedPortfolio;
            List<AccountCash> balances = loadedCash == null ? null : new ArrayList<AccountCash>(loadedCash);
            String pError = portfolioError;
            String cError = cashError;
            Platform.runLater(() -> {
                if (closed || version != request) return;
                portfolio.set(result);
                if (balances != null) cash.setAll(balances);
                if (pError != null || cError != null) {
                    status.set((pError == null ? "" : "Depot: " + pError + ". ")
                            + (cError == null ? "" : "Guthaben: " + cError + "."));
                } else if (result != null && !result.positions().isEmpty()) {
                    status.set("Positionsdetails vorläufig; Darstellung noch nicht mit echten Positionen verifiziert.");
                } else {
                    status.set("Daten geladen; Positionsliste ist leer.");
                }
            });
            startStreams(account, request);
        });
    }

    private void startStreams(AccountId account, long request) {
        try {
            com.aresstack.aitrader.application.port.Subscription stream = provider.subscribePortfolio(account,
                    value -> Platform.runLater(() -> {
                        if (!closed && version == request) portfolio.set(value);
                    }),
                    failure -> Platform.runLater(() -> {
                        if (!closed && version == request) {
                            portfolio.set(null);
                            status.set("Depotaktualisierung unterbrochen.");
                        }
                    }));
            registerStream(stream, request);
        } catch (UnsupportedOperationException ignored) {
        } catch (RuntimeException failure) {
            Platform.runLater(() -> {
                if (!closed && version == request) {
                    portfolio.set(null);
                    status.set("Depotaktualisierung nicht verfügbar.");
                }
            });
        }
        try {
            com.aresstack.aitrader.application.port.Subscription stream = provider.subscribeCash(account,
                    value -> Platform.runLater(() -> {
                        if (!closed && version == request) cash.setAll(value);
                    }),
                    failure -> Platform.runLater(() -> {
                        if (!closed && version == request) {
                            cash.clear();
                            status.set("Guthabenaktualisierung unterbrochen.");
                        }
                    }));
            registerStream(stream, request);
        } catch (UnsupportedOperationException ignored) {
        } catch (RuntimeException failure) {
            Platform.runLater(() -> {
                if (!closed && version == request) {
                    cash.clear();
                    status.set("Guthabenaktualisierung nicht verfügbar.");
                }
            });
        }
    }

    private void registerStream(com.aresstack.aitrader.application.port.Subscription stream, long request) {
        Platform.runLater(() -> {
            if (closed || version != request) {
                Thread cleanup = new Thread(stream::close, "account-subscription-cleanup");
                cleanup.setDaemon(true);
                cleanup.start();
            } else {
                subscriptions.add(stream);
            }
        });
    }

    private void retireSubscriptions() {
        List<com.aresstack.aitrader.application.port.Subscription> previous =
                new ArrayList<com.aresstack.aitrader.application.port.Subscription>(subscriptions);
        subscriptions.clear();
        if (!previous.isEmpty()) worker.submit(() -> previous.forEach(
                com.aresstack.aitrader.application.port.Subscription::close));
    }

    private String errorCategory(RuntimeException failure) {
        String message = failure.getMessage();
        if (message != null && message.contains("Zeitüberschreitung")) return "Zeitüberschreitung";
        if (message != null && message.contains("abgelehnt")) return "vom Server abgelehnt";
        if (message != null && message.contains("Ungültige")) return "Antwortformat nicht unterstützt";
        return "Abruf fehlgeschlagen";
    }

    private void clearValues() {
        portfolio.set(null);
        cash.clear();
    }

    @Override public void close() {
        closed = true;
        version++;
        connection.stateProperty().removeListener(listener);
        retireSubscriptions();
        worker.shutdown();
    }
}
