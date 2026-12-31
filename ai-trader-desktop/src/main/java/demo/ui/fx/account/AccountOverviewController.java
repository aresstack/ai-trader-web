package demo.ui.fx.account;

import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.practice.PracticeInstrument;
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
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The one depot every window works with, and what is in it. The depots of the bank are there while
 * the broker is connected; the practice accounts are there always, with their last known prices.
 *
 * <p>Which depot is chosen follows the user: a practice account chosen by hand stays chosen across
 * a login, a disconnect and a restart. Without such a choice the first depot of the bank is taken
 * as soon as there is one. The program never puts a practice account in the place of a real depot.
 * Used on the FX thread.
 */
public final class AccountOverviewController implements AutoCloseable {
    private static final String NOT_CONNECTED = "Bitte anmelden.";
    private final AccountDataPort provider;
    private final PracticeBroker practice;
    private final ConnectionController connection;
    private final ObservableList<AccountId> accounts = FXCollections.observableArrayList();
    private final ObservableList<AccountId> readOnlyAccounts = FXCollections.unmodifiableObservableList(accounts);
    private final ReadOnlyObjectWrapper<AccountId> selected = new ReadOnlyObjectWrapper<AccountId>();
    private final ReadOnlyObjectWrapper<AccountId> bank = new ReadOnlyObjectWrapper<AccountId>();
    private final ReadOnlyObjectWrapper<AccountPortfolio> portfolio = new ReadOnlyObjectWrapper<AccountPortfolio>();
    private final ObservableList<AccountCash> cash = FXCollections.observableArrayList();
    private final ObservableList<AccountCash> readOnlyCash = FXCollections.unmodifiableObservableList(cash);
    private final List<Subscription> subscriptions = new ArrayList<Subscription>();
    private final ReadOnlyStringWrapper status = new ReadOnlyStringWrapper(NOT_CONNECTED);
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "account-overview");
        thread.setDaemon(true);
        return thread;
    });
    private final javafx.beans.value.ChangeListener<ConnectionController.State> listener =
            (observable, oldValue, state) -> connectionChanged(state);
    private Subscription practiceAccounts;
    private long version;
    private boolean closed;

    /** The depots of the bank alone. */
    public AccountOverviewController(AccountDataPort provider, ConnectionController connection) {
        this(provider, null, connection);
    }

    /**
     * @param provider answers for every account, the bank's and the practice ones
     * @param practice the practice accounts, or null for none
     */
    public AccountOverviewController(AccountDataPort provider, PracticeBroker practice, ConnectionController connection) {
        this.provider = provider;
        this.practice = practice;
        this.connection = connection;
        connection.stateProperty().addListener(listener);
        if (practice != null) {
            practiceAccounts = practice.onAccounts(() -> Platform.runLater(this::practiceAccountsChanged));
            accounts.setAll(practice.accounts());
            chooseAtStart();
        }
        if (connection.state() == ConnectionController.State.CONNECTED) refreshAccounts();
    }

    /** The practice account of the last time, or the first one for somebody who has never chosen a depot. */
    private void chooseAtStart() {
        String last = practice.settings().selected();
        if (last == null) choose(practice.ownAccounts().getFirst());
        else if (chosenPractice() != null) choose(chosenPractice());
    }

    /** The practice account the user chose last and has not left since; null without one. */
    private AccountId chosenPractice() {
        String last = practice == null ? null : practice.settings().selected();
        return last == null || last.isEmpty() ? null
                : practice.accounts().stream().filter(account -> account.value().equals(last)).findFirst().orElse(null);
    }

    /** The practice accounts among the depots; empty where there are none. */
    public Optional<PracticeBroker> practice() {
        return Optional.ofNullable(practice);
    }

    /** Whether the chosen depot is one of the practice accounts. */
    public boolean practising() {
        return PracticeAccounts.isPractice(selected.get());
    }

    /** What the chosen practice account remembers of an instrument; empty for a depot of the bank. */
    public Optional<PracticeInstrument> practiceInstrument(String instrumentId) {
        AccountId account = selected.get();
        if (practice == null || instrumentId == null || !PracticeAccounts.isPractice(account) || !practice.accounts().contains(account)) return Optional.empty();
        return practice.instrument(account, instrumentId);
    }

    public ObservableList<AccountId> accounts() { return readOnlyAccounts; }
    public ObservableList<AccountCash> cash() { return readOnlyCash; }
    public ReadOnlyObjectProperty<AccountId> selectedProperty() { return selected.getReadOnlyProperty(); }
    /**
     * The depot of the bank that plans and monitoring work with: the chosen one, and while the user practises
     * the one chosen before, so real positions stay watched. Never a practice account; null without a connection.
     */
    public ReadOnlyObjectProperty<AccountId> bankAccountProperty() { return bank.getReadOnlyProperty(); }
    public ReadOnlyObjectProperty<AccountPortfolio> portfolioProperty() { return portfolio.getReadOnlyProperty(); }
    public ReadOnlyStringProperty statusProperty() { return status.getReadOnlyProperty(); }

    /** The login the depots of the bank depend on. */
    public ConnectionController connection() { return connection; }

    /** The user's choice; it is remembered. */
    public void select(AccountId account) {
        if (account == null || !accounts.contains(account)) return;
        if (practice != null) practice.settings(practice.settings().selecting(account));
        choose(account);
    }

    /**
     * Back to what was chosen before the windows were lent a practice account for a while, e.g. by a lesson. Without a
     * depot, or with one that is gone by now, it is the bank's depot again as soon as there is one.
     */
    public void restore(AccountId before) {
        if (before != null && accounts.contains(before)) {
            select(before);
            return;
        }
        if (practice != null) practice.settings(practice.settings().selecting(null));
        if (connection.state() == ConnectionController.State.CONNECTED) {
            refreshAccounts();
            return;
        }
        retireSubscriptions();
        version++;
        selected.set(null);
        clearValues();
        status.set(NOT_CONNECTED);
    }

    private void choose(AccountId account) {
        if (!PracticeAccounts.isPractice(account)) bank.set(account);
        selected.set(account);
        loadAccount(account);
    }

    /** Look for the depots again and load the chosen one anew. */
    public void refreshAccounts() {
        AccountId previous = selected.get();
        if (connection.state() != ConnectionController.State.CONNECTED) {
            if (PracticeAccounts.isPractice(previous)) {
                loadAccount(previous);
                return;
            }
            retireSubscriptions();
            version++;
            clearValues();
            status.set(NOT_CONNECTED);
            return;
        }
        AccountId keep = chosenPractice();
        retireSubscriptions();
        long request = ++version;
        // A practice account stays on screen while the bank answers; a depot of the bank is only shown current.
        if (!PracticeAccounts.isPractice(previous)) {
            clearValues();
            status.set("Konten werden geladen …");
        }
        worker.submit(() -> {
            try {
                List<AccountId> result = provider.accounts();
                Platform.runLater(() -> {
                    if (closed || version != request) return;
                    accounts.setAll(result);
                    AccountId before = bank.get();
                    bank.set(before != null && result.contains(before) ? before
                            : result.stream().filter(account -> !PracticeAccounts.isPractice(account)).findFirst().orElse(null));
                    AccountId chosen = chosen(result, keep, previous);
                    if (chosen == null) {
                        selected.set(null);
                        status.set("Keine Konten verfügbar.");
                    } else {
                        choose(chosen);
                    }
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (closed || version != request) return;
                    // The practice accounts stay usable; the depots of the bank are missing until the next try.
                    if (PracticeAccounts.isPractice(selected.get())) choose(selected.get());
                    status.set("Konten: " + errorCategory(failure));
                });
            }
        });
    }

    /** The practice account chosen by hand, else the depot that was open, else the first one of the bank. */
    private static AccountId chosen(List<AccountId> offered, AccountId keep, AccountId previous) {
        if (keep != null && offered.contains(keep)) return keep;
        boolean still = previous != null && offered.contains(previous);
        if (still && !PracticeAccounts.isPractice(previous)) return previous;
        return offered.stream().filter(account -> !PracticeAccounts.isPractice(account)).findFirst()
                .orElse(still ? previous : offered.isEmpty() ? null : offered.getFirst());
    }

    /** Accounts were opened, renamed, started over or deleted. */
    private void practiceAccountsChanged() {
        if (closed) return;
        List<AccountId> now = new ArrayList<>(accounts.filtered(account -> !PracticeAccounts.isPractice(account)));
        now.addAll(practice.accounts());
        // Set even when the list is the same: a new name has to reach every place that shows it.
        accounts.setAll(now);
        AccountId current = selected.get();
        if (!PracticeAccounts.isPractice(current)) return;
        if (now.contains(current)) loadAccount(current); else select(practice.ownAccounts().getFirst());
    }

    private void connectionChanged(ConnectionController.State state) {
        if (state == ConnectionController.State.CONNECTED) refreshAccounts();
        else if (state == ConnectionController.State.RECONNECTING) {
            // Values stay visible; the refresh after the resume replaces them and their subscriptions once.
            if (!practising()) status.set("Verbindung wird wiederhergestellt · Depotwerte veraltet");
        }
        else if (state == ConnectionController.State.DISCONNECTED) {
            bank.set(null);
            if (practising()) {
                accounts.setAll(practice.accounts());
                loadAccount(selected.get());
                return;
            }
            retireSubscriptions();
            version++;
            accounts.setAll(practice == null ? List.of() : practice.accounts());
            selected.set(null);
            clearValues();
            status.set(NOT_CONNECTED);
        }
    }

    private void loadAccount(AccountId account) {
        retireSubscriptions();
        long request = ++version;
        if (PracticeAccounts.isPractice(account)) {
            showPractice(account, request);
            return;
        }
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
                } else {
                    status.set("");
                }
            });
            startStreams(account, request);
        });
    }

    /**
     * A practice account answers from memory, so nothing is cleared before the new values are there. It is
     * published as new even when nothing changed: after a login its positions look for running prices.
     */
    private void showPractice(AccountId account, long request) {
        // Listening comes first, so no change between reading and listening is lost.
        subscriptions.add(provider.subscribePortfolio(account, value -> Platform.runLater(() -> {
            if (!closed && version == request) portfolio.set(value);
        }), failure -> { }));
        subscriptions.add(provider.subscribeCash(account, value -> Platform.runLater(() -> {
            if (!closed && version == request) cash.setAll(value);
        }), failure -> { }));
        AccountPortfolio positions = provider.portfolio(account);
        portfolio.set(null);
        portfolio.set(positions);
        cash.setAll(provider.cash(account));
        status.set("");
    }

    private void startStreams(AccountId account, long request) {
        try {
            Subscription stream = provider.subscribePortfolio(account,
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
            Subscription stream = provider.subscribeCash(account,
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

    private void registerStream(Subscription stream, long request) {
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
        List<Subscription> previous = new ArrayList<Subscription>(subscriptions);
        subscriptions.clear();
        if (!previous.isEmpty()) worker.submit(() -> previous.forEach(Subscription::close));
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
        if (practiceAccounts != null) practiceAccounts.close();
        retireSubscriptions();
        worker.shutdown();
    }
}
