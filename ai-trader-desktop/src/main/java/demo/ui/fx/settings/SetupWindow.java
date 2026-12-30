package demo.ui.fx.settings;

import com.aresstack.aitrader.application.backup.BackupState;
import demo.ui.fx.setup.BackupDesk;
import demo.ui.fx.setup.FirstStart;
import demo.ui.fx.setup.RestorePreview;
import demo.ui.fx.setup.Restart;
import demo.ui.fx.ui.Dialogs;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * The setup: four short steps with what the program needs from somebody who has just installed it. Every step can be
 * left out and gone back to; what is chosen in one is kept as soon as it is left. A new installation offers it by
 * itself, once; the settings offer it again at any time.
 */
public final class SetupWindow {
    private static final String ON = "Weiter", SKIP = "Überspringen", END = "Fertig";
    /** As much as the tallest step needs with every field it can have. */
    private static final double ROOM = 400;

    private final Supplier<List<SettingsPage>> steps;
    private final BackupDesk backups;
    private View open;

    /**
     * @param steps   builds the steps anew for each opening, with the values that hold then
     * @param backups brings back the data of another computer; null where there are none
     */
    public SetupWindow(Supplier<List<SettingsPage>> steps, BackupDesk backups) {
        this.steps = Objects.requireNonNull(steps, "steps");
        this.backups = backups;
    }

    /**
     * Opens the setup of a program that was just installed, on the step the user got to.
     *
     * @param finished called when the user is through with it or closed it
     */
    public void begin(Window owner, FirstStart start, Runnable finished) {
        show(owner, Objects.requireNonNull(start, "start"), finished);
    }

    /** Goes through the steps once more. */
    public void again(Window owner) {
        show(owner, null, () -> { });
    }

    private void show(Window owner, FirstStart start, Runnable finished) {
        if (open != null) {
            open.pane.getScene().getWindow().requestFocus();
            return;
        }
        build(owner, start, finished, Dialogs.screen(owner)).dialog.show();
    }

    /** The window, ready to be shown on a screen with this free area. */
    View build(Window owner, FirstStart start, Runnable finished, Rectangle2D screen) {
        open = new View(owner, start, finished, screen);
        return open;
    }

    final class View extends PagesDialog {
        /** Null when the user goes through the steps once more. */
        private final FirstStart start;
        private final Runnable finished;
        private final Window owner;
        private final Button next;
        private final Hyperlink restore = new Hyperlink("Sicherung einlesen");

        private View(Window owner, FirstStart start, Runnable finished, Rectangle2D screen) {
            super(owner, "Einrichtung", steps.get(), true, screen);
            this.owner = owner;
            this.start = start;
            this.finished = finished;
            // Logging in and looking something up in KeePass happens in other windows meanwhile.
            dialog.initModality(Modality.NONE);
            pane.getStyleClass().add("setup-window");
            next = button();
            if (start != null && backups != null) offerRestore();
            for (SettingsPage page : pages) {
                page.doneProperty().addListener(observable -> name());
                page.problemProperty().addListener(observable -> name());
            }
            prepare(find(start == null ? "" : start.step(), pages.getFirst()), 0, 0);
        }

        private Button button() {
            ButtonType type = new ButtonType(ON, ButtonBar.ButtonData.OK_DONE);
            pane.getButtonTypes().add(type);
            Button button = (Button) pane.lookupButton(type);
            button.setId("setup-next");
            button.disableProperty().bind(busy());
            button.addEventFilter(ActionEvent.ACTION, event -> {
                SettingsPage page = nav.chosen();
                if (page != pages.getLast()) {
                    event.consume();
                    nav.step(1);
                } else if (page.problemProperty().get().isEmpty() && !store(page)) {
                    event.consume();
                }
            });
            return button;
        }

        /** What the button does is said by its name: nothing is entered here, or something is, or this was all. */
        private void name() {
            SettingsPage page = nav.chosen();
            boolean ready = page.doneProperty().get() && page.problemProperty().get().isEmpty();
            next.setText(page == pages.getLast() ? END : ready ? ON : SKIP);
        }

        @Override void left(SettingsPage page) {
            // What cannot be kept as it stands is left out, that is what skipping means.
            if (page.problemProperty().get().isEmpty()) store(page);
        }

        @Override void turned(SettingsPage page) {
            if (start != null) start.at(page.id());
            name();
        }

        /** An access that turns out to lack its key gets a field for it, and that has its place already. */
        @Override double least() {
            return ROOM;
        }

        @Override void opened() {
            next.requestFocus();
        }

        @Override void closed() {
            open = null;
            // The program ends, by itself for a restart or because the user closed it: the setup goes on the next time.
            if (Restart.ending() || owner != null && !owner.isShowing()) return;
            left(nav.chosen());
            if (start != null) start.done();
            Platform.runLater(finished);
        }

        // ── The data of another computer ──────────────────────

        private void offerRestore() {
            restore.setId("setup-restore");
            restore.getStyleClass().add("settings-link");
            restore.setTooltip(new Tooltip("Holt deine Daten von einem anderen Rechner oder aus einer früheren Installation. Vorher siehst du, "
                    + "was darin steht."));
            restore.setOnAction(event -> {
                restore.setVisited(false);
                FileChooser chooser = new FileChooser();
                chooser.setTitle("Sicherung auswählen");
                chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Sicherungen (*.zip)", "*.zip"));
                File selected = chooser.showOpenDialog(pane.getScene().getWindow());
                if (selected != null) read(selected.toPath());
            });
            VBox place = new VBox(restore);
            place.getStyleClass().add("setup-restore");
            belowTabs(place);
        }

        /** Shows what is in the file beside what there is now; from there it is brought back. */
        void read(Path file) {
            failure.set("");
            restore.setDisable(true);
            backups.worker().execute(() -> {
                try {
                    BackupState state = backups.backups().read(file);
                    Platform.runLater(() -> {
                        restore.setDisable(false);
                        RestorePreview.show(pane.getScene().getWindow(), backups, state);
                    });
                } catch (RuntimeException unreadable) {
                    Platform.runLater(() -> {
                        restore.setDisable(false);
                        failure.set(unreadable.getMessage() == null ? "Die Datei lässt sich nicht lesen." : unreadable.getMessage());
                    });
                }
            });
        }
    }
}
