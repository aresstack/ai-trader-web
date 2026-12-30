package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings;
import com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings;
import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.setup.access.AccessState.Kind;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.KeePassAccess;
import javafx.application.Platform;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;

/**
 * "Anmeldung": whether the program logs in by itself and with which entry of KeePass, its browser and how long the
 * web session is kept, and on a sheet of their own the locators of the login page, which only matter when comdirect
 * changes it. KeePass itself is coupled on the page of the accesses.
 */
final class LoginPage extends SettingsPage {
    /** A key, its ring on the left. */
    private static final String KEY = "M8 7.5 A4.5 4.5 0 1 0 8 16.5 A4.5 4.5 0 1 0 8 7.5 Z M12.5 12 H21 V15.5 M17 12 V14.5";

    private final BrokerLoginSettings settings;
    private final Accesses accesses;
    private final KeePassAccess keePass;
    private final LoginLocatorSettings locatorSettings;
    /** What is in the way of an automatic login; a click removes it or leads to where it is removed. */
    private final Hyperlink lacking = new Hyperlink();
    private final ComboBox<String> entry = new ComboBox<>();
    private final CheckBox automatic = new CheckBox("Automatisch mit KeePass anmelden");
    private final BrowserChoiceBox browser = new BrowserChoiceBox(BrowserChoice.get());
    private final CheckBox headless = new CheckBox("Im Hintergrund ausführen (Headless)");
    private final CheckBox keepAlive = new CheckBox("Sitzung aktiv halten, solange AiTrader läuft");
    private final Spinner<Integer> keepAliveMinutes;
    private final LocatorFields locators;
    private final Subscription coupling;

    LoginPage(BrokerLoginSettings settings, Accesses accesses, LoginLocatorSettings locatorSettings) {
        super("login", "Anmeldung", KEY);
        this.settings = settings;
        this.accesses = accesses;
        this.keePass = accesses.keePass();
        this.locatorSettings = locatorSettings;
        locators = new LocatorFields(locatorSettings.load());

        lacking.setId("keepass-lacking");
        lacking.getStyleClass().add("settings-link");
        lacking.managedProperty().bind(lacking.visibleProperty());
        lacking.setOnAction(event -> {
            if (keePass.coupled()) accesses.worker().execute(keePass::check);
            else turnTo(AccessPage.ID);
        });
        entry.setId("keepass-entry");
        entry.setEditable(true);
        entry.setMaxWidth(360);
        entry.setPrefWidth(360);
        entry.setValue(settings.entryTitle());
        entry.setPromptText("KeePass-Eintrag auswählen oder eingeben");
        automatic.setId("login-automatic");
        automatic.setSelected(settings.automatic());
        headless.setId("login-headless");
        headless.setSelected(settings.headless());
        headless.disableProperty().bind(automatic.selectedProperty().not());
        keepAlive.setId("keep-alive");
        keepAlive.setSelected(settings.keepAlive());
        keepAliveMinutes = Controls.number(1, 9, settings.keepAliveMinutes(), 1);
        keepAliveMinutes.setId("keep-alive-minutes");
        keepAliveMinutes.disableProperty().bind(keepAlive.selectedProperty().not());

        sheet("Anmeldung");
        section("Automatische Anmeldung")
                .check(automatic, "Das Programm füllt Zugangsnummer und PIN aus deinem Eintrag in KeePass aus. Bestätige einen eventuellen "
                        + "Cookie-Dialog im Browser, falls er nicht automatisch geschlossen wird. Die photoTAN bleibt manuell.")
                .row("Eintrag für comdirect", entry)
                .wide(lacking);
        section("Browser")
                .row("Browser", "Er öffnet die Anmeldung und die Seiten des Informers, und unsichtbar rechnet in ihm der Python-Code "
                        + "des Forschungsberaters. Was nicht installiert ist, ist grau. Eine laufende Sitzung behält ihren Browser.", browser)
                .check(headless, "Der Browser der Anmeldung bleibt unsichtbar. Möglich ist das nur zusammen mit der "
                        + "automatischen Anmeldung.");
        section("Sitzung")
                .check(keepAlive, "comdirect beendet die Sitzung nach etwa zehn Minuten ohne Anfrage. AiTrader sendet dann in diesem "
                        + "Abstand eine Anfrage mit der angemeldeten Sitzung; die Verbindungsdiagnose protokolliert jede Antwort.")
                .row("Anfrage alle", keepAliveMinutes, new Label("Minuten"));

        sheet("Browser-Locatoren");
        locators.addTo(section("Felder der Anmeldeseite").help(
                "Leere Felder verwenden den angezeigten Standard. Änderungen gelten ab der nächsten Anmeldung."));

        automatic.selectedProperty().addListener((observable, before, enabled) -> {
            if (!enabled) headless.setSelected(false);
            update();
        });
        entry.getEditor().textProperty().addListener((observable, before, text) -> update());
        coupling = keePass.observe(() -> Platform.runLater(this::update));
        update();
    }

    /** KeePass is asked for its entries when the page is looked at, not whenever the settings open. */
    @Override protected void shown() {
        accesses.look();
    }

    @Override protected void closed() {
        coupling.close();
    }

    @Override protected void save() {
        var values = locators.values();
        settings.save(automatic.isSelected(), entry.getEditor().getText(), headless.isSelected());
        settings.saveKeepAlive(keepAlive.isSelected(), Controls.commit(keepAliveMinutes));
        browser.save();
        locatorSettings.save(values);
    }

    /** What is possible now: no automatic login without a coupling, and no entries to choose from while KeePass is closed. */
    private void update() {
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
        if (!automatic.isSelected()) problem("");
        else if (!coupled) problem("Automatische Anmeldung: Dafür muss KeePass gekoppelt sein.");
        else problem(entry.getEditor().getText().isBlank() ? "Automatische Anmeldung: Es fehlt der Eintrag aus KeePass." : "");
    }
}
