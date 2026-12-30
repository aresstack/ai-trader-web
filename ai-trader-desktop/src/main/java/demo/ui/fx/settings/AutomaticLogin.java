package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings;
import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.setup.access.AccessState.Kind;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.KeePassAccess;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;

/**
 * The card that says whether the program logs in to comdirect by itself, and with which entry of KeePass. The settings
 * and the setup show the same one.
 */
final class AutomaticLogin {
    private final BrokerLoginSettings settings;
    private final Accesses accesses;
    private final KeePassAccess keePass;
    private final Runnable changed;
    private final CheckBox automatic = new CheckBox("Automatisch mit KeePass anmelden");
    private final ComboBox<String> entry = new ComboBox<>();
    /** What is in the way of an automatic login; a click removes it or leads to where it is removed. */
    private final Hyperlink lacking = new Hyperlink();
    private final Subscription coupling;

    /**
     * @param couple  leads to where KeePass is coupled
     * @param changed called whenever {@link #problem()} may say something else
     */
    AutomaticLogin(BrokerLoginSettings settings, Accesses accesses, Runnable couple, Runnable changed) {
        this.settings = settings;
        this.accesses = accesses;
        this.keePass = accesses.keePass();
        this.changed = changed;
        lacking.setId("keepass-lacking");
        lacking.getStyleClass().add("settings-link");
        lacking.managedProperty().bind(lacking.visibleProperty());
        lacking.setOnAction(event -> {
            if (keePass.coupled()) accesses.worker().execute(keePass::check);
            else couple.run();
        });
        entry.setId("keepass-entry");
        entry.setEditable(true);
        entry.setMaxWidth(360);
        entry.setPrefWidth(360);
        entry.setValue(settings.entryTitle());
        entry.setPromptText("KeePass-Eintrag auswählen oder eingeben");
        automatic.setId("login-automatic");
        automatic.setSelected(settings.automatic());
        automatic.selectedProperty().addListener((observable, before, enabled) -> update());
        entry.getEditor().textProperty().addListener((observable, before, text) -> update());
        coupling = keePass.observe(() -> Platform.runLater(this::update));
        show();
    }

    void addTo(SettingsSection card) {
        card.check(automatic, "Das Programm füllt Zugangsnummer und PIN aus deinem Eintrag in KeePass aus. Bestätige einen eventuellen "
                        + "Cookie-Dialog im Browser, falls er nicht automatisch geschlossen wird. Die photoTAN bleibt manuell.")
                .row("Eintrag für comdirect", entry)
                .wide(lacking);
    }

    BooleanProperty on() {
        return automatic.selectedProperty();
    }

    /** Why it cannot be kept as it stands; empty when it can. */
    String problem() {
        if (!automatic.isSelected()) return "";
        if (!keePass.coupled()) return "Automatische Anmeldung: Dafür muss KeePass gekoppelt sein.";
        return entry.getEditor().getText().isBlank() ? "Automatische Anmeldung: Es fehlt der Eintrag aus KeePass." : "";
    }

    /** @param headless whether the browser of the login stays out of sight, which only an automatic one can */
    void save(boolean headless) {
        settings.save(automatic.isSelected(), entry.getEditor().getText(), headless && automatic.isSelected());
    }

    void close() {
        coupling.close();
    }

    private void update() {
        show();
        changed.run();
    }

    /** What is possible now: no automatic login without a coupling, and no entries to choose from while KeePass is closed. */
    private void show() {
        boolean coupled = keePass.coupled();
        if (!entry.getItems().equals(keePass.titles())) {
            // Filling the list must not replace what stands in the field.
            String chosen = entry.getEditor().getText();
            entry.getItems().setAll(keePass.titles());
            entry.setValue(chosen);
            entry.getEditor().setText(chosen);
        }
        Kind kind = keePass.state().kind();
        if (!coupled) lacking.setText("Dafür muss KeePass gekoppelt sein");
        else if (kind == Kind.CLOSED) lacking.setText("KeePass ist geschlossen, darum fehlen die Einträge. Erneut prüfen");
        // While it is asked, the line stays as it is.
        if (kind != Kind.CHECKING || !coupled) lacking.setVisible(!coupled || kind == Kind.CLOSED);
        // Switched on without a coupling, it can still be switched off.
        automatic.setDisable(!coupled && !automatic.isSelected());
        entry.setDisable(!coupled);
    }
}
