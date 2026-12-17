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
    private final Label depotLabel = new Label("Konto: –");
    private final Label depotValueLabel = new Label("Positionswert: –");
    private final Label cashLabel = new Label("Verfügbar: –");
    private final AccountOverviewController overview;
    private final Label message = new Label();
    private final javafx.animation.PauseTransition clearMessage = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(8));

    public FxStatusBar(ConnectionController connection, AccountOverviewController overview) {
        this.overview = overview;
        depotLabel.setId("status-account");
        depotValueLabel.setId("status-position-value");
        cashLabel.setId("status-cash");
        cashLabel.setMinWidth(0);
        cashLabel.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        javafx.scene.control.Tooltip cashTooltip = new javafx.scene.control.Tooltip();
        cashTooltip.textProperty().bind(cashLabel.textProperty());
        cashLabel.setTooltip(cashTooltip);
        setSpacing(12);
        setPadding(new Insets(4, 8, 4, 8));
        getStyleClass().add("status-bar");
        message.setId("status-message");
        message.getStyleClass().add("price-down");
        clearMessage.setOnFinished(event -> message.setText(""));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        getChildren().addAll(depotLabel, depotValueLabel, cashLabel, message, spacer,
                new demo.ui.fx.connection.ConnectionIndicator(connection));
        overview.selectedProperty().addListener((observable, oldValue, value) -> updateAccount(value));
        overview.portfolioProperty().addListener((observable, oldValue, value) -> updatePortfolio(value));
        overview.cash().addListener((javafx.collections.ListChangeListener<AccountCash>) change -> updateCash());
        updateAccount(overview.selectedProperty().get());
        updatePortfolio(overview.portfolioProperty().get());
        updateCash();
    }

    private void updateAccount(AccountId account) {
        depotLabel.setText("Konto-ID: " + demo.ui.fx.account.AccountDisplay.identifier(account));
    }

    private void updatePortfolio(AccountPortfolio portfolio) {
        if (portfolio == null || portfolio.netValue() == null) {
            depotValueLabel.setText("Positionswert: –");
            return;
        }
        String currency = portfolio.currency() == null ? "" : " " + portfolio.currency();
        depotValueLabel.setText("Positionswert: " + portfolio.netValue().toPlainString() + currency);
    }

    private void updateCash() {
        List<String> values = new ArrayList<String>();
        for (AccountCash item : overview.cash()) {
            String amount = item.amount() == null ? "–" : item.amount().toPlainString();
            String currency = item.currency() == null ? "" : " " + item.currency();
            values.add(amount + currency);
        }
        cashLabel.setText("Verfügbar: " + (values.isEmpty() ? "–" : String.join(" · ", values)));
    }

    /** Show a transient notice, e.g. a failed command, without a modal dialog. */
    public void showMessage(String text) {
        message.setText(text == null ? "" : text);
        clearMessage.playFromStart();
    }

    public void setDepot(String depotId) {
        depotLabel.setText("Depot: " + (depotId == null ? "-" : depotId));
    }

    public void setDepotwertEur(String valueText) {
        depotValueLabel.setText("Positionswert: " + (valueText == null ? "-" : valueText));
    }
}
