package demo.ui.fx.header;

import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

public final class FxStatusBar extends HBox {
    private final Label depotLabel = value(demo.ui.fx.toolwindow.Icons.ACCOUNT, "Konto-ID");
    private final Label depotValueLabel = value(demo.ui.fx.toolwindow.Icons.BRIEFCASE, "Positionswert");
    private final Label cashLabel = value(demo.ui.fx.toolwindow.Icons.WALLET, "Verfügbares Guthaben");
    private final javafx.scene.layout.StackPane taskbar = new javafx.scene.layout.StackPane();
    private final AccountOverviewController overview;
    private final Label message = new Label();
    private final javafx.animation.PauseTransition clearMessage = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(8));

    private final demo.ui.fx.account.PositionValuationModel valuation;
    private java.time.Instant valueReceived;

    public FxStatusBar(ConnectionController connection, AccountOverviewController overview) {
        this(connection, overview, null);
    }

    /**
     * @param valuation positions joined with their quotes; with it the tooltip of the position value
     *                  says which price the broker's figure corresponds to. May be null.
     */
    public FxStatusBar(ConnectionController connection, AccountOverviewController overview,
                       demo.ui.fx.account.PositionValuationModel valuation) {
        this.overview = overview;
        this.valuation = valuation;
        depotLabel.setId("status-account");
        depotValueLabel.setId("status-position-value");
        depotLabel.setMinWidth(Region.USE_PREF_SIZE);
        depotValueLabel.setMinWidth(Region.USE_PREF_SIZE);
        cashLabel.setId("status-cash");
        cashLabel.setMinWidth(0);
        cashLabel.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        cashLabel.getTooltip().textProperty().bind(cashLabel.textProperty().map(text -> "Verfügbares Guthaben: " + text));
        setSpacing(12);
        setPadding(new Insets(4, 8, 4, 8));
        getStyleClass().add("status-bar");
        message.setId("status-message");
        message.getStyleClass().add("price-down");
        clearMessage.setOnFinished(event -> message.setText(""));
        // The middle hosts the minimized windows; it takes the free room and gives it up first.
        taskbar.setId("status-taskbar");
        taskbar.setMinWidth(0);
        HBox.setHgrow(taskbar, Priority.ALWAYS);
        getChildren().addAll(depotLabel, depotValueLabel, cashLabel, message, taskbar,
                new demo.ui.fx.connection.ConnectionIndicator(connection));
        overview.selectedProperty().addListener((observable, oldValue, value) -> updateAccount(value));
        overview.portfolioProperty().addListener((observable, oldValue, value) -> {
            valueReceived = value == null ? null : java.time.Instant.now();
            updatePortfolio(value);
        });
        if (valuation != null) {
            // Written when the tooltip opens, so quote ticks cost nothing while nobody looks.
            depotValueLabel.getTooltip().setOnShowing(event -> depotValueLabel.getTooltip().setText(valuationNote()));
        }
        overview.cash().addListener((javafx.collections.ListChangeListener<AccountCash>) change -> updateCash());
        updateAccount(overview.selectedProperty().get());
        updatePortfolio(overview.portfolioProperty().get());
        updateCash();
    }

    private void updateAccount(AccountId account) {
        depotLabel.setText(demo.ui.fx.account.AccountDisplay.identifier(account));
    }

    private void updatePortfolio(AccountPortfolio portfolio) {
        if (portfolio == null || portfolio.netValue() == null) {
            depotValueLabel.setText("–");
            return;
        }
        depotValueLabel.setText(demo.ui.fx.account.AmountText.amount(portfolio.netValue(), portfolio.currency()));
    }

    private String valuationNote() {
        return demo.ui.fx.account.ValuationNote.text(overview.portfolioProperty().get(), valuation.rows(),
                valueReceived, java.time.ZoneId.systemDefault());
    }

    private void updateCash() {
        List<String> values = new ArrayList<String>();
        for (AccountCash item : overview.cash()) {
            values.add(demo.ui.fx.account.AmountText.amount(item.amount(), item.currency()));
        }
        cashLabel.setText(values.isEmpty() ? "–" : String.join(" · ", values));
    }

    /** Square icon plus the plain value; the meaning lives in the tooltip. */
    private static Label value(String icon, String meaning) {
        Label label = new Label("–", demo.ui.fx.toolwindow.Icons.of(icon, 13));
        label.getStyleClass().add("status-value");
        javafx.scene.control.Tooltip tooltip = new javafx.scene.control.Tooltip(meaning);
        label.setTooltip(tooltip);
        label.getProperties().put("meaning", meaning);
        return label;
    }

    /** Put the task bar of minimized windows into the middle of the status bar. */
    public void setTaskbar(javafx.scene.Node node) {
        taskbar.getChildren().setAll(node);
    }

    /** Show a transient notice, e.g. a failed command, without a modal dialog. */
    public void showMessage(String text) {
        message.setText(text == null ? "" : text);
        clearMessage.playFromStart();
    }

    public void setDepot(String depotId) {
        depotLabel.setText(depotId == null ? "-" : depotId);
    }

    public void setDepotwertEur(String valueText) {
        depotValueLabel.setText(valueText == null ? "-" : valueText);
    }
}
