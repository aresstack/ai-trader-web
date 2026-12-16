package demo.ui.fx;

import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

final class PortfolioView extends BorderPane implements AutoCloseable {
    private final AccountDataPort provider;
    private final ConnectionController connection;
    private final ComboBox<AccountId> accounts = new ComboBox<AccountId>();
    private final TableView<AccountPosition> positions = new TableView<AccountPosition>();
    private final Label netValue = new Label("Positionswert: –");
    private final Label cash = new Label("Verfügbares Guthaben: –");
    private final Label status = new Label("Bitte mit dem Broker verbinden.");
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "account-view");
        thread.setDaemon(true);
        return thread;
    });
    private final javafx.beans.value.ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private long version;
    private boolean closed;
    private boolean replacingAccounts;

    PortfolioView(AccountDataPort provider, ConnectionController connection) {
        this.provider = provider;
        this.connection = connection;
        setPadding(new Insets(10));
        accounts.setId("portfolio-accounts");
        netValue.setId("portfolio-net-value");
        cash.setId("portfolio-cash");
        status.setId("portfolio-status");
        positions.setId("portfolio-positions");
        accounts.setPromptText("Konto auswählen");
        accounts.setConverter(new StringConverter<AccountId>() {
            @Override public String toString(AccountId value) {
                if (value == null) return "";
                String id = value.value();
                String suffix = id.substring(Math.max(0, id.length() - 4));
                return "Konto …" + suffix;
            }
            @Override public AccountId fromString(String value) { return null; }
        });
        accounts.valueProperty().addListener((observable, oldValue, value) -> {
            if (!replacingAccounts) loadAccount(value);
        });
        Button refresh = new Button("Aktualisieren");
        refresh.setOnAction(event -> refreshAccounts());
        setTop(new VBox(8, new HBox(8, accounts, refresh), new HBox(20, netValue, cash)));
        positions.getColumns().add(column("Instrument", value -> text(value.instrumentId())));
        positions.getColumns().add(column("Menge", value -> number(value.quantity())));
        positions.getColumns().add(column("Einstand", value -> number(value.averageCost())));
        positions.getColumns().add(column("Positionswert", value -> number(value.netValue())));
        positions.setPlaceholder(new Label("Keine Positionen oder noch keine Daten."));
        setCenter(positions);
        setBottom(status);
        connection.stateProperty().addListener(connectionListener);
        if (connection.state() == ConnectionController.State.CONNECTED) refreshAccounts();
    }

    private TableColumn<AccountPosition, String> column(String title, Function<AccountPosition, String> value) {
        TableColumn<AccountPosition, String> column = new TableColumn<AccountPosition, String>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        return column;
    }

    private void connectionChanged(ConnectionController.State state) {
        if (state == ConnectionController.State.CONNECTED) refreshAccounts();
        else if (state == ConnectionController.State.DISCONNECTED) {
            version++;
            accounts.getItems().clear();
            clearData();
            status.setText("Bitte mit dem Broker verbinden.");
        }
    }

    private void refreshAccounts() {
        long request = ++version;
        clearData();
        if (connection.state() != ConnectionController.State.CONNECTED) {
            status.setText("Bitte mit dem Broker verbinden.");
            return;
        }
        AccountId selected = accounts.getValue();
        status.setText("Konten werden geladen …");
        worker.submit(() -> {
            try {
                List<AccountId> result = provider.accounts();
                Platform.runLater(() -> {
                    if (closed || version != request) return;
                    replacingAccounts = true;
                    AccountId chosen = result.isEmpty() ? null
                            : selected != null && result.contains(selected) ? selected : result.get(0);
                    try {
                        accounts.getItems().setAll(result);
                        accounts.setValue(chosen);
                    } finally {
                        replacingAccounts = false;
                    }
                    if (chosen == null) status.setText("Keine Konten verfügbar.");
                    else loadAccount(chosen);
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (!closed && version == request) status.setText("Konten: " + errorCategory(failure));
                });
            }
        });
    }

    private void loadAccount(AccountId account) {
        long request = ++version;
        clearData();
        if (account == null) return;
        status.setText("Depot und Guthaben werden geladen …");
        worker.submit(() -> {
            AccountPortfolio portfolio = null;
            List<AccountCash> balances = null;
            String portfolioError = null;
            String cashError = null;
            try { portfolio = provider.portfolio(account); }
            catch (RuntimeException failure) { portfolioError = errorCategory(failure); }
            try { balances = provider.cash(account); }
            catch (RuntimeException failure) { cashError = errorCategory(failure); }
            AccountPortfolio portfolioResult = portfolio;
            List<AccountCash> cashResult = balances;
            String finalPortfolioError = portfolioError;
            String finalCashError = cashError;
            Platform.runLater(() -> {
                if (closed || version != request) return;
                if (portfolioResult != null) {
                    positions.getItems().setAll(portfolioResult.positions());
                    netValue.setText("Positionswert (Systemwährung): " + number(portfolioResult.netValue()));
                }
                if (cashResult != null) cash.setText("Verfügbares Guthaben: " + formatCash(cashResult));
                if (portfolioResult == null || cashResult == null) {
                    status.setText((finalPortfolioError == null ? "" : "Depot: " + finalPortfolioError + ". ")
                            + (finalCashError == null ? "" : "Guthaben: " + finalCashError + "."));
                } else if (!portfolioResult.positions().isEmpty()) {
                    status.setText("Positionsdetails vorläufig; Darstellung noch nicht mit echten Positionen verifiziert.");
                } else {
                    status.setText("Daten geladen; Positionsliste ist leer.");
                }
            });
        });
    }

    private String errorCategory(RuntimeException failure) {
        String message = failure.getMessage();
        if (message != null && message.contains("Zeitüberschreitung")) return "Zeitüberschreitung";
        if (message != null && message.contains("abgelehnt")) return "vom Server abgelehnt";
        if (message != null && message.contains("Ungültige")) return "Antwortformat nicht unterstützt";
        return "Abruf fehlgeschlagen";
    }

    private String formatCash(List<AccountCash> values) {
        if (values.isEmpty()) return "–";
        List<String> formatted = new ArrayList<String>();
        for (AccountCash value : values) {
            formatted.add(number(value.amount()) + " " + text(value.currency()));
        }
        return String.join(" · ", formatted);
    }

    private String number(BigDecimal value) { return value == null ? "–" : value.toPlainString(); }
    private String text(String value) { return value == null || value.isEmpty() ? "–" : value; }

    private void clearData() {
        positions.getItems().clear();
        netValue.setText("Positionswert: –");
        cash.setText("Verfügbares Guthaben: –");
    }

    @Override public void close() {
        closed = true;
        version++;
        connection.stateProperty().removeListener(connectionListener);
        worker.shutdown();
    }
}
