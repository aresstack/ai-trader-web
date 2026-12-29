package demo.ui.fx.assistant;

import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel;
import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel.Access;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.SearchableChoice;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;

/**
 * Where the user chooses the advisors' language models. Everything that can be looked up is: the KeePass entries
 * are offered as a list, as in the login settings; choosing one shows at once whether it holds a key; the models
 * are asked from the service as soon as the dialog opens, and empty fields are filled with the recommended
 * ones. A model list is long, so opening it turns its field into a search, and the models marked with the star
 * stand first in both lists; until a star was clicked these are the recommended ones. With an entry called "OpenRouter" the dialog is ready to be confirmed.
 * KeePass and the service are asked off the UI thread; the dialog stays open until the choice is stored, so a
 * failure is seen where it can be corrected. A key is not typed here: it is the password of the KeePass entry.
 */
public final class ModelSettingsDialog {
    private static final String KEY_PRESENT = "••••••••••••  (aus KeePass gelesen)";

    private ModelSettingsDialog() {
    }

    public static Dialog<ButtonType> show(ModelSettings settings, Window owner) {
        return show(settings, owner, null);
    }

    /**
     * @param voices opens the choice of the advisors' voices, or null when there is none in this run
     * @return the dialog, which is showing
     */
    public static Dialog<ButtonType> show(ModelSettings settings, Window owner, Runnable voices) {
        ModelSettings.Choice current = settings.get();
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Sprachmodelle der Berater");
        // What the service is, what the two models do and that use can cost money: on demand, behind the info sign.
        Label info = new Label();
        info.setId("model-info");
        info.setGraphic(demo.ui.fx.toolwindow.Icons.of(demo.ui.fx.toolwindow.Icons.INFO, 14));
        javafx.scene.control.Tooltip about = new javafx.scene.control.Tooltip(
                "Die Berater antworten über einen Dienst, der das OpenAI-Protokoll spricht, zum Beispiel "
                + "OpenRouter oder ein lokales Ollama (http://localhost:11434/v1). Ein schnelles Modell führt das "
                + "Gespräch, ein großes erledigt gründliche Arbeit. Der Schlüssel ist das Passwort des gewählten "
                + "KeePass-Eintrags und wird nur an die Adresse des Dienstes gesendet. Die Nutzung kann Geld kosten.");
        about.setWrapText(true);
        about.setMaxWidth(420);
        about.setShowDuration(javafx.util.Duration.seconds(40));
        info.setTooltip(about);
        HBox addressLabel = new HBox(6, new Label("Adresse des Dienstes"), info);
        addressLabel.setAlignment(Pos.CENTER_LEFT);
        TextField address = new TextField(current.address());
        address.setId("model-address");
        ComboBox<String> entry = new ComboBox<>();
        entry.setId("model-keepass-entry");
        entry.setEditable(true);
        entry.setMaxWidth(Double.MAX_VALUE);
        entry.getEditor().setText(current.entry());
        // The button asks the service, so it stands beside the service's address.
        HBox.setHgrow(address, Priority.ALWAYS);
        Button reload = new Button("Modelle neu laden");
        reload.setTooltip(new javafx.scene.control.Tooltip(
                "Fragt den Dienst erneut nach seinen Modellen und liest dabei die KeePass-Einträge neu"));
        HBox addressRow = new HBox(6, address, reload);
        addressRow.setAlignment(Pos.CENTER_LEFT);
        TextField key = new TextField();
        key.setId("model-key-state");
        key.setEditable(false);
        key.setFocusTraversable(false);
        // As long as the entry holds no key, the page on which the service hands one out is one click away.
        javafx.scene.control.Hyperlink keyPage = demo.ui.fx.ui.KeyPage.link();
        keyPage.setId("model-key-page");
        keyPage.setMaxWidth(520);
        SearchableChoice model = models("model-name", current.model());
        SearchableChoice work = models("model-work-name", current.workModel());
        CheckBox outside = new CheckBox("Forschungsberater: die Arbeit an Claude übergeben");
        outside.setId("model-outside-research");
        outside.setSelected(current.outsideResearch());
        outside.setTooltip(new javafx.scene.control.Tooltip("Alles, was du dem Forschungsberater sagst, geht an Claude; das schnelle "
                + "Modell sagt nur einen Satz dazwischen. Claude holt es über die Werkzeuge des Programms ab. Claude antwortet nur, solange er im Chat gerade "
                + "arbeitet; antwortet er nicht, sagt der Berater das."));
        Label status = new Label();
        status.getStyleClass().add("model-settings-status");
        status.setWrapText(true);
        status.setMaxWidth(520);
        // A star marks a model for both lists and is kept at once, whether the dialog is confirmed or not.
        java.util.function.Consumer<java.util.Set<String>> marked = names -> {
            model.setFavourites(names);
            work.setFavourites(names);
            background("advisor-model-favourites", () -> {
                try {
                    settings.saveFavourites(names);
                } catch (RuntimeException unwritable) {
                    Platform.runLater(() -> status.setText("Die Favoriten konnten nicht gespeichert werden."));
                }
            });
        };
        List<String> favourites = settings.favourites();
        for (SearchableChoice list : List.of(model, work)) {
            list.setFavourites(favourites);
            list.enableFavourites(marked);
        }
        VBox box = new VBox(8, addressLabel, addressRow, new Label("KeePass-Eintrag"), entry,
                new Label("Schlüssel"), key, keyPage, new Label("Modell für das Gespräch (schnell)"), model,
                new Label("Modell für die Arbeit (gründlich)"), work, outside, status);
        box.setPadding(new Insets(8));
        box.setFillWidth(true);
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (voices != null) {
            // The advisors' voices are a choice of their own; the button opens it and leaves this dialog open.
            ButtonType toVoices = new ButtonType("Stimmen", javafx.scene.control.ButtonBar.ButtonData.LEFT);
            dialog.getDialogPane().getButtonTypes().add(toVoices);
            Button open = (Button) dialog.getDialogPane().lookupButton(toVoices);
            open.setId("model-voices");
            open.setTooltip(new javafx.scene.control.Tooltip("Stimmen der Berater wählen und weitere Sprachgeneratoren laden"));
            open.addEventFilter(ActionEvent.ACTION, event -> {
                event.consume();
                voices.run();
            });
        }
        Dialogs.decorate(dialog);
        if (owner != null) dialog.initOwner(owner);

        // Reads the key of the chosen entry and, with it, the models the service offers.
        Runnable loadModels = () -> {
            String where = address.getText();
            String title = entry.getEditor().getText();
            reload.setDisable(true);
            key.setText("");
            status.setText("Lese den Schlüssel aus KeePass …");
            background("advisor-models", () -> {
                String problem = "";
                List<String> names = List.of();
                boolean present = false;
                try {
                    String secret = settings.key(title);
                    present = !secret.isEmpty();
                    names = OpenAiCompatibleAdvisorModel.models(new Access(where, "", secret));
                } catch (RuntimeException failure) {
                    problem = failure.getMessage() == null ? "Die Modelle konnten nicht geladen werden." : failure.getMessage();
                }
                List<String> found = names;
                String message = problem;
                boolean keyPresent = present;
                Platform.runLater(() -> {
                    reload.setDisable(false);
                    key.setText(keyPresent ? KEY_PRESENT : "");
                    key.setPromptText(keyPresent ? "" : "Der Eintrag „" + title + "“ liefert kein Passwort");
                    demo.ui.fx.ui.KeyPage.show(keyPage, keyPresent ? java.util.Optional.empty() : demo.ui.fx.ui.KeyPage.ofService(where));
                    if (!message.isEmpty()) {
                        status.setText(message);
                        return;
                    }
                    offer(model, found, ModelSettings.RECOMMENDED_TALK);
                    offer(work, found, ModelSettings.RECOMMENDED_WORK);
                    status.setText(found.size() + " Modelle beim Dienst.");
                });
            });
        };
        // Reads the entries of KeePass and then the models.
        Runnable loadAll = () -> {
            status.setText("Lese die Einträge aus KeePass …");
            background("advisor-keepass-entries", () -> {
                List<String> titles;
                try {
                    titles = settings.entries();
                } catch (RuntimeException unavailable) {
                    titles = List.of();
                }
                List<String> found = titles;
                Platform.runLater(() -> {
                    String chosen = entry.getEditor().getText();
                    var whenChosen = entry.getOnAction();
                    entry.setOnAction(null); // filling the list is not a choice
                    entry.getItems().setAll(found);
                    entry.setValue(chosen);
                    entry.getEditor().setText(chosen);
                    entry.setOnAction(whenChosen);
                    if (!found.contains(chosen)) {
                        demo.ui.fx.ui.KeyPage.show(keyPage, demo.ui.fx.ui.KeyPage.ofService(address.getText()));
                    }
                    if (found.isEmpty()) {
                        status.setText("KeePass nennt keine Einträge. Ist die Datenbank geöffnet und unter „Anmeldung / "
                                + "KeePass“ gekoppelt?");
                    } else if (!found.contains(chosen)) {
                        status.setText("In KeePass gibt es keinen Eintrag „" + chosen + "“. Wähle den Eintrag mit dem "
                                + "Schlüssel aus der Liste.");
                    } else {
                        loadModels.run();
                    }
                });
            });
        };
        reload.setOnAction(event -> loadAll.run());
        // Another entry means another key, and with it possibly other models.
        entry.setOnAction(event -> {
            if (entry.getValue() != null && !entry.getValue().isBlank()) loadModels.run();
        });
        loadAll.run();

        // Keep the dialog open while the choice is written; close it only when it is stored.
        Button ok = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        ok.addEventFilter(ActionEvent.ACTION, event -> {
            if (Boolean.TRUE.equals(ok.getProperties().get("stored"))) return;
            event.consume();
            String where = address.getText();
            String title = entry.getEditor().getText();
            String chosen = model.getText();
            String chosenWork = work.getText();
            boolean toOutside = outside.isSelected();
            if (chosen == null || chosen.isBlank()) {
                status.setText("Wähle noch ein Modell für das Gespräch aus der Liste.");
                return;
            }
            ok.setDisable(true);
            status.setText("Speichere …");
            background("advisor-model-save", () -> {
                String problem = "";
                try {
                    settings.save(where, title, chosen, chosenWork, toOutside, "");
                } catch (RuntimeException failure) {
                    problem = failure.getMessage() == null ? "Die Einstellungen konnten nicht gespeichert werden."
                            : failure.getMessage();
                }
                String message = problem;
                Platform.runLater(() -> {
                    ok.setDisable(false);
                    if (!message.isEmpty()) {
                        status.setText(message);
                        return;
                    }
                    ok.getProperties().put("stored", Boolean.TRUE);
                    ok.fire();
                });
            });
        });
        dialog.show();
        return dialog;
    }

    /** A model list is long: opened, its field is a search that narrows the list while typing. */
    private static SearchableChoice models(String id, String chosen) {
        SearchableChoice box = new SearchableChoice("Modell suchen");
        box.setId(id);
        box.setText(chosen);
        return box;
    }

    /**
     * Fills a model list with what the service offers, in its alphabetical order; the marked models stand first
     * by themselves. A field the user left empty gets the first recommended model the service really offers, so
     * the dialog can simply be confirmed.
     */
    static void offer(SearchableChoice box, List<String> offered, List<String> recommended) {
        box.setItems(offered);
        if (box.getText().isBlank()) {
            box.setText(ModelSettings.recommendedAmong(offered, recommended).stream().findFirst().orElse(""));
        }
    }

    private static void background(String name, Runnable work) {
        Thread thread = new Thread(work, name);
        thread.setDaemon(true);
        thread.start();
    }
}
