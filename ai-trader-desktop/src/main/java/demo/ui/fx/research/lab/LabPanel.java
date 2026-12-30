package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.python.Calculation;
import com.aresstack.aitrader.application.python.Calculations;
import com.aresstack.aitrader.application.python.PythonReport;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.ui.Toolbar;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntConsumer;

/**
 * "Forschungslabor": the results of the calculations in Python, one at a time, with the script behind each of them. The
 * advisors calculate through their tools and the user in the script's field; both land here. The window only shows and
 * starts, running and keeping is the work of {@link Calculations}.
 */
public final class LabPanel implements WorkspacePanel {
    /** Angle brackets, as programs use them for code. */
    private static final String SCRIPT = "M8.5 7 L3.5 12 L8.5 17 M15.5 7 L20.5 12 L15.5 17";
    private static final String AGAIN = "Neu rechnen mit den Daten von jetzt", RUN = "Skript rechnen";
    private static final String EXAMPLE = "desk.prices(\"SAP\", days=365)[\"close\"].plot(title=\"SAP\")";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm");

    private final Calculations calculations;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.LAB.label());
    private final BorderPane root = new BorderPane();
    private final CompactComboBox<Calculation> results = new CompactComboBox<>(LabPanel::name);
    private final IconButton run = new IconButton(Icons.PLAY, AGAIN);
    private final ToggleIconButton script = new ToggleIconButton(SCRIPT, "Skript zeigen und ändern");
    private final IconButton add = new IconButton(Icons.PLUS, "Eigenes Skript schreiben");
    private final ProgressIndicator turning = new ProgressIndicator();
    private final Label busy = new Label();
    private final IconButton stop = new IconButton(Icons.STOP, "Anhalten");
    private final HBox running = new HBox(6, turning, busy, stop);
    private final TextArea code = new TextArea();
    private final LabPage page;
    private final EmptyState empty = new EmptyState(Icons.FLASK, "");
    private final SplitPane split;
    private final MenuItem delete = new MenuItem("Auswertung löschen");
    private final Timeline seconds = new Timeline(new KeyFrame(Duration.seconds(1), event -> tick()));
    private final Runnable listener = () -> Platform.runLater(this::reload);
    private List<Calculation> known = List.of();
    private Calculation shown;
    /** What the script's field held when it was filled; anything else is the user's own work and stays. */
    private String filled = "";
    private boolean filling, closed;

    /** @param widened told how wide a chart may be whenever that changes */
    LabPanel(Calculations calculations, IntConsumer widened) {
        this.calculations = calculations;
        page = new LabPage(widened);
        split = new SplitPane(new StackPane(page, empty));
        root.getStyleClass().add("lab");

        results.setId("lab-results");
        results.setPromptText("Auswertung");
        results.setAccessibleText("Auswertung");
        results.setMinWidth(90);
        results.setPrefWidth(420);
        results.setMaxWidth(420);
        results.setVisibleRowCount(16);
        results.setCellFactory(list -> new Entry());
        results.valueProperty().addListener((property, before, value) -> {
            if (!filling && value != null) show(value);
        });
        run.setId("lab-run");
        AdvisorMay.press(run).setOnAction(event -> run());
        script.setId("lab-script");
        script.selectedProperty().addListener((property, before, on) -> script(on));
        add.setId("lab-add");
        add.setOnAction(event -> write());
        turning.setMinSize(14, 14);
        turning.setPrefSize(14, 14);
        turning.setMaxSize(14, 14);
        busy.setId("lab-busy");
        busy.getStyleClass().add("lab-busy");
        busy.setTextOverrun(OverrunStyle.ELLIPSIS);
        busy.setMinWidth(0);
        stop.setId("lab-stop");
        stop.setOnAction(event -> {
            stop.setDisable(true);
            calculations.stop();
        });
        running.getStyleClass().add("lab-running");
        running.managedProperty().bind(running.visibleProperty());
        running.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox.setHgrow(results, Priority.SOMETIMES);
        root.setTop(new Toolbar(results, run, script, add, gap, running));

        code.setId("lab-code");
        code.getStyleClass().add("lab-code");
        code.setStyle(LabPage.MONO);
        code.setPromptText(EXAMPLE);
        code.setAccessibleText("Skript");
        code.addEventFilter(KeyEvent.KEY_PRESSED, this::typed);
        code.textProperty().addListener((property, before, text) -> enable());
        split.setOrientation(Orientation.VERTICAL);
        SplitPane.setResizableWithParent(code, false);
        root.setCenter(split);

        delete.setOnAction(event -> delete());
        seconds.setCycleCount(Animation.INDEFINITE);
        page.setVisible(false);
        empty.setVisible(false);
        enable();
        // The first look at the kept results reads them from the disk, with all their charts.
        Thread.ofVirtual().name("lab-results").start(() -> {
            calculations.list();
            Platform.runLater(() -> {
                if (closed) return;
                calculations.listen(listener);
                reload();
            });
        });
    }

    private static String name(Calculation calculation) {
        return calculation.number() + " · " + calculation.title();
    }

    /** One result in the list: its question, and when it was calculated. */
    private static final class Entry extends ListCell<Calculation> {
        private final Label name = new Label(), time = new Label();
        private final HBox row = new HBox(10, name, time);

        Entry() {
            getStyleClass().add("lab-entry");
            name.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(name, Priority.ALWAYS);
            time.getStyleClass().add("lab-time");
            time.setMinWidth(USE_PREF_SIZE);
        }

        @Override protected void updateItem(Calculation calculation, boolean none) {
            super.updateItem(calculation, none);
            setGraphic(none || calculation == null ? null : row);
            if (none || calculation == null) return;
            name.setText(name(calculation));
            time.setText(calculation.report().ok() ? TIME.format(calculation.at().atZone(ZoneId.systemDefault())) : "nicht fertig geworden");
        }
    }

    // ── What is shown ──────────────────────────────────────────

    /** Takes over what came, went or changed; a new result is shown at once unless the user is writing a script. */
    private void reload() {
        if (closed) return;
        List<Calculation> now = calculations.list();
        Calculation next = now.stream().filter(one -> known.stream().noneMatch(old -> old == one)).findFirst().orElse(null);
        if (next == null || writing() && !next.code().equals(code.getText())) next = kept(now);
        if (next == null && !writing() && !script.isSelected() && !now.isEmpty()) next = now.get(0);
        known = now;
        filling = true;
        results.getItems().setAll(now);
        results.setValue(next);
        filling = false;
        results.setDisable(now.isEmpty());
        if (next == null) blank();
        else if (next != shown) show(next);
        busy();
        enable();
    }

    private Calculation kept(List<Calculation> now) {
        return shown == null ? null : now.stream().filter(one -> one.number() == shown.number()).findFirst().orElse(null);
    }

    private void show(Calculation calculation) {
        boolean keep = writing() && !calculation.code().equals(code.getText());
        shown = calculation;
        if (!keep) fill(calculation.code());
        enable();
        Thread.ofVirtual().name("lab-pictures").start(() -> {
            Map<PythonReport.Picture, Image> images = LabPage.decode(calculation);
            Platform.runLater(() -> {
                if (closed || shown != calculation) return;
                page.show(calculation, images);
                page.setVisible(true);
                empty.setVisible(false);
            });
        });
    }

    /** Nothing to show: no result yet, or a script of the user's that has not run. */
    private void blank() {
        shown = null;
        page.setVisible(false);
        empty.setVisible(true);
        Optional<Calculations.Running> now = calculations.running();
        if (now.isPresent()) {
            empty.loading(now.get().title()).action("Anhalten", () -> {
                empty.action(null, null);
                calculations.stop();
            });
        } else if (known.isEmpty() && !script.isSelected()) {
            empty.show(Icons.FLASK, "Noch keine Auswertung").reason(null).action("Berater fragen", () -> AdvisorComposer.get().open());
            calculations.obstacle().ifPresent(reason -> empty.show(Icons.PLUG, reason).action(null, null));
        } else {
            empty.show(Icons.FLASK, "Noch nicht gerechnet").reason(null).action(null, null);
        }
    }

    private void busy() {
        Optional<Calculations.Running> now = calculations.running();
        // Without a result on the page, its place says the same.
        running.setVisible(now.isPresent() && shown != null);
        if (now.isPresent()) {
            tick();
            seconds.play();
        } else {
            seconds.stop();
            stop.setDisable(false);
        }
    }

    private void tick() {
        calculations.running().ifPresent(now -> {
            long since = Math.max(0, java.time.Duration.between(now.since(), Instant.now()).toSeconds());
            busy.setText(now.title() + (since > 0 ? " · " + since + " s" : ""));
        });
    }

    // ── The script ─────────────────────────────────────────────

    /** Whether the script's field holds something of the user's that no result has yet. */
    private boolean writing() {
        return script.isSelected() && !code.getText().equals(filled);
    }

    private void fill(String text) {
        filled = text;
        if (!code.getText().equals(text)) code.setText(text);
    }

    private void script(boolean on) {
        if (on && !split.getItems().contains(code)) {
            split.getItems().add(0, code);
            split.setDividerPositions(0.38);
            // Whoever opens a script is about to run one.
            calculations.warmUp();
        } else if (!on) {
            split.getItems().remove(code);
        }
        if (shown == null) blank();
        enable();
    }

    /** An empty field for a script of the user's own. */
    private void write() {
        filling = true;
        results.setValue(null);
        filling = false;
        shown = null;
        fill("");
        script.setSelected(true);
        blank();
        enable();
        code.requestFocus();
    }

    private void run() {
        String text = code.getText();
        boolean own = shown == null || script.isSelected() && !text.equals(shown.code());
        if (calculations.running().isPresent() || own && text.isBlank()) return;
        if (own) {
            String name = title(text, shown == null ? "Eigenes Skript" : shown.title());
            filled = text;
            Thread.ofVirtual().name("lab").start(() -> calculations.run(name, text, ""));
        } else {
            int number = shown.number();
            Thread.ofVirtual().name("lab").start(() -> calculations.again(number));
        }
    }

    /** A comment in the first line says what a script is about. */
    static String title(String code, String otherwise) {
        String first = code.strip().lines().findFirst().orElse("");
        String said = first.startsWith("#") ? first.replaceFirst("^#+", "").strip() : "";
        return said.isEmpty() ? otherwise : said;
    }

    private void typed(KeyEvent event) {
        if (event.getCode() == KeyCode.ENTER && event.isShortcutDown()) {
            run();
            event.consume();
        } else if (event.getCode() == KeyCode.TAB && !event.isShortcutDown() && !event.isShiftDown()) {
            code.replaceSelection("    ");
            event.consume();
        } else if (event.getCode() == KeyCode.ENTER && !event.isShiftDown() && !event.isAltDown()) {
            // As deep as the line before, one step deeper after a colon.
            String before = code.getText(0, code.getCaretPosition());
            String line = before.substring(before.lastIndexOf('\n') + 1);
            String depth = line.substring(0, line.length() - line.stripLeading().length());
            code.replaceSelection("\n" + depth + (line.stripTrailing().endsWith(":") ? "    " : ""));
            event.consume();
        }
    }

    // ── What can be done right now ─────────────────────────────

    private void enable() {
        boolean own = shown == null || script.isSelected() && !code.getText().equals(shown.code());
        run.setTooltipText(own ? RUN + "  (Strg+Enter)" : AGAIN);
        run.setDisable(calculations.running().isPresent() || own && code.getText().isBlank());
        delete.setDisable(shown == null);
    }

    private void delete() {
        Calculation gone = shown;
        if (gone == null) return;
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION, "„" + gone.title() + "“ mit Skript und Ergebnis löschen?", ButtonType.OK, ButtonType.CANCEL);
        ask.setTitle("Auswertung löschen");
        ask.setHeaderText(null);
        if (root.getScene() != null) ask.initOwner(root.getScene().getWindow());
        Dialogs.decorate(ask);
        if (ask.showAndWait().filter(ButtonType.OK::equals).isEmpty()) return;
        fill(code.getText());
        shown = null;
        calculations.delete(gone.number());
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        return List.of(delete);
    }

    @Override public Presentable presentable() {
        return page.isVisible() ? page : null;
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    /** The arrow in the window's frame: the same question to the data of now. */
    @Override public void refresh() {
        if (shown != null) run();
    }

    @Override public void apply(PanelState state) {
        // Nothing of this window is part of the workspace.
    }

    @Override public void selectionChanged(Selection selection) {
        // A result belongs to its question, not to the instrument of the moment.
    }

    @Override public void close() {
        closed = true;
        seconds.stop();
        calculations.unlisten(listener);
    }
}
