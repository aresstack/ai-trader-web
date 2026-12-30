package demo.ui.fx.account;

import com.aresstack.aitrader.domain.AccountId;
import demo.ui.fx.ui.CompactComboBox;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;

/**
 * The choice of the depot: the bank's, the practice accounts and the model accounts of others.
 * There is one chosen depot in the whole program; every chooser shows it and changes it.
 */
public final class AccountChooser extends CompactComboBox<AccountId> implements AutoCloseable {
    private final AccountOverviewController overview;
    private final ListChangeListener<AccountId> accountListener = change -> renew();
    private final ChangeListener<AccountId> selectedListener = (observable, before, now) -> renew();
    private boolean showing;

    public AccountChooser(AccountOverviewController overview, String id) {
        super(AccountDisplay::identifier);
        this.overview = overview;
        setId(id);
        setPromptText("Depot auswählen");
        setAccessibleText("Depot");
        setMinWidth(0);
        valueProperty().addListener((observable, before, now) -> {
            if (!showing && now != null) overview.select(now);
        });
        overview.accounts().addListener(accountListener);
        overview.selectedProperty().addListener(selectedListener);
        renew();
    }

    private void renew() {
        showing = true;
        try {
            // Set anew even when nothing seems changed: an account may have got another name.
            setValue(null);
            getItems().setAll(overview.accounts());
            setValue(overview.selectedProperty().get());
        } finally {
            showing = false;
        }
        setDisable(getItems().isEmpty());
    }

    @Override public void close() {
        overview.accounts().removeListener(accountListener);
        overview.selectedProperty().removeListener(selectedListener);
    }
}
