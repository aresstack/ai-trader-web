package demo.ui.fx.header;

import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.setup.report.Confidential;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

public final class FxStatusBar extends HBox {
    private final Label depotLabel = value(demo.ui.fx.toolwindow.Icons.ACCOUNT, "Depot wechseln");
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
        Confidential.mark(depotLabel, depotValueLabel, cashLabel);
        cashLabel.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        cashLabel.getTooltip().setOnShowing(event -> cashLabel.getTooltip().setText("Verfügbares Guthaben: " + cashLabel.getText() + reservedNote()));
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
            demo.ui.fx.ui.WhileShown.listen(this, () -> valuation::close);
        }
        depotLabel.setCursor(javafx.scene.Cursor.HAND);
        depotLabel.setOnMouseClicked(event -> showAccounts());
        // An account may have got another name.
        overview.accounts().addListener((javafx.collections.ListChangeListener<AccountId>) change -> updateAccount(overview.selectedProperty().get()));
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

    /** Every depot to choose from: those of the bank first, then the practice accounts. */
    private void showAccounts() {
        List<javafx.scene.control.MenuItem> items = new ArrayList<>();
        javafx.scene.control.ToggleGroup choice = new javafx.scene.control.ToggleGroup();
        boolean practice = false;
        for (AccountId account : overview.accounts()) {
            boolean own = com.aresstack.aitrader.domain.practice.PracticeAccounts.isPractice(account);
            if (own && !practice && !items.isEmpty()) items.add(new javafx.scene.control.SeparatorMenuItem());
            practice = own;
            javafx.scene.control.RadioMenuItem item = new javafx.scene.control.RadioMenuItem(demo.ui.fx.account.AccountDisplay.identifier(account));
            item.setToggleGroup(choice);
            item.setSelected(account.equals(overview.selectedProperty().get()));
            item.setOnAction(event -> overview.select(account));
            items.add(item);
        }
        overview.practice().ifPresent(broker -> {
            items.add(new javafx.scene.control.SeparatorMenuItem());
            javafx.scene.control.MenuItem open = new javafx.scene.control.MenuItem("Neues Übungskonto…");
            open.setOnAction(event -> demo.ui.fx.practice.PracticeDialogs.open(broker, overview, getScene().getWindow()));
            items.add(open);
        });
        if (items.isEmpty()) return;
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu(items.toArray(javafx.scene.control.MenuItem[]::new));
        menu.setId("status-accounts");
        menu.show(depotLabel, javafx.geometry.Side.TOP, 0, 0);
    }

    /** How the chosen practice account stands; it says more than which price the value comes from. */
    private String practiceNote() {
        AccountId account = overview.selectedProperty().get();
        return overview.practice().filter(broker -> broker.accounts().contains(account)).map(broker -> broker.report(account))
                .map(demo.ui.fx.practice.PracticeWords::standing).orElse("Positionswert");
    }

    /** The money open purchases of a practice account hold back. */
    private String reservedNote() {
        AccountId account = overview.selectedProperty().get();
        return overview.practice().filter(broker -> broker.accounts().contains(account)).map(broker -> broker.report(account))
                .map(demo.ui.fx.practice.PracticeWords::reserved).orElse("");
    }

    private String valuationNote() {
        if (overview.practising()) return practiceNote();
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
