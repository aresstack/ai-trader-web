package demo.ui.fx.assistant;

import com.aresstack.aitrader.adapter.models.OpenRouterCredits;
import com.aresstack.aitrader.adapter.models.OpenRouterCredits.Reading;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.KeyPage;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.function.Consumer;

/**
 * Sets up the key the credit at OpenRouter is asked with: a link to the page on which OpenRouter creates it and
 * a field to paste it into. The key is tried at OpenRouter first and kept in KeePass only when it tells the
 * credit, so a wrong one is noticed here. An entry made in KeePass by hand under the same title works as well.
 */
public final class CreditKeyDialog {
    private CreditKeyDialog() {
    }

    /** @param stored told the credit once the key is kept */
    public static void show(ModelSettings settings, Window owner, Consumer<Reading> stored) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Guthaben bei OpenRouter");
        Hyperlink page = new Hyperlink("Verwaltungsschlüssel bei OpenRouter anlegen");
        page.setId("credit-key-page");
        page.getStyleClass().add("key-page-link");
        page.setTooltip(new Tooltip("Öffnet " + OpenRouterCredits.KEY_PAGE + " im Standardbrowser"));
        page.setOnAction(event -> KeyPage.open(OpenRouterCredits.KEY_PAGE));
        // How the key has to be made: on demand, behind the info sign.
        Label info = new Label();
        info.setId("credit-key-info");
        info.setGraphic(Icons.of(Icons.INFO, 14));
        Tooltip how = new Tooltip("Der normale Schlüssel darf das Guthaben nicht abfragen. Auf der Seite „New key“ "
                + "wählen, bei „Access level“ auf „Custom“ stellen und nur „Billing“ auf „Read Only“ setzen. Damit "
                + "kann der Schlüssel das Guthaben lesen, aber nichts kaufen und keine Modelle nutzen. OpenRouter "
                + "zeigt ihn nur einmal: kopieren und hier einfügen. Er wird in KeePass als Eintrag „"
                + ModelSettings.CREDIT_ENTRY + "“ abgelegt.");
        how.setWrapText(true);
        how.setMaxWidth(420);
        how.setShowDuration(javafx.util.Duration.seconds(40));
        info.setTooltip(how);
        HBox link = new HBox(6, page, info);
        link.setAlignment(Pos.CENTER_LEFT);
        PasswordField key = new PasswordField();
        key.setId("credit-key");
        key.setPromptText("Schlüssel hier einfügen");
        key.setPrefColumnCount(34);
        Label status = new Label();
        status.setId("credit-key-status");
        status.getStyleClass().add("model-settings-status");
        status.setWrapText(true);
        status.setMaxWidth(420);
        VBox box = new VBox(8, link, key, status);
        box.setPadding(new Insets(8));
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Dialogs.decorate(dialog);
        if (owner != null) dialog.initOwner(owner);

        // Keep the dialog open while the key is tried; close it only when it is kept.
        Button ok = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        ok.disableProperty().bind(key.textProperty().isEmpty().or(status.textProperty().isEqualTo("Prüfe den Schlüssel bei OpenRouter …")));
        ok.addEventFilter(ActionEvent.ACTION, event -> {
            if (Boolean.TRUE.equals(ok.getProperties().get("stored"))) return;
            event.consume();
            String typed = key.getText();
            status.setText("Prüfe den Schlüssel bei OpenRouter …");
            Thread thread = new Thread(() -> {
                Reading reading = null;
                String problem;
                try {
                    reading = settings.storeCreditKey(typed);
                    problem = switch (reading.state()) {
                        case KNOWN -> "";
                        case NOT_ALLOWED -> "Dieser Schlüssel darf das Guthaben nicht lesen. Es muss ein "
                                + "Verwaltungsschlüssel mit „Billing: Read Only“ sein, nicht der normale Schlüssel.";
                        case REFUSED, NO_KEY -> "OpenRouter kennt diesen Schlüssel nicht.";
                        case UNREACHABLE -> "OpenRouter ist gerade nicht erreichbar. Der Schlüssel wurde nicht gespeichert.";
                    };
                } catch (RuntimeException failure) {
                    problem = failure.getMessage() == null ? "Der Schlüssel konnte nicht in KeePass gespeichert werden."
                            : failure.getMessage();
                }
                Reading found = reading;
                String message = problem;
                Platform.runLater(() -> {
                    status.setText(message);
                    if (!message.isEmpty()) return;
                    stored.accept(found);
                    ok.getProperties().put("stored", Boolean.TRUE);
                    ok.disableProperty().unbind();
                    ok.setDisable(false);
                    ok.fire();
                });
            }, "advisor-credit-key");
            thread.setDaemon(true);
            thread.start();
        });
        dialog.show();
        key.requestFocus();
    }
}
