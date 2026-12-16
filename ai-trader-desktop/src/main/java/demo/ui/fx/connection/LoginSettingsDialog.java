package demo.ui.fx.connection;

import com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings;
import com.aresstack.aitrader.adapter.keepass.KeePassLoginVault;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

public final class LoginSettingsDialog {
    private final BrokerLoginSettings settings;
    private final KeePassLoginVault vault;

    public LoginSettingsDialog(BrokerLoginSettings settings, KeePassLoginVault vault) {
        this.settings = settings;
        this.vault = vault;
    }

    public void show(Window owner) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Einstellungen");
        CheckBox automatic = new CheckBox("Anmeldung über KeePass automatisch ausfüllen und absenden");
        automatic.setSelected(settings.automatic());
        TextField entry = new TextField(settings.entryTitle());
        entry.setPromptText("Eindeutiger Titel des comdirect-Eintrags");
        Label state = new Label(vault.paired() ? "Kopplung gespeichert" : "Nicht gekoppelt");
        Label help = new Label("Optional. Hinterlege im KeePass-Eintrag die offizielle HTTPS-Adresse von comdirect. "
                + "Die photoTAN-Freigabe erfolgt weiterhin am Handy. Ohne KeePass bleibt die manuelle Anmeldung möglich.");
        help.setWrapText(true);
        help.setMaxWidth(460);
        Button pair = new Button("Mit KeePass koppeln");
        Button unpair = new Button("Entkoppeln");
        unpair.setDisable(!vault.paired());
        ButtonType save = new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
        var saveButton = dialog.getDialogPane().lookupButton(save);
        var cancelButton = dialog.getDialogPane().lookupButton(ButtonType.CANCEL);
        VBox content = new VBox(10, new Label("Anmeldung / KeePass"), help, automatic,
                new Label("KeePass-Eintrag"), entry, new HBox(8, pair, unpair), state);
        content.setPadding(new Insets(12));
        dialog.getDialogPane().setContent(content);

        pair.setOnAction(event -> {
            pair.setDisable(true);
            unpair.setDisable(true);
            saveButton.setDisable(true);
            cancelButton.setDisable(true);
            state.setText("Kopplung läuft …");
            Task<Void> task = new Task<>() {
                @Override protected Void call() {
                    vault.pair();
                    return null;
                }
            };
            Runnable finished = () -> {
                pair.setDisable(false);
                unpair.setDisable(!vault.paired());
                saveButton.setDisable(false);
                cancelButton.setDisable(false);
            };
            task.setOnSucceeded(done -> {
                state.setText("Kopplung gespeichert");
                finished.run();
            });
            task.setOnFailed(done -> {
                state.setText(task.getException().getMessage());
                finished.run();
            });
            Thread.ofVirtual().name("keepass-pairing").start(task);
        });

        unpair.setOnAction(event -> {
            try {
                vault.unpair();
                automatic.setSelected(false);
                state.setText("Nicht gekoppelt");
                unpair.setDisable(true);
            } catch (RuntimeException failure) {
                state.setText(failure.getMessage());
            }
        });

        saveButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            try {
                if (automatic.isSelected() && !vault.paired()) {
                    throw new IllegalStateException("Bitte zuerst mit KeePass koppeln.");
                }
                settings.save(automatic.isSelected(), entry.getText());
            } catch (RuntimeException failure) {
                state.setText(failure.getMessage());
                event.consume();
            }
        });
        dialog.showAndWait();
    }
}
