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

    public FxStatusBar(ConnectionController connection, AccountOverviewController overview) {
        this.overview = overview;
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
        overview.portfolioProperty().addListener((observable, oldValue, value) -> updatePortfolio(value));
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
        String currency = portfolio.currency() == null ? "" : " " + portfolio.currency();
        depotValueLabel.setText(portfolio.netValue().toPlainString() + currency);
    }

    private void updateCash() {
        List<String> values = new ArrayList<String>();
        for (AccountCash item : overview.cash()) {
            String amount = item.amount() == null ? "–" : item.amount().toPlainString();
            String currency = item.currency() == null ? "" : " " + item.currency();
            values.add(amount + currency);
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
