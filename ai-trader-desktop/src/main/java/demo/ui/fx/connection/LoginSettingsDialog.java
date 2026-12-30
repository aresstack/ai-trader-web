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
    private com.aresstack.aitrader.application.shortcut.Shortcuts shortcuts;

    public LoginSettingsDialog(BrokerLoginSettings settings, KeePassLoginVault vault, com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings locatorSettings) {
        this.settings = settings;
        this.vault = vault;
        this.locatorSettings = locatorSettings;
    }

    private com.aresstack.aitrader.application.profiles.IndicatorProfiles indicatorProfiles;
    private com.aresstack.aitrader.application.defaults.Defaults defaults;

    /** The venue and chart defaults the settings edit; without it the chart venue preselection is not offered. */
    public void setDefaults(com.aresstack.aitrader.application.defaults.Defaults value) {
        defaults = value;
    }

    /** Offer the default indicator profile for new charts in the appearance tab. */
    public void setIndicatorProfiles(com.aresstack.aitrader.application.profiles.IndicatorProfiles profiles) {
        indicatorProfiles = profiles;
    }

    /** Adds the "Tastenkombinationen" tab; without it the dialog leaves key bindings alone. */
    public LoginSettingsDialog withShortcuts(com.aresstack.aitrader.application.shortcut.Shortcuts value) {
        shortcuts = value;
        return this;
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
        private final CheckBox chartVenue = new CheckBox("Im Chart beim Öffnen eines Instruments den liquidesten Handelsplatz vorwählen");
        private final TextField chartExchanges = new TextField();
        private final Spinner<Integer> keepAliveMinutes = new Spinner<>(1, 9, 4);
        private final Spinner<Integer> informerDays = new Spinner<>(0, 365, 7);
        private final ComboBox<com.aresstack.aitrader.application.workspace.SnapLayout> snapLayout = new ComboBox<>();
        private final Spinner<Integer> snapRows = new Spinner<>(1, 6, 2);
        private final Spinner<Integer> snapColumns = new Spinner<>(1, 6, 2);
        private final Spinner<Integer> snapGap = new Spinner<>(0, demo.ui.fx.window.SnapSettings.MAX_GAP, demo.ui.fx.window.SnapSettings.DEFAULT_GAP);
        private final Button pair = new Button("Mit KeePass koppeln");
        private final Button refresh = new Button("Einträge laden");
        private final Button unpair = new Button("Entkoppeln");
        private final ButtonType save = new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);
        private final javafx.scene.Node saveButton;
        private final javafx.scene.Node cancelButton;
        private final demo.ui.fx.shortcut.ShortcutSettingsPane keys =
                shortcuts == null ? null : new demo.ui.fx.shortcut.ShortcutSettingsPane(shortcuts);
        private final Tab keysTab = keys == null ? null : new Tab("Tastenkombinationen", keys);
        private TabPane tabs;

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
            Button timeframes = new Button("Zeiträume und Farben …");
            timeframes.setOnAction(event -> demo.ui.fx.timeframe.TimeframePreferencesDialog.show(dialog.getDialogPane().getScene().getWindow()));
            Label timeframesHelp = new Label("Welche Zeiträume die Multi-Timeframe-Analyse lädt und in welchen Farben; gilt sofort für alle "
                    + "offenen Panels. Standard ist die eingebaute Leiter 8J bis 1T.");
            timeframesHelp.setWrapText(true);
            timeframesHelp.setMaxWidth(480);
            HBox timeframesRow = new HBox(8, timeframes);
            timeframesRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            // Finder defaults are saved from a search tab; here they are listed and can be dropped.
            javafx.scene.layout.VBox finderDefaults = new javafx.scene.layout.VBox(4);
            Runnable listDefaults = () -> {
                finderDefaults.getChildren().clear();
                var stored = demo.ui.fx.informer.FinderDefaults.get().all();
                if (stored.isEmpty()) {
                    Label none = new Label("Keine Standardkriterien gespeichert. Im Finder: ⋯ → „Aktuelle Kriterien als Standard speichern“.");
                    none.setWrapText(true);
                    none.setMaxWidth(480);
                    finderDefaults.getChildren().add(none);
                }
                stored.forEach((key, criteria) -> {
                    StringBuilder text = new StringBuilder(demo.ui.fx.informer.FinderDefaults.describe(key)).append(": ");
                    criteria.forEach((name, value) -> text.append(name).append(" = ").append(value).append("; "));
                    Label line = new Label(text.toString());
                    line.setWrapText(true);
                    line.setMaxWidth(400);
                    Button drop = new Button("Entfernen");
                    drop.setOnAction(event -> {
                        int slash = key.indexOf('/');
                        demo.ui.fx.informer.FinderDefaults.get().clear(
                                com.aresstack.aitrader.domain.finder.FinderKind.valueOf(key.substring(0, slash)), key.substring(slash + 1));
                    });
                    HBox row = new HBox(8, line, drop);
                    row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                    HBox.setHgrow(line, javafx.scene.layout.Priority.ALWAYS);
                    finderDefaults.getChildren().add(row);
                });
            };
            listDefaults.run();
            var finderSubscription = demo.ui.fx.informer.FinderDefaults.get().onChange(ignored -> javafx.application.Platform.runLater(listDefaults));
            dialog.setOnHidden(event -> finderSubscription.close());
            Label finderHelp = new Label("Standardkriterien je Finder und Zertifikatetyp, z. B. Emittent oder Restlaufzeit; jede neue Suche "
                    + "startet damit.");
            finderHelp.setWrapText(true);
            finderHelp.setMaxWidth(480);
            demo.ui.fx.window.SnapSettings snap = demo.ui.fx.window.SnapSettings.get();
            snapLayout.getItems().setAll(snap.layouts());
            snapLayout.setConverter(new javafx.util.StringConverter<>() {
                @Override public String toString(com.aresstack.aitrader.application.workspace.SnapLayout layout) { return layout == null ? "" : layout.name(); }
                @Override public com.aresstack.aitrader.application.workspace.SnapLayout fromString(String text) { return null; }
            });
            snapLayout.setValue(snap.layout(snap.defaultLayoutId()));
            snapRows.getValueFactory().setValue(snap.customRows());
            snapColumns.getValueFactory().setValue(snap.customColumns());
            snapRows.setPrefWidth(64);
            snapColumns.setPrefWidth(64);
            snapGap.getValueFactory().setValue(snap.gap());
            snapGap.setPrefWidth(72);
            snapGap.setId("snap-gap");
            HBox snapRow = new HBox(8, new Label("Standardraster"), snapLayout, new Label("Individuell:"), snapRows, new Label("Zeilen ×"),
                    snapColumns, new Label("Spalten"));
            snapRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            HBox snapGapRow = new HBox(8, new Label("Abstand zwischen Fenstern"), snapGap, new Label("px (0: Fenster berühren sich)"));
            snapGapRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            Label snapHelp = new Label("Ein Fenster am Titel ziehen und dabei die zweite Maustaste klicken: das Raster erscheint und bleibt, "
                    + "ein weiterer Klick blendet es aus; die Zielzone wird hervorgehoben, beim Loslassen rastet das Fenster ein. "
                    + "Je Perspektive lässt sich ein anderes Raster im Menü ☰ → Panel öffnen → Fensterraster wählen.");
            snapHelp.setWrapText(true);
            snapHelp.setMaxWidth(480);
            VBox content = new VBox(10, new Label("Anmeldung / KeePass"), help, automatic, headless,
                    new Label("KeePass-Eintrag"), entry, new HBox(8, pair, refresh, unpair), state,
                    new Separator(), new Label("Verbindung"), keepAliveRow, keepAliveHelp,
                    new Separator(), new Label("Informer"), informerRow, informerHelp,
                    new Separator(), new Label("Multi-Timeframe"), timeframesRow, timeframesHelp,
                    new Separator(), new Label("Derivate-Finder"), finderDefaults, finderHelp,
                    new Separator(), new Label("Fensterraster"), snapRow, snapGapRow, snapHelp);
            content.setPadding(new Insets(12));
            Label exchangeHelp = new Label("Bevorzugte Börsenkennung, z. B. FRA für Frankfurt. Ist der Platz nicht verfügbar, wird der erste verfügbare Handelsplatz gewählt. Leer lässt immer den ersten wählen.");
            exchangeHelp.setWrapText(true);
            var policy = defaults == null ? null : defaults.policy();
            chartVenue.setSelected(policy == null || policy.preselectChartVenue());
            chartVenue.setId("chart-venue-preselect");
            chartExchanges.setText(String.join(", ", policy == null
                    ? com.aresstack.aitrader.application.defaults.SelectionPolicy.DEFAULT_CHART_EXCHANGES : policy.chartExchanges()));
            chartExchanges.setPrefWidth(160);
            chartExchanges.disableProperty().bind(chartVenue.selectedProperty().not());
            HBox chartVenueRow = new HBox(8, new Label("Reihenfolge der Kennungen"), chartExchanges);
            chartVenueRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            Label chartVenueHelp = new Label("Nur das Handelsplatz-Dropdown des Charts: Beim Öffnen eines Instruments steht der erste "
                    + "verfügbare Platz dieser Liste vorgewählt darin (XTR = Xetra, TDG = Tradegate), damit Kerzen und Volumen durchgängig sind. "
                    + "Eine Änderung von Hand im Dropdown bleibt bestehen; andere Fenster und Orders behalten ihren Handelsplatz. "
                    + "Abgeschaltet übernimmt der Chart den Handelsplatz der Auswahl.");
            chartVenueHelp.setWrapText(true);
            chartVenueHelp.setMaxWidth(480);
            VBox trading = new VBox(10, new Label("Bevorzugter Handelsplatz"), preferredExchange, exchangeHelp,
                    new Separator(), new Label("Chart"), chartVenue, chartVenueRow, chartVenueHelp);
            trading.setPadding(new Insets(12));
            VBox appearance = new VBox(10, new Label("Thema"), themeChoice());
            appearance.getChildren().addAll(new Separator(), tooltipDelayChoice(), new Separator(), searchFieldChoice());
            if (indicatorProfiles != null) appearance.getChildren().addAll(new Separator(), defaultProfileChoice());
            appearance.setPadding(new Insets(12));
            tabs = new TabPane(new Tab("Anmeldung / KeePass", content),
                    new Tab("Handelsplatz", trading), new Tab("Darstellung", appearance),
                    new Tab("Ton", soundDevice()),
                    new Tab("Berater", advisorRights()), new Tab("Browser-Locatoren", locators));
            if (keysTab != null) tabs.getTabs().add(keysTab);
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

        /** Default indicator profile for newly opened charts; applies at once like the theme. */
        private VBox defaultProfileChoice() {
            ComboBox<String> choice = new ComboBox<>();
            choice.setId("default-indicator-profile");
            Label feedback = new Label();
            feedback.setWrapText(true);
            Label help = new Label("Neue Charts starten mit den Indikatoren dieses Profils. Profile legst du im "
                    + "Indikator-Popup eines Charts an; bestehende Charts bleiben unverändert.");
            help.setWrapText(true);
            help.setMaxWidth(480);
            try {
                var set = indicatorProfiles.snapshot();
                List<String> ids = new java.util.ArrayList<>();
                ids.add("");
                set.profiles().forEach(profile -> ids.add(profile.id()));
                choice.getItems().setAll(ids);
                choice.setConverter(new javafx.util.StringConverter<>() {
                    @Override public String toString(String id) {
                        if (id == null || id.isEmpty()) return "Kein Standardprofil";
                        return set.find(id).map(profile -> profile.name()).orElse(id);
                    }
                    @Override public String fromString(String text) { return null; }
                });
                choice.setValue(set.defaultId() == null ? "" : set.defaultId());
                choice.valueProperty().addListener((observable, oldValue, id) -> {
                    try {
                        indicatorProfiles.setDefault(id == null || id.isEmpty() ? null : id);
                        feedback.setText("");
                    } catch (RuntimeException failure) {
                        feedback.setText(failure.getMessage());
                    }
                });
            } catch (RuntimeException failure) {
                choice.setDisable(true);
                feedback.setText(failure.getMessage());
            }
            return new VBox(6, new Label("Standard-Indikatorprofil für neue Charts"), choice, help, feedback);
        }

        /** The device the application plays on; applies at once, answered with a bell stroke while sounds are on. */
        private VBox soundDevice() {
            demo.ui.fx.sound.SoundDevice setting = demo.ui.fx.sound.SoundDevice.get();
            boolean windows = System.getProperty("os.name", "").startsWith("Windows");
            String standard = windows ? "Windows-Standardgerät" : "Standardgerät";
            ComboBox<String> device = new ComboBox<>();
            device.setId("sound-device");
            device.getItems().add("");
            device.getItems().addAll(setting.available());
            boolean missing = setting.missing();
            if (missing) device.getItems().add(setting.chosen());
            device.setConverter(new javafx.util.StringConverter<String>() {
                @Override public String toString(String name) {
                    if (name == null || name.isEmpty()) return standard;
                    return missing && name.equals(setting.chosen()) && setting.missing()
                            ? name + " (fehlt, es spielt das " + standard + ")" : name;
                }
                @Override public String fromString(String text) { return null; }
            });
            device.setValue(setting.chosen());
            device.setTooltip(new javafx.scene.control.Tooltip("Hier spielen Glocke, Börsenmusik und die Stimme der Berater.\n"
                    + "Mit dem " + standard + " folgt der Ton dem Gerät, das im Betriebssystem gewählt ist.\n"
                    + "Nach der Wahl schlägt die Glocke einmal, wenn die Töne an der Uhr eingeschaltet sind."));
            device.valueProperty().addListener((observable, before, name) -> {
                setting.choose(name);
                if (demo.ui.fx.sound.SoundSwitch.get().on()) demo.ui.fx.header.BellSound.strike();
            });
            HBox row = new HBox(8, new Label("Ausgabegerät"), device);
            row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            VBox box = new VBox(10, row);
            box.setPadding(new Insets(12));
            return box;
        }

        /** What advisors may take away in the user's windows; applies at once. */
        private VBox advisorRights() {
            ComboBox<demo.ui.fx.present.AdvisorRights.Level> erase = new ComboBox<>();
            erase.setId("advisor-erase-drawings");
            erase.getItems().setAll(demo.ui.fx.present.AdvisorRights.Level.values());
            erase.setValue(demo.ui.fx.present.AdvisorRights.eraseUserDrawings());
            erase.setTooltip(new javafx.scene.control.Tooltip("Ob ein Berater Zeichnungen löschen darf, die du im Chart gemacht hast.\n"
                    + "Zeichnen, Muster hervorheben, Indikatoren ein- und ausblenden und seine eigenen Zeichnungen "
                    + "wieder wegnehmen darf er immer."));
            erase.valueProperty().addListener((observable, before, level) -> demo.ui.fx.present.AdvisorRights.setEraseUserDrawings(level));
            HBox row = new HBox(8, new Label("Meine Zeichnungen löschen"), erase);
            row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            VBox box = new VBox(10, row);
            box.setPadding(new Insets(12));
            return box;
        }

        /** How long the mouse rests before a tooltip appears; applies at once like the theme. */
        private VBox tooltipDelayChoice() {
            demo.ui.fx.ui.TooltipDelay delay = demo.ui.fx.ui.TooltipDelay.get();
            Spinner<Integer> millis = new Spinner<>(0, demo.ui.fx.ui.TooltipDelay.MAX_MILLIS, delay.millis(), 50);
            millis.setId("tooltip-delay");
            millis.setEditable(true);
            millis.setPrefWidth(90);
            millis.setTooltip(new javafx.scene.control.Tooltip("So lange ruht die Maus auf einem Element, bevor sein Tooltip "
                    + "erscheint. 0 zeigt ihn sofort. Standard: " + demo.ui.fx.ui.TooltipDelay.DEFAULT_MILLIS + " ms."));
            millis.valueProperty().addListener((observable, before, value) -> {
                if (value != null) delay.set(value);
            });
            // A typed number counts as soon as the field is left, not only after Enter.
            millis.focusedProperty().addListener((observable, before, focused) -> {
                if (focused) return;
                try {
                    millis.getValueFactory().setValue(Integer.parseInt(millis.getEditor().getText().strip()));
                } catch (NumberFormatException e) {
                    millis.getEditor().setText(String.valueOf(millis.getValue()));
                }
            });
            HBox row = new HBox(8, millis, new Label("ms"));
            row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            return new VBox(6, new Label("Tooltips erscheinen nach"), row);
        }

        /** Whether the search in the title bar grows while it is used; applies at once. */
        private CheckBox searchFieldChoice() {
            demo.ui.fx.shell.SearchFieldWidth width = demo.ui.fx.shell.SearchFieldWidth.get();
            CheckBox grows = new CheckBox("Suchfeld beim Reinklicken verbreitern");
            grows.setId("search-field-grows");
            grows.setSelected(width.grows());
            grows.setTooltip(new javafx.scene.control.Tooltip("Ohne Haken behält das Suchfeld oben rechts immer dieselbe Breite.\n"
                    + "Die Breite wird am linken Rand des Suchfelds gezogen."));
            grows.selectedProperty().addListener((observable, before, selected) -> width.setGrows(selected));
            return grows;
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
                    if (keys != null && !keys.problems().isEmpty()) {
                        // Conflicts are listed in the tab itself; keep the dialog open there.
                        tabs.getSelectionModel().select(keysTab);
                        event.consume();
                        return;
                    }
                    var values = locators.values();
                    settings.save(automatic.isSelected(), entry.getEditor().getText(), headless.isSelected());
                    settings.saveKeepAlive(keepAlive.isSelected(), keepAliveMinutes.getValue());
                    settings.saveInformerRefreshDays(informerDays.getValue());
                    demo.ui.fx.window.SnapSettings.get().setDefault(snapLayout.getValue() == null ? null : snapLayout.getValue().id(),
                            snapRows.getValue(), snapColumns.getValue(), snapGap.getValue());
                    locatorSettings.save(values);
                    demo.ui.fx.SelectionDefaults.setPreferredExchange(preferredExchange.getText());
                    if (defaults != null) {
                        List<String> exchanges = java.util.Arrays.stream(chartExchanges.getText().split("[,;\s]+"))
                                .map(String::strip).filter(text -> !text.isEmpty()).map(text -> text.toUpperCase(java.util.Locale.ROOT)).toList();
                        defaults.update(defaults.policy().withChartVenuePreselection(chartVenue.isSelected(), exchanges));
                    }
                    if (keys != null) keys.commit();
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
