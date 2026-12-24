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
 * Where the user chooses the advisors' language model: the service, the KeePass entry with the key and the model,
 * picked from the list the service itself offers. KeePass and the service are asked off the UI thread; the dialog
 * stays open until the choice is stored, so a failure is seen where it can be corrected.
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
                + "in KeePass, als Passwort des genannten Eintrags. Hier eingetragen, wird er dort gespeichert; du "
                + "kannst den Eintrag auch selbst in KeePass anlegen und das Feld leer lassen. Gesendet wird er nur "
                + "an die Adresse des Dienstes. Die Nutzung eines solchen Dienstes kann Geld kosten.");
        hint.setWrapText(true);
        hint.setMaxWidth(520);
        TextField address = new TextField(current.address());
        address.setId("model-address");
        TextField entry = new TextField(current.entry());
        entry.setId("model-keepass-entry");
        PasswordField key = new PasswordField();
        key.setId("model-key");
        key.setPromptText("Schlüssel (leer = aus dem KeePass-Eintrag lesen)");
        ComboBox<String> model = new ComboBox<>();
        model.setId("model-name");
        model.setEditable(true);
        model.setMaxWidth(Double.MAX_VALUE);
        model.getEditor().setText(current.model());
        model.setPromptText("Modell, z. B. aus der Liste des Dienstes");
        HBox.setHgrow(model, Priority.ALWAYS);
        Button load = new Button("Modelle laden");
        HBox modelRow = new HBox(6, model, load);
        modelRow.setAlignment(Pos.CENTER_LEFT);
        Label status = new Label();
        status.getStyleClass().add("model-settings-status");
        status.setWrapText(true);
        status.setMaxWidth(520);
        VBox box = new VBox(8, hint, new Label("Adresse des Dienstes"), address, new Label("KeePass-Eintrag"), entry,
                new Label("Schlüssel"), key, new Label("Modell für das Gespräch"), modelRow, status);
        box.setPadding(new Insets(8));
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Dialogs.decorate(dialog);
        if (owner != null) dialog.initOwner(owner);

        load.setOnAction(event -> {
            String typed = key.getText();
            String where = address.getText();
            String title = entry.getText();
            String chosen = model.getEditor().getText();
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
                    status.setText(found.size() + " Modelle. Tippe einen Teil des Namens oder wähle aus der Liste.");
                });
            });
        });

        // Keep the dialog open while KeePass is asked; close it only when the choice is stored.
        Button ok = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        ok.addEventFilter(ActionEvent.ACTION, event -> {
            if (Boolean.TRUE.equals(ok.getProperties().get("stored"))) return;
            event.consume();
            String where = address.getText();
            String title = entry.getText();
            String chosen = model.getEditor().getText();
            String typed = key.getText();
            ok.setDisable(true);
            status.setText("Speichere …");
            background("advisor-model-save", () -> {
                String problem = "";
                try {
                    settings.save(where, title, chosen, typed);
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
