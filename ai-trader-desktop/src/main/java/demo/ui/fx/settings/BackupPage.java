package demo.ui.fx.settings;

import com.aresstack.aitrader.application.backup.BackupSettings;
import com.aresstack.aitrader.application.backup.BackupState;
import com.aresstack.aitrader.application.port.Subscription;
import demo.ui.fx.setup.BackupDesk;
import demo.ui.fx.setup.RestorePreview;
import demo.ui.fx.setup.StateWords;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Supplier;

/**
 * "Sicherung": the daily copy of the user's own data, bringing one back, and taking everything to another
 * computer. What is changed here holds at once; copies are made and read in the background, and the page shows
 * the states that are there as soon as it is looked at.
 */
final class BackupPage extends SettingsPage {
    /** A box with a folder's flap, an arrow going in. */
    private static final String ICON = "M4 13 V19.5 H20 V13 M12 4 V15 M7.5 10.5 L12 15 L16.5 10.5";

    private final BackupDesk desk;
    private final CheckBox daily = new CheckBox("Jeden Tag sichern");
    /** The folder's path; a click opens it in the file manager. */
    private final Hyperlink folder = new Hyperlink();
    private final Button change = new Button("Ändern");
    private final Label last = new Label();
    private final Button save = new Button("Sichern");
    private final ComboBox<BackupState> states = new ComboBox<>();
    private final Button look = new Button("Ansehen");
    private final Label chosen = new Label();
    private final Button file = new Button("Auswählen");
    private final Label taken = new Label();
    private final Button take = new Button("Anlegen");
    private final Subscription changes;
    private BackupSettings settings;
    private boolean loading;

    BackupPage(BackupDesk desk) {
        super("backup", "Sicherung", ICON);
        this.desk = desk;
        daily.setId("backup-daily");
        folder.setId("backup-folder");
        folder.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
        folder.setMaxWidth(300);
        folder.getStyleClass().add("settings-link");
        change.setId("backup-change");
        last.setId("backup-last");
        save.setId("backup-now");
        states.setId("backup-states");
        states.setPrefWidth(300);
        states.setPromptText("noch keiner");
        Controls.named(states, state -> StateWords.entry(state, desk.clock().instant(), desk.zone()));
        look.setId("backup-look");
        file.setId("backup-file");
        chosen.setId("backup-file-message");
        take.setId("backup-take");
        taken.setId("backup-taken");
        for (Label text : List.of(last, chosen, taken)) {
            text.setWrapText(true);
            text.setMinHeight(Region.USE_PREF_SIZE);
            text.setMaxWidth(330);
        }

        section("Tägliche Sicherung")
                .help("Einmal am Tag legt das Programm eine Kopie deiner eigenen Daten an: Watchlists, Zeichnungen, Alarme, Übungskonto, "
                        + "Tagebuch, Ideen, Gespräche mit den Beratern, Handelspläne, Einstellungen und Arbeitsflächen. "
                        + "Die letzten zehn bleiben erhalten.")
                .check(daily, null)
                .row("Ordner", "Am sichersten ist ein Ordner auf einem anderen Laufwerk oder in einer Cloud: Er überlebt auch einen Defekt "
                        + "dieses Rechners.", Controls.beside(folder, change))
                .row("Letzte Sicherung", Controls.beside(last, save))
                .row("Nie enthalten", new Label("KeePass-Datei und Zugangsschlüssel"));
        section("Stand zurückholen")
                .row("Stand", "Vor dem Zurückholen siehst du, was sich ändert, und wählst aus.", Controls.beside(states, look))
                .row("Aus einer Datei", Controls.beside(file, chosen));
        section("Umzug auf einen anderen Rechner")
                .row("Alles in eine Datei", "Starte das Programm auf dem anderen Rechner und wähle die Datei dort unter "
                        + "„Aus einer Datei“ aus. Die KeePass-Datei nimmst du getrennt mit.", Controls.beside(take, taken));

        daily.setOnAction(event -> background(last, () -> {
            desk.backups().change(settings.withDaily(daily.isSelected()));
            return null;
        }));
        change.setOnAction(event -> changeFolder());
        folder.setOnAction(event -> {
            folder.setVisited(false);
            show(settings.folder());
        });
        save.setOnAction(event -> background(last, () -> {
            desk.backups().save(BackupState.Reason.ASKED);
            return null;
        }));
        look.setOnAction(event -> preview(states.getValue()));
        states.valueProperty().addListener((observable, before, state) -> update());
        file.setOnAction(event -> chooseFile());
        take.setOnAction(event -> takeAlong());
        changes = desk.backups().onChange(this::load);
        update();
    }

    @Override protected void shown() {
        desk.worker().execute(this::load);
    }

    @Override protected void closed() {
        changes.close();
    }

    /** Reads what there is, on the background thread, and shows it. */
    private void load() {
        BackupSettings now = desk.backups().settings();
        List<BackupState> found;
        String problem;
        try {
            found = desk.backups().states();
            problem = "";
        } catch (RuntimeException unreachable) {
            found = List.of();
            problem = unreachable.getMessage();
        }
        List<BackupState> kept = found;
        String text = problem;
        Platform.runLater(() -> show(now, kept, text));
    }

    private void show(BackupSettings now, List<BackupState> found, String problem) {
        settings = now;
        daily.setSelected(now.daily());
        folder.setText(now.folder().toString());
        folder.setTooltip(new Tooltip(now.folder() + "\nÖffnet den Ordner"));
        BackupState before = states.getValue();
        // The newest one stays the newest one: only a state somebody picked by hand is kept when another one is made.
        boolean picked = before != null && !before.equals(states.getItems().getFirst());
        states.getItems().setAll(found);
        states.setValue(picked && found.contains(before) ? before : found.isEmpty() ? null : found.getFirst());
        BackupState newest = found.stream().filter(BackupState::own).findFirst().orElse(null);
        if (!problem.isEmpty()) say(last, problem, true);
        else if (newest == null) say(last, "noch keine", false);
        else say(last, StateWords.when(newest.created(), desk.clock().instant(), desk.zone()) + " · " + StateWords.size(newest.size()), false);
        update();
    }

    private void update() {
        boolean known = settings != null;
        for (var control : List.of(daily, folder, change, save, file, take)) control.setDisable(!known || loading);
        states.setDisable(states.getItems().isEmpty());
        look.setDisable(states.getValue() == null || loading);
    }

    /** Does something with files off the UI thread; what it answers, or why it did not work, stands beside its button. */
    private void background(Label place, Supplier<String> work) {
        loading = true;
        update();
        say(place, "einen Moment …", false);
        desk.worker().execute(() -> {
            String answer;
            boolean failed = false;
            try {
                answer = work.get();
            } catch (RuntimeException failure) {
                answer = failure.getMessage() == null ? failure.toString() : failure.getMessage();
                failed = true;
            }
            String text = answer;
            boolean problem = failed;
            Platform.runLater(() -> {
                loading = false;
                if (text != null) say(place, text, problem);
                update();
            });
            if (answer == null) load();
        });
    }

    private void changeFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Ordner für die Sicherungen");
        if (Files.isDirectory(settings.folder())) chooser.setInitialDirectory(settings.folder().toFile());
        File selected = chooser.showDialog(window());
        if (selected != null) moveTo(selected.toPath());
    }

    /** Keeps the states in this folder from now on. */
    void moveTo(Path target) {
        background(last, () -> {
            desk.backups().moveTo(target);
            return null;
        });
    }

    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Sicherung auswählen");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Sicherungen (*.zip)", "*.zip"));
        File selected = chooser.showOpenDialog(window());
        if (selected != null) read(selected.toPath());
    }

    /** Opens the preview of a state from anywhere, for example from another computer. */
    void read(Path source) {
        background(chosen, () -> {
            BackupState state = desk.backups().read(source);
            Platform.runLater(() -> preview(state));
            return "";
        });
    }

    private void takeAlong() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Alles in eine Datei");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Sicherungen (*.zip)", "*.zip"));
        chooser.setInitialFileName("AiTrader Umzug " + LocalDate.ofInstant(desk.clock().instant(), desk.zone()) + ".zip");
        File selected = chooser.showSaveDialog(window());
        if (selected != null) takeAlong(selected.toPath());
    }

    /** Puts everything into this file. */
    void takeAlong(Path target) {
        background(taken, () -> {
            BackupState state = desk.backups().export(target);
            return "Liegt bereit, " + StateWords.size(state.size());
        });
    }

    private void preview(BackupState state) {
        if (state != null) RestorePreview.show(window(), desk, state);
    }

    private Window window() {
        return daily.getScene() == null ? null : daily.getScene().getWindow();
    }

    /** Opens the folder in the file manager of the computer. */
    private void show(Path place) {
        background(last, () -> {
            try {
                Files.createDirectories(place);
                if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().open(place.toFile());
            } catch (java.io.IOException | RuntimeException unopened) {
                throw new IllegalStateException("Der Ordner lässt sich nicht öffnen: " + place, unopened);
            }
            return null;
        });
    }

    private static void say(Label place, String text, boolean problem) {
        place.setText(text);
        place.getStyleClass().removeAll("settings-problem");
        if (problem) place.getStyleClass().add("settings-problem");
    }
}
