package demo.ui.fx.settings;

import com.aresstack.aitrader.adapter.browser.BrowserChoice;
import com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings;
import com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings;
import com.aresstack.aitrader.adapter.keepass.KeePassLoginVault;
import javafx.concurrent.Task;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.concurrent.Callable;

/**
 * "Anmeldung / KeePass": the coupling with KeePass, the automatic login, its browser and how long the web session
 * is kept, and on a sheet of their own the locators of the login page, which only matter when comdirect changes it.
 */
final class LoginPage extends SettingsPage {
    /** A key, its ring on the left. */
    private static final String KEY = "M8 7.5 A4.5 4.5 0 1 0 8 16.5 A4.5 4.5 0 1 0 8 7.5 Z M12.5 12 H21 V15.5 M17 12 V14.5";

    private final BrokerLoginSettings settings;
    private final KeePassLoginVault vault;
    private final LoginLocatorSettings locatorSettings;
    private final Label state = new Label();
    private final Button pair = new Button("Mit KeePass koppeln");
    private final Button refresh = new Button("Einträge laden");
    private final Button unpair = new Button("Entkoppeln");
    private final ComboBox<String> entry = new ComboBox<>();
    private final CheckBox automatic = new CheckBox("Automatisch mit KeePass anmelden");
    private final BrowserChoiceBox browser = new BrowserChoiceBox(BrowserChoice.get());
    private final CheckBox headless = new CheckBox("Im Hintergrund ausführen (Headless)");
    private final CheckBox keepAlive = new CheckBox("Sitzung aktiv halten, solange AiTrader läuft");
    private final Spinner<Integer> keepAliveMinutes;
    private final LocatorFields locators;
    private boolean loaded;

    LoginPage(BrokerLoginSettings settings, KeePassLoginVault vault, LoginLocatorSettings locatorSettings) {
        super("login", "Anmeldung / KeePass", KEY);
        this.settings = settings;
        this.vault = vault;
        this.locatorSettings = locatorSettings;
        locators = new LocatorFields(locatorSettings.load());

        state.setId("keepass-state");
        pair.setId("keepass-pair");
        refresh.setId("keepass-refresh");
        unpair.setId("keepass-unpair");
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
        state.setWrapText(true);
        state.setMinHeight(Region.USE_PREF_SIZE);
        section("KeePass").row("Kopplung", state).buttons(pair, refresh, unpair).row("Eintrag für comdirect", entry);
        section("Automatische Anmeldung")
                .check(automatic, "Wähle deinen comdirect-Eintrag. Bestätige einen eventuellen Cookie-Dialog im Browser, falls er "
                        + "nicht automatisch geschlossen wird. photoTAN bleibt manuell. Möglich ist das erst nach der Kopplung mit KeePass.");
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
        busyProperty().addListener((observable, before, busy) -> update());
        pair.setOnAction(event -> loadEntries(true));
        refresh.setOnAction(event -> loadEntries(false));
        unpair.setOnAction(event -> unpair());
        state.setText(vault.paired() ? "Gekoppelt" : "Nicht gekoppelt");
        update();
    }

    /** KeePass is asked for its entries when the page is first looked at, not whenever the settings open. */
    @Override protected void shown() {
        if (loaded || !vault.paired()) return;
        loadEntries(false);
    }

    @Override protected void save() {
        var values = locators.values();
        settings.save(automatic.isSelected(), entry.getEditor().getText(), headless.isSelected());
        settings.saveKeepAlive(keepAlive.isSelected(), Controls.commit(keepAliveMinutes));
        browser.save();
        locatorSettings.save(values);
    }

    private void unpair() {
        try {
            vault.unpair();
            automatic.setSelected(false);
            entry.getItems().clear();
            state.setText("Nicht gekoppelt");
        } catch (RuntimeException failure) {
            state.setText(failure.getMessage());
        }
        update();
    }

    private void loadEntries(boolean pairing) {
        loaded = true;
        busy(true);
        state.setText(pairing ? "Kopplung läuft …" : "KeePass-Einträge werden geladen …");
        Callable<List<String>> operation = pairing ? vault::pairAndListTitles : vault::listTitles;
        Task<List<String>> task = new Task<>() {
            @Override protected List<String> call() throws Exception {
                return operation.call();
            }
        };
        task.setOnSucceeded(event -> {
            // Filling the list must not replace what stands in the field.
            String chosen = entry.getEditor().getText();
            entry.getItems().setAll(task.getValue());
            entry.setValue(chosen);
            entry.getEditor().setText(chosen);
            state.setText("Gekoppelt · " + task.getValue().size() + " Einträge verfügbar");
            busy(false);
        });
        task.setOnFailed(event -> {
            state.setText(task.getException().getMessage());
            busy(false);
        });
        Thread.ofVirtual().name("keepass-entries").start(task);
    }

    /** What is possible now: nothing while KeePass is being asked, and no automatic login without a coupling. */
    private void update() {
        boolean busy = busyProperty().get();
        boolean paired = vault.paired();
        pair.setDisable(busy);
        refresh.setDisable(busy || !paired);
        unpair.setDisable(busy || !paired);
        entry.setDisable(busy);
        // Switched on without a coupling, it can still be switched off.
        automatic.setDisable(!paired && !automatic.isSelected());
        if (!automatic.isSelected()) problem("");
        else if (!paired) problem("Automatische Anmeldung: bitte zuerst mit KeePass koppeln.");
        else problem(entry.getEditor().getText().isBlank() ? "Automatische Anmeldung: KeePass-Eintrag angeben." : "");
    }
}
