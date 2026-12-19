package demo.ui.fx;

import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import demo.ui.fx.account.AccountOverviewController;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ListChangeListener;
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
import java.util.function.Function;

public final class PortfolioView extends BorderPane implements AutoCloseable {
    private final AccountOverviewController overview;
    private final ComboBox<AccountId> accounts = new ComboBox<AccountId>();
    private final TableView<AccountPosition> positions = new TableView<AccountPosition>();
    private final Label netValue = new Label("Positionswert: –");
    private final Label cash = new Label("Verfügbares Guthaben: –");
    private final Label status = new Label();
    private boolean synchronizing;
    private final ListChangeListener<AccountId> accountListener = change -> syncAccounts();
    private final ListChangeListener<AccountCash> cashListener = change -> updateCash();
    private final javafx.beans.value.ChangeListener<AccountId> selectedListener =
            (observable, oldValue, value) -> syncAccounts();
    private final javafx.beans.value.ChangeListener<AccountPortfolio> portfolioListener =
            (observable, oldValue, value) -> updatePortfolio(value);

    public PortfolioView(AccountOverviewController overview) {
        this.overview = overview;
        setPadding(new Insets(10));
        accounts.setId("portfolio-accounts");
        accounts.setPrefWidth(240);
        netValue.setId("portfolio-net-value");
        cash.setId("portfolio-cash");
        status.setId("portfolio-status");
        positions.setId("portfolio-positions");
        accounts.setPromptText("Konto auswählen");
        accounts.setConverter(new StringConverter<AccountId>() {
            @Override public String toString(AccountId value) {
                return value == null ? "" : demo.ui.fx.account.AccountDisplay.identifier(value);
            }
            @Override public AccountId fromString(String value) { return null; }
        });
        accounts.valueProperty().addListener((observable, oldValue, value) -> {
            if (!synchronizing && value != null) overview.select(value);
        });
        Button refresh = new demo.ui.fx.ui.IconButton(demo.ui.fx.toolwindow.Icons.REFRESH, "Depot aktualisieren");
        refresh.setOnAction(event -> overview.refreshAccounts());
        accounts.setMinWidth(0);
        demo.ui.fx.ui.Toolbar top = new demo.ui.fx.ui.Toolbar(accounts, refresh).grow(accounts);
        // Wraps onto two lines in a narrow tool window instead of truncating the amounts.
        javafx.scene.layout.FlowPane values = new javafx.scene.layout.FlowPane(20, 2, netValue, cash);
        values.setPadding(new javafx.geometry.Insets(2, 6, 4, 6));
        setTop(new VBox(2, top, values));
        positions.getColumns().add(column("Instrument", value -> text(value.instrumentId())));
        positions.getColumns().add(column("Menge", value -> number(value.quantity())));
        positions.getColumns().add(column("Einstand", value -> number(value.averageCost())));
        positions.getColumns().add(column("Positionswert", value -> number(value.netValue())));
        positions.setPlaceholder(new Label("Noch keine Depotdaten geladen."));
        setCenter(positions);
        setBottom(status);
        status.textProperty().bind(overview.statusProperty());
        overview.accounts().addListener(accountListener);
        overview.cash().addListener(cashListener);
        overview.selectedProperty().addListener(selectedListener);
        overview.portfolioProperty().addListener(portfolioListener);
        syncAccounts();
        updatePortfolio(overview.portfolioProperty().get());
        updateCash();
    }

    /** CSV export and print of the positions as shown, for the panel's options menu. */
    public List<javafx.scene.control.MenuItem> exportOptions() {
        return demo.ui.fx.export.ExportActions.table(positions, () -> {
            AccountId account = accounts.getValue();
            return account == null ? "Depot" : "Depot " + demo.ui.fx.account.AccountDisplay.identifier(account);
        });
    }

    private TableColumn<AccountPosition, String> column(String title, Function<AccountPosition, String> value) {
        TableColumn<AccountPosition, String> column = new TableColumn<AccountPosition, String>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        return column;
    }

    private void syncAccounts() {
        synchronizing = true;
        try {
            accounts.getItems().setAll(overview.accounts());
            accounts.setValue(overview.selectedProperty().get());
        } finally {
            synchronizing = false;
        }
    }

    private void updatePortfolio(AccountPortfolio value) {
        positions.getItems().clear();
        if (value == null) {
            netValue.setText("Positionswert: –");
            return;
        }
        positions.getItems().setAll(value.positions());
        positions.setPlaceholder(new Label("Der Broker meldet keine Positionen."));
        netValue.setText("Positionswert: " + number(value.netValue()) + " " + text(value.currency()));
    }

    private void updateCash() {
        List<String> formatted = new ArrayList<String>();
        for (AccountCash value : overview.cash()) {
            formatted.add(number(value.amount()) + " " + text(value.currency()));
        }
        cash.setText("Verfügbares Guthaben: " + (formatted.isEmpty() ? "–" : String.join(" · ", formatted)));
    }

    private String number(BigDecimal value) { return value == null ? "–" : value.toPlainString(); }
    private String text(String value) { return value == null || value.isEmpty() ? "–" : value; }

    @Override public void close() {
        status.textProperty().unbind();
        overview.accounts().removeListener(accountListener);
        overview.cash().removeListener(cashListener);
        overview.selectedProperty().removeListener(selectedListener);
        overview.portfolioProperty().removeListener(portfolioListener);
    }
}
