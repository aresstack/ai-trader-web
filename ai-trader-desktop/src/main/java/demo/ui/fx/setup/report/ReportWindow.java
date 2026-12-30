package demo.ui.fx.setup.report;

import demo.ui.fx.setup.report.LinesPreview.Line;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.InfoSign;
import demo.ui.fx.ui.WindowEdges;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.control.cell.CheckBoxListCell;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import javafx.util.StringConverter;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

/**
 * "Etwas stimmt nicht": on top the user says what happened, below stands everything that goes along, each with a preview of
 * exactly what the file will hold. It is written to this computer, nothing is sent.
 */
final class ReportWindow {
    static final String TITLE = "Etwas stimmt nicht";
    private static final double WIDTH = 1080, HEIGHT = 720, MIN_WIDTH = 640, MIN_HEIGHT = 420, LIST = 210, ROW = 26;
    private static final String KEPT_WIDTH = "report.width", KEPT_HEIGHT = "report.height";
    private static final String ABOUT_PICTURE = "Was grau ist, bleibt auch in der Datei grau. Ein Klick deckt eine Stelle auf, und was du mit gedrückter "
            + "linker Maustaste überfährst, wird abgedeckt. Das Mausrad vergrößert, die rechte Maustaste verschiebt.";
    private static final String ABOUT_LINES = "Zugänge, Konten, Namen und Beträge sind ersetzt, zum Beispiel durch [Konto]. Zeilen, die nicht mitsollen, "
            + "markierst du und drückst Entf.";
    private static final String ABOUT_SECURITIES = "Namen, ISIN und WKN aus deinen Listen, deinem Depot und deinen Fenstern. In den Texten steht dafür "
            + "„Wertpapier 1“, in den Bildern sind sie abgedeckt.";

    /** The texts of a report, read once the window is open. */
    interface Texts {
        List<String> state();

        /** The oldest line first. */
        List<String> log() throws IOException;

        /** What Java wrote when it broke off, under the name it has in the list; null when it did not. */
        Crash crash();
    }

    record Crash(String name, List<String> lines) {
    }

    /** Where the file goes and who does the work that takes time. */
    record Place(Path folder, Clock clock, Executor worker) {
    }

    /** One thing in the file: its line in the list, what one sees of it, and what becomes of it. */
    private record Part(String name, BooleanProperty along, Node view, Supplier<ReportFile.Part> file) {
    }

    private final PersonalData data;
    private final Place place;
    private final StringProperty said;
    private final Preferences store;
    private final Rectangle2D screen;
    private final Dialog<ButtonType> dialog = new Dialog<>();
    private final ObservableList<Part> parts = FXCollections.observableArrayList(part -> new javafx.beans.Observable[] {part.along()});
    private final ListView<Part> list = new ListView<>(parts);
    private final StackPane preview = new StackPane();
    private final CheckBox veiled = new CheckBox("Wertpapiere verbergen");
    private final HBox result = new HBox(6);
    private final Button save, close;
    /** The texts are still being read, or the file is being written. */
    private final BooleanProperty busy = new SimpleBooleanProperty(true);
    private boolean saved;

    /**
     * @param pictures the windows as they were before this one opened
     * @param said     what the user wrote; stays there when the window is closed without a file
     */
    ReportWindow(Window owner, List<WindowPicture> pictures, PersonalData data, Place place, StringProperty said, Preferences store) {
        this.data = data;
        this.place = place;
        this.said = said;
        this.store = store;
        screen = Dialogs.screen(owner);
        dialog.setTitle(TITLE);
        if (owner != null) dialog.initOwner(owner);
        Dialogs.decorate(dialog);
        DialogPane pane = dialog.getDialogPane();
        pane.getStyleClass().add("report-window");
        pane.getStylesheets().add(ReportWindow.class.getResource("/demo/ui/fx/setup.css").toExternalForm());

        TextArea words = new TextArea();
        words.setId("report-words");
        words.getStyleClass().add("report-words");
        words.setPromptText("Was ist passiert, und was hast du erwartet?");
        words.setWrapText(true);
        words.setPrefRowCount(3);
        words.setMinHeight(Region.USE_PREF_SIZE);
        words.textProperty().bindBidirectional(said);

        veiled.setId("report-veiled");
        veiled.setSelected(true);
        veiled.setMinWidth(Region.USE_PREF_SIZE);
        HBox securities = new HBox(6, veiled, new InfoSign(ABOUT_SECURITIES));
        securities.setAlignment(Pos.CENTER_LEFT);
        list.setId("report-parts");
        list.getStyleClass().add("report-parts");
        list.setFixedCellSize(ROW);
        list.setCellFactory(CheckBoxListCell.forListView(Part::along, new StringConverter<>() {
            @Override public String toString(Part part) {
                return part == null ? "" : part.name();
            }

            @Override public Part fromString(String name) {
                return null;
            }
        }));
        list.getSelectionModel().selectedItemProperty().addListener((observable, before, part) -> {
            if (part != null) preview.getChildren().setAll(part.view());
        });
        VBox side = new VBox(8, list, securities);
        VBox.setVgrow(list, Priority.ALWAYS);
        side.setMinWidth(LIST);
        side.setPrefWidth(LIST);
        side.setMaxWidth(LIST);
        preview.setMinSize(0, 0);
        HBox middle = new HBox(12, side, preview);
        HBox.setHgrow(preview, Priority.ALWAYS);
        middle.setMinHeight(0);
        result.setId("report-result");
        result.setAlignment(Pos.CENTER_LEFT);
        result.setVisible(false);
        result.managedProperty().bind(result.visibleProperty());
        VBox content = new VBox(10, words, middle, result);
        VBox.setVgrow(middle, Priority.ALWAYS);
        pane.setContent(content);

        ButtonType write = new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(write, new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE));
        save = (Button) pane.lookupButton(write);
        save.setId("report-save");
        save.setTooltip(new Tooltip("Legt alles in eine Datei auf diesem Rechner. Verschickt wird nichts."));
        save.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            write();
        });
        close = (Button) pane.lookupButton(pane.getButtonTypes().getLast());
        close.setId("report-close");

        for (int i = 0; i < pictures.size(); i++) add(pictures.get(i), ReportFile.picture(i + 1));
        list.getSelectionModel().selectFirst();
        size(pane);
        Platform.runLater(words::requestFocus);
    }

    private void size(DialogPane pane) {
        pane.setMinSize(0, 0);
        pane.setPrefSize(Math.min(Math.max(store.getDouble(KEPT_WIDTH, WIDTH), MIN_WIDTH), screen.getWidth() - 24),
                Math.min(Math.max(store.getDouble(KEPT_HEIGHT, HEIGHT), MIN_HEIGHT), screen.getHeight() - 24));
        Stage stage = (Stage) pane.getScene().getWindow();
        stage.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> {
            stage.setMinWidth(Math.min(MIN_WIDTH, stage.getWidth()));
            stage.setMinHeight(Math.min(MIN_HEIGHT, stage.getHeight()));
            Dialogs.keepOn(screen, stage);
            WindowEdges.install(stage, pane, () -> {
                store.putDouble(KEPT_WIDTH, stage.getWidth());
                store.putDouble(KEPT_HEIGHT, stage.getHeight());
            });
        });
    }

    Dialog<ButtonType> dialog() {
        return dialog;
    }

    /** Opens the window and reads the texts meanwhile; {@code closed} is called once it is gone. */
    void open(Texts texts, Runnable closed) {
        read(texts);
        dialog.setOnHidden(event -> {
            if (saved) said.set("");
            closed.run();
        });
        dialog.show();
    }

    // ── What goes along ────────────────────────────────────────

    private void add(WindowPicture picture, String file) {
        PicturePreview view = new PicturePreview(picture, veiled.selectedProperty());
        parts.add(part(picture.title(), ABOUT_PICTURE, view, () -> new ReportFile.Part(file, picture.written(veiled.isSelected()))));
    }

    private void add(String name, List<Line> written, String file, boolean lastFirst) {
        ObservableList<Line> lines = FXCollections.observableArrayList(written);
        LinesPreview view = new LinesPreview(lines, veiled.selectedProperty());
        if (lastFirst) view.toEnd();
        parts.add(part(name, ABOUT_LINES, view,
                () -> ReportFile.Part.text(file, lines.stream().map(line -> line.text(veiled.isSelected())).toList())));
    }

    private static Part part(String name, String about, Node preview, Supplier<ReportFile.Part> file) {
        Label title = new Label(name);
        title.getStyleClass().add("report-title");
        HBox heading = new HBox(6, title, new InfoSign(about));
        heading.setAlignment(Pos.CENTER_LEFT);
        VBox view = new VBox(6, heading, preview);
        VBox.setVgrow(preview, Priority.ALWAYS);
        view.setMinSize(0, 0);
        return new Part(name, new SimpleBooleanProperty(true), view, file);
    }

    private void read(Texts texts) {
        place.worker().execute(() -> {
            List<Line> state = lines(texts.state()), log = new ArrayList<>();
            try {
                log.addAll(lines(texts.log()));
            } catch (IOException | RuntimeException unreadable) {
                Logger.getLogger(ReportWindow.class.getName()).log(Level.WARNING, "The log cannot be read", unreadable);
                log.add(new Line("Das Protokoll lässt sich nicht lesen.", "Das Protokoll lässt sich nicht lesen."));
            }
            Crash crash = texts.crash();
            List<Line> broken = crash == null ? List.of() : lines(crash.lines());
            Platform.runLater(() -> {
                add("Zustand", state, "zustand.txt", false);
                if (!log.isEmpty()) add("Protokoll", log, "protokoll.txt", true);
                if (crash != null) add(crash.name(), broken, "absturz.txt", false);
                if (list.getSelectionModel().isEmpty()) list.getSelectionModel().selectFirst();
                busy.set(false);
            });
        });
        save.disableProperty().bind(busy.or(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> said.get().isBlank() && parts.stream().noneMatch(part -> part.along().get()), said, parts)));
    }

    private List<Line> lines(List<String> written) {
        return written.stream().map(line -> Line.of(line, data)).toList();
    }

    // ── The file ───────────────────────────────────────────────

    private void write() {
        List<ReportFile.Part> files = new ArrayList<>();
        if (!said.get().isBlank()) files.add(ReportFile.Part.text("beschreibung.txt", said.get().strip().lines().toList()));
        parts.stream().filter(part -> part.along().get()).forEach(part -> files.add(part.file().get()));
        busy.set(true);
        place.worker().execute(() -> {
            try {
                Path file = ReportFile.write(place.folder(), LocalDateTime.now(place.clock()), files);
                Platform.runLater(() -> written(file));
            } catch (IOException | RuntimeException impossible) {
                Logger.getLogger(ReportWindow.class.getName()).log(Level.WARNING, "The report cannot be written", impossible);
                Platform.runLater(() -> {
                    Label failure = new Label("Die Datei lässt sich nicht anlegen: " + place.folder());
                    failure.getStyleClass().add("report-failure");
                    tell(failure);
                });
            }
        });
    }

    private void written(Path file) {
        saved = true;
        ClipboardContent content = new ClipboardContent();
        content.putFiles(List.of(file.toFile()));
        Clipboard.getSystemClipboard().setContent(content);
        Hyperlink link = new Hyperlink(file.getParent().getFileName() + java.io.File.separator + file.getFileName());
        link.setId("report-file");
        link.setTooltip(new Tooltip("Ordner öffnen"));
        link.setOnAction(event -> place.worker().execute(() -> show(file.getParent())));
        tell(new Label("Gespeichert, liegt auch in der Zwischenablage:"), link);
        close.setText("Schließen");
    }

    private void tell(Node... words) {
        result.getChildren().setAll(words);
        result.setVisible(true);
        busy.set(false);
    }

    private static void show(Path folder) {
        try {
            if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().open(folder.toFile());
        } catch (IOException | RuntimeException unopened) {
            Logger.getLogger(ReportWindow.class.getName()).log(Level.WARNING, "The folder cannot be opened", unopened);
        }
    }
}
