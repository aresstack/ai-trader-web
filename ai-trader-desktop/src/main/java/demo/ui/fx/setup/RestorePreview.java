package demo.ui.fx.setup;

import com.aresstack.aitrader.application.backup.BackupException;
import com.aresstack.aitrader.application.backup.BackupPart;
import com.aresstack.aitrader.application.backup.BackupState;
import com.aresstack.aitrader.application.backup.PartContent;
import demo.ui.fx.ui.Dialogs;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.io.IOException;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Shows what is in a state beside what there is now, kind by kind, and brings back what is ticked. What would
 * not change is greyed out. Nothing happens before "Zurückholen"; then the state is put ready and the program
 * starts again, because only a program that is starting can exchange its data.
 */
public final class RestorePreview {
    /** Starts the program again; returns once the new run is there. Tests put their own here. */
    interface Again {
        void launch() throws IOException;
    }

    private final BackupDesk desk;
    private final BackupState state;
    private final Again again;
    private final Runnable end;
    private final Dialog<ButtonType> dialog = new Dialog<>();
    private final GridPane grid = new GridPane();
    private final Label message = new Label();
    private final Map<BackupPart, CheckBox> choices = new EnumMap<>(BackupPart.class);
    private final Button bring;
    private boolean working;

    private RestorePreview(Window owner, BackupDesk desk, BackupState state, Again again, Runnable end) {
        this.desk = desk;
        this.state = state;
        this.again = again;
        this.end = end;
        String when = when(state.created());
        dialog.setTitle("Stand " + when);
        if (owner != null) dialog.initOwner(owner);
        Dialogs.decorate(dialog);
        DialogPane pane = dialog.getDialogPane();
        pane.getStyleClass().add("restore-preview");
        pane.getStylesheets().add(RestorePreview.class.getResource("/demo/ui/fx/setup.css").toExternalForm());
        ButtonType take = new ButtonType("Zurückholen", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(take, new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE));
        bring = (Button) pane.lookupButton(take);
        bring.setId("restore-bring");
        bring.setDisable(true);
        bring.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            bringBack();
        });
        message.setId("restore-message");
        message.setWrapText(true);
        message.setMinHeight(Region.USE_PREF_SIZE);
        message.setMaxWidth(Double.MAX_VALUE);
        message.getStyleClass().add("restore-message");
        ColumnConstraints names = new ColumnConstraints();
        names.setMinWidth(230);
        ColumnConstraints then = new ColumnConstraints(), now = new ColumnConstraints();
        then.setMinWidth(170);
        now.setMinWidth(170);
        now.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(names, then, now);
        grid.getStyleClass().add("restore-parts");
        grid.addRow(0, heading("Was"), heading(when), heading("Jetzt"));
        VBox content = new VBox(10, grid, message);
        content.setPrefWidth(620);
        pane.setContent(content);
        message("Wird verglichen …", false);
    }

    /** Opens the preview over a window and compares the state with what there is now. */
    public static void show(Window owner, BackupDesk desk, BackupState state) {
        build(owner, desk, state, Restart::launch, Restart::end).showAndWait();
    }

    /** The preview, ready to be shown. */
    static Dialog<ButtonType> build(Window owner, BackupDesk desk, BackupState state, Again again, Runnable end) {
        RestorePreview preview = new RestorePreview(owner, desk, state, again, end);
        preview.compare();
        return preview.dialog;
    }

    private void compare() {
        desk.worker().execute(() -> {
            try {
                Map<BackupPart, PartContent> present = desk.backups().present();
                Platform.runLater(() -> fill(present));
            } catch (RuntimeException failure) {
                Platform.runLater(() -> message(text(failure), true));
            }
        });
    }

    private void fill(Map<BackupPart, PartContent> present) {
        int row = 1;
        for (BackupPart part : BackupPart.values()) {
            PartContent then = state.contents().get(part);
            PartContent now = present.get(part);
            if (then == null && now == null) continue;
            boolean same = then != null && then.sameAs(now);
            CheckBox choice = new CheckBox(part.label());
            choice.setId("restore-" + part.name().toLowerCase(java.util.Locale.ROOT));
            choice.setSelected(then != null && !same);
            choice.selectedProperty().addListener((observable, before, chosen) -> update());
            Node name = choice;
            if (then == null || same) {
                // A disabled control shows no tooltip, the box around it does.
                choice.setDisable(true);
                HBox box = new HBox(choice);
                box.setAlignment(Pos.CENTER_LEFT);
                Tooltip.install(box, new Tooltip(same ? "Ist jetzt genauso wie in diesem Stand."
                        : "Davon gab es damals noch nichts. Was jetzt da ist, bleibt."));
                name = box;
            } else {
                choices.put(part, choice);
            }
            Label before = new Label(then == null ? "noch nichts" : content(then));
            Label today = new Label(now == null ? "nichts" : same ? "unverändert" : content(now));
            if (then == null || same) {
                before.getStyleClass().add("restore-quiet");
                today.getStyleClass().add("restore-quiet");
            }
            grid.addRow(row++, name, before, today);
        }
        Label keys = new Label("KeePass und Zugangsschlüssel");
        keys.getStyleClass().addAll("restore-quiet", "restore-keys");
        Label never = new Label("nie enthalten");
        never.getStyleClass().add("restore-quiet");
        grid.addRow(row, keys, never);
        String missing = missing();
        if (choices.isEmpty()) message("Es ist alles wie in diesem Stand.", false);
        else message((missing.isEmpty() ? "" : missing + "\n") + "Vorher wird der jetzige Stand gesichert, danach startet das Programm neu.", false);
        update();
        if (dialog.getDialogPane().getScene() != null && dialog.getDialogPane().getScene().getWindow() != null) {
            dialog.getDialogPane().getScene().getWindow().sizeToScene();
        }
    }

    /** What could not be read when the state was made. */
    private String missing() {
        if (state.leftOut().isEmpty()) return "";
        return "Nicht enthalten, weil es nicht gelesen werden konnte: " + String.join(", ", state.leftOut()) + ".";
    }

    private Set<BackupPart> chosen() {
        Set<BackupPart> chosen = EnumSet.noneOf(BackupPart.class);
        choices.forEach((part, choice) -> {
            if (choice.isSelected()) chosen.add(part);
        });
        return chosen;
    }

    private void update() {
        choices.values().forEach(choice -> choice.setDisable(working));
        bring.setDisable(working || chosen().isEmpty());
    }

    private void bringBack() {
        Set<BackupPart> parts = chosen();
        working = true;
        update();
        message("Der Stand wird bereitgelegt …", false);
        desk.worker().execute(() -> {
            try {
                desk.backups().restoreAtNextStart(state, parts);
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    working = false;
                    update();
                    message(text(failure), true);
                });
                return;
            }
            Platform.runLater(() -> message("Das Programm startet neu …", false));
            try {
                again.launch();
                Platform.runLater(() -> {
                    dialog.close();
                    end.run();
                });
            } catch (IOException | RuntimeException impossible) {
                java.util.logging.Logger.getLogger(RestorePreview.class.getName())
                        .log(java.util.logging.Level.WARNING, "No restart.", impossible);
                Platform.runLater(() -> message("Der Stand liegt bereit. Bitte beenden Sie das Programm und starten Sie es neu.", false));
            }
        });
    }

    private void message(String text, boolean problem) {
        message.setText(text);
        message.getStyleClass().removeAll("restore-problem");
        if (problem) message.getStyleClass().add("restore-problem");
    }

    private String content(PartContent content) {
        return StateWords.content(content, desk.clock().instant(), desk.zone());
    }

    private String when(Instant time) {
        return StateWords.when(time, desk.clock().instant(), desk.zone());
    }

    private static Label heading(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("restore-heading");
        return label;
    }

    private static String text(RuntimeException failure) {
        return failure instanceof BackupException && failure.getMessage() != null ? failure.getMessage()
                : "Das hat nicht geklappt: " + failure.getMessage();
    }
}
