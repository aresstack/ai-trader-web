package demo.ui.fx.connection;

import com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings;
import com.aresstack.aitrader.adapter.keepass.KeePassLoginVault;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import java.util.List;
import java.util.concurrent.Callable;

public final class LoginSettingsDialog {
    private final BrokerLoginSettings settings;
    private final KeePassLoginVault vault;
    private final com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings locatorSettings;

    public LoginSettingsDialog(BrokerLoginSettings settings, KeePassLoginVault vault, com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings locatorSettings) {
        this.settings = settings;
        this.vault = vault;
        this.locatorSettings = locatorSettings;
    }

    public void show(Window owner) {
        new SettingsView(owner).show();
    }

    private final class SettingsView {
        private final Dialog<Void> dialog = new Dialog<>();
        private final LoginLocatorPane locators = new LoginLocatorPane(locatorSettings.load());
        private final CheckBox automatic = new CheckBox("Automatisch mit KeePass anmelden");
        private final CheckBox headless = new CheckBox("Browser im Hintergrund ausführen (Headless)");
        private final ComboBox<String> entry = new ComboBox<>();
        private final Label state = new Label();
        private final TextField preferredExchange = new TextField(demo.ui.fx.SelectionDefaults.preferredExchange());
        private final CheckBox keepAlive = new CheckBox("Sitzung aktiv halten, solange AiTrader läuft");
        private final Spinner<Integer> keepAliveMinutes = new Spinner<>(1, 9, 4);
        private final Spinner<Integer> informerDays = new Spinner<>(0, 365, 7);
        private final Button pair = new Button("Mit KeePass koppeln");
        private final Button refresh = new Button("Einträge laden");
        private final Button unpair = new Button("Entkoppeln");
        private final ButtonType save = new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);
        private final javafx.scene.Node saveButton;
        private final javafx.scene.Node cancelButton;

        SettingsView(Window owner) {
            dialog.initOwner(owner);
            demo.ui.fx.ui.Dialogs.decorate(dialog);
            dialog.setTitle("Einstellungen");
            automatic.setSelected(settings.automatic());
            headless.setSelected(settings.headless());
            headless.disableProperty().bind(automatic.selectedProperty().not());
            headless.setPadding(new Insets(0, 0, 0, 22));
            automatic.selectedProperty().addListener((observable, oldValue, enabled) -> {
                if (!enabled) headless.setSelected(false);
            });
            entry.setEditable(true);
            entry.setMaxWidth(Double.MAX_VALUE);
            entry.setValue(settings.entryTitle());
            entry.setPromptText("KeePass-Eintrag auswählen oder eingeben");
            Label help = new Label("Wähle deinen comdirect-Eintrag. Bestätige einen eventuellen Cookie-Dialog "
                    + "im Browser, falls er nicht automatisch geschlossen wird. photoTAN bleibt manuell.");
            help.setWrapText(true);
            help.setMaxWidth(480);
            keepAlive.setSelected(settings.keepAlive());
            keepAliveMinutes.getValueFactory().setValue(settings.keepAliveMinutes());
            keepAliveMinutes.setPrefWidth(70);
            keepAliveMinutes.disableProperty().bind(keepAlive.selectedProperty().not());
            Label keepAliveHelp = new Label("comdirect beendet die Sitzung nach etwa zehn Minuten ohne Anfrage. "
                    + "AiTrader sendet dann in diesem Abstand eine Anfrage mit der angemeldeten Sitzung; "
                    + "die Verbindungsdiagnose protokolliert jede Antwort.");
            keepAliveHelp.setWrapText(true);
            keepAliveHelp.setMaxWidth(480);
            HBox keepAliveRow = new HBox(8, keepAlive, new Label("alle"), keepAliveMinutes, new Label("Minuten"));
            keepAliveRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            informerDays.getValueFactory().setValue(settings.informerRefreshDays());
            informerDays.setPrefWidth(70);
            HBox informerRow = new HBox(8, new Label("Fundamentaldaten und Analysten automatisch aktualisieren, wenn älter als"),
                    informerDays, new Label("Tage"));
            informerRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            Label informerHelp = new Label("0 = nur manuell über das Aktualisieren-Symbol im Panel. Jede Erhebung wird als eigener "
                    + "Schnappschuss abgelegt, ältere bleiben vergleichbar.");
            informerHelp.setWrapText(true);
            informerHelp.setMaxWidth(480);
            VBox content = new VBox(10, new Label("Anmeldung / KeePass"), help, automatic, headless,
                    new Label("KeePass-Eintrag"), entry, new HBox(8, pair, refresh, unpair), state,
                    new Separator(), new Label("Verbindung"), keepAliveRow, keepAliveHelp,
                    new Separator(), new Label("Informer"), informerRow, informerHelp);
            content.setPadding(new Insets(12));
            Label exchangeHelp = new Label("Bevorzugte Börsenkennung, z. B. FRA für Frankfurt. Ist der Platz nicht verfügbar, wird der erste verfügbare Handelsplatz gewählt. Leer lässt immer den ersten wählen.");
            exchangeHelp.setWrapText(true);
            VBox trading = new VBox(10, new Label("Bevorzugter Handelsplatz"), preferredExchange, exchangeHelp);
            trading.setPadding(new Insets(12));
            VBox appearance = new VBox(10, new Label("Thema"), themeChoice());
            appearance.setPadding(new Insets(12));
            TabPane tabs = new TabPane(new Tab("Anmeldung / KeePass", content),
                    new Tab("Handelsplatz", trading), new Tab("Darstellung", appearance),
                    new Tab("Browser-Locatoren", locators));
            tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
            tabs.setPrefWidth(620);
            dialog.getDialogPane().setContent(tabs);
            dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
            saveButton = dialog.getDialogPane().lookupButton(save);
            cancelButton = dialog.getDialogPane().lookupButton(ButtonType.CANCEL);
            configureActions();
            updateButtons(false);
            state.setText(vault.paired() ? "Kopplung gespeichert" : "Nicht gekoppelt");
        }

        void show() {
            if (vault.paired()) loadEntries(false);
            dialog.showAndWait();
        }

        /** Radio buttons per theme; switching applies at once to every open window and is remembered. */
        private VBox themeChoice() {
            ToggleGroup group = new ToggleGroup();
            VBox box = new VBox(6);
            for (demo.ui.fx.Theme theme : demo.ui.fx.Theme.values()) {
                RadioButton button = new RadioButton(theme.label());
                button.setToggleGroup(group);
                button.setSelected(demo.ui.fx.theme.ThemeManager.get().theme() == theme);
                button.setOnAction(event -> demo.ui.fx.theme.ThemeManager.get().select(theme));
                box.getChildren().add(button);
            }
            return box;
        }

        private void configureActions() {
            pair.setOnAction(event -> loadEntries(true));
            refresh.setOnAction(event -> loadEntries(false));
            unpair.setOnAction(event -> {
                try {
                    vault.unpair();
                    automatic.setSelected(false);
                    entry.getItems().clear();
                    state.setText("Nicht gekoppelt");
                    updateButtons(false);
                } catch (RuntimeException failure) {
                    state.setText(failure.getMessage());
                }
            });
            saveButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
                try {
                    if (automatic.isSelected() && !vault.paired()) {
                        throw new IllegalStateException("Bitte zuerst mit KeePass koppeln.");
                    }
                    var values = locators.values();
                    settings.save(automatic.isSelected(), entry.getEditor().getText(), headless.isSelected());
                    settings.saveKeepAlive(keepAlive.isSelected(), keepAliveMinutes.getValue());
                    settings.saveInformerRefreshDays(informerDays.getValue());
                    locatorSettings.save(values);
                    demo.ui.fx.SelectionDefaults.setPreferredExchange(preferredExchange.getText());
                } catch (RuntimeException failure) {
                    state.setText(failure.getMessage());
                    event.consume();
                }
            });
        }

        private void loadEntries(boolean pairing) {
            updateButtons(true);
            state.setText(pairing ? "Kopplung läuft …" : "KeePass-Einträge werden geladen …");
            Callable<List<String>> operation = pairing ? vault::pairAndListTitles : vault::listTitles;
            Task<List<String>> task = new Task<>() {
                @Override protected List<String> call() throws Exception { return operation.call(); }
            };
            task.setOnSucceeded(event -> {
                String previous = entry.getEditor().getText();
                entry.getItems().setAll(task.getValue());
                entry.setValue(previous);
                entry.getEditor().setText(previous);
                state.setText("Gekoppelt · " + task.getValue().size() + " Einträge verfügbar");
                updateButtons(false);
            });
            task.setOnFailed(event -> {
                state.setText(task.getException().getMessage());
                updateButtons(false);
            });
            Thread.ofVirtual().name("keepass-entries").start(task);
        }

        private void updateButtons(boolean busy) {
            boolean paired = vault.paired();
            pair.setDisable(busy);
            refresh.setDisable(busy || !paired);
            unpair.setDisable(busy || !paired);
            entry.setDisable(busy);
            saveButton.setDisable(busy);
            cancelButton.setDisable(busy);
        }
    }
}
