package demo.ui.fx.assistant;

import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel;
import com.aresstack.aitrader.adapter.models.OpenAiCompatibleAdvisorModel.Access;
import demo.ui.fx.ui.Dialogs;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;

/**
 * Where the user chooses the advisors' language model. Everything that can be looked up is: the KeePass entries
 * are offered as a list, as in the login settings, and the models are asked from the service as soon as the
 * dialog opens, so that with an entry called "OpenRouter" only the two models are left to pick: a fast one that
 * leads the conversation and a larger one it hands thorough work to. KeePass and the service
 * are asked off the UI thread; the dialog stays open until the choice is stored, so a failure is seen where it
 * can be corrected.
 */
public final class ModelSettingsDialog {
    private ModelSettingsDialog() {
    }

    public static void show(ModelSettings settings, Window owner) {
        ModelSettings.Choice current = settings.get();
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Sprachmodell der Berater");
        Label hint = new Label("Die Berater antworten über einen Dienst, der das OpenAI-Protokoll spricht, zum Beispiel "
                + "OpenRouter oder ein lokales Ollama (http://localhost:11434/v1). Der Schlüssel liegt ausschließlich "
                + "in KeePass, als Passwort des gewählten Eintrags, und wird nur an die Adresse des Dienstes "
                + "gesendet. Die Nutzung eines solchen Dienstes kann Geld kosten.");
        hint.setWrapText(true);
        hint.setMaxWidth(520);
        TextField address = new TextField(current.address());
        address.setId("model-address");
        ComboBox<String> entry = new ComboBox<>();
        entry.setId("model-keepass-entry");
        entry.setEditable(true);
        entry.setMaxWidth(Double.MAX_VALUE);
        entry.getEditor().setText(current.entry());
        PasswordField key = new PasswordField();
        key.setId("model-key");
        key.setPromptText("Nur für einen neuen Schlüssel; leer = den aus dem Eintrag verwenden");
        ComboBox<String> model = new ComboBox<>();
        model.setId("model-name");
        model.setEditable(true);
        model.setMaxWidth(Double.MAX_VALUE);
        model.getEditor().setText(current.model());
        model.setPromptText("Schnelles Modell aus der Liste des Dienstes");
        HBox.setHgrow(model, Priority.ALWAYS);
        ComboBox<String> work = new ComboBox<>();
        work.setId("model-work-name");
        work.setEditable(true);
        work.setMaxWidth(Double.MAX_VALUE);
        work.getEditor().setText(current.workModel());
        work.setPromptText("Großes Modell; leer = das Gesprächsmodell macht alles allein");
        Button load = new Button("Neu laden");
        HBox modelRow = new HBox(6, model, load);
        modelRow.setAlignment(Pos.CENTER_LEFT);
        Label status = new Label();
        status.getStyleClass().add("model-settings-status");
        status.setWrapText(true);
        status.setMaxWidth(520);
        VBox box = new VBox(8, hint, new Label("Adresse des Dienstes"), address, new Label("KeePass-Eintrag"), entry,
                new Label("Neuer Schlüssel"), key, new Label("Modell für das Gespräch (schnell)"), modelRow,
                new Label("Modell für die Arbeit (gründlich)"), work, status);
        box.setPadding(new Insets(8));
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Dialogs.decorate(dialog);
        if (owner != null) dialog.initOwner(owner);

        Runnable loadModels = () -> {
            String typed = key.getText();
            String where = address.getText();
            String title = entry.getEditor().getText();
            String chosen = model.getEditor().getText();
            String chosenWork = work.getEditor().getText();
            load.setDisable(true);
            status.setText("Frage den Dienst nach seinen Modellen …");
            background("advisor-models", () -> {
                String problem = "";
                List<String> names = List.of();
                try {
                    String secret = typed == null || typed.isBlank() ? settings.key(title) : typed.strip();
                    names = OpenAiCompatibleAdvisorModel.models(new Access(where, "", secret));
                } catch (RuntimeException failure) {
                    problem = failure.getMessage() == null ? "Die Modelle konnten nicht geladen werden." : failure.getMessage();
                }
                List<String> found = names;
                String message = problem;
                Platform.runLater(() -> {
                    load.setDisable(false);
                    if (!message.isEmpty()) {
                        status.setText(message);
                        return;
                    }
                    model.getItems().setAll(found);
                    model.getEditor().setText(chosen);
                    work.getItems().setAll(found);
                    work.getEditor().setText(chosenWork);
                    status.setText(found.size() + " Modelle. Wähle ein schnelles für das Gespräch und ein großes "
                            + "für die Arbeit.");
                });
            });
        };
        load.setOnAction(event -> loadModels.run());
        // Another entry means another key, and with it possibly other models.
        entry.setOnAction(event -> {
            if (entry.getValue() != null && !entry.getValue().isBlank()) loadModels.run();
        });

        // What can be looked up is looked up at once: the entries of KeePass, then the models of the service.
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

        // Keep the dialog open while KeePass is asked; close it only when the choice is stored.
        Button ok = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        ok.addEventFilter(ActionEvent.ACTION, event -> {
            if (Boolean.TRUE.equals(ok.getProperties().get("stored"))) return;
            event.consume();
            String where = address.getText();
            String title = entry.getEditor().getText();
            String chosen = model.getEditor().getText();
            String chosenWork = work.getEditor().getText();
            String typed = key.getText();
            if (chosen == null || chosen.isBlank()) {
                status.setText("Wähle noch ein Modell für das Gespräch aus der Liste.");
                return;
            }
            ok.setDisable(true);
            status.setText("Speichere …");
            background("advisor-model-save", () -> {
                String problem = "";
                try {
                    settings.save(where, title, chosen, chosenWork, typed);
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
    }

    private static void background(String name, Runnable work) {
        Thread thread = new Thread(work, name);
        thread.setDaemon(true);
        thread.start();
    }
}
