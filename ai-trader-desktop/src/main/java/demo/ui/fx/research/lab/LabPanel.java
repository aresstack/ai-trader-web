package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.python.Calculation;
import com.aresstack.aitrader.application.python.Calculations;
import com.aresstack.aitrader.application.python.PythonReport;
import com.aresstack.aitrader.application.python.ReadyQuestion;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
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
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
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
 * user clicks one of the {@link QuestionPage ready questions} or writes a script, the advisors calculate through their
 * tools; everything lands here. The window only shows and starts, running and keeping is the work of {@link Calculations}.
 */
public final class LabPanel implements WorkspacePanel {
    /** Angle brackets, as programs use them for code. */
    static final String SCRIPT = "M8.5 7 L3.5 12 L8.5 17 M15.5 7 L20.5 12 L15.5 17";
    private static final String AGAIN = "Neu rechnen mit den Daten von jetzt", RUN = "Skript rechnen";
    private static final String EXAMPLE = "desk.prices(\"SAP\", days=365)[\"close\"].plot(title=\"SAP\")";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm");

    private final Calculations calculations;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.LAB.label());
    private final BorderPane root = new BorderPane();
    private final CompactComboBox<Calculation> results = new CompactComboBox<>(LabPanel::name);
    private final IconButton run = new IconButton(Icons.PLAY, AGAIN);
    private final ToggleIconButton script = new ToggleIconButton(SCRIPT, "Skript zeigen und ändern");
    private final IconButton add = new IconButton(Icons.PLUS, "Neue Auswertung");
    private final ProgressIndicator turning = new ProgressIndicator();
    private final Label busy = new Label();
    private final IconButton stop = new IconButton(Icons.STOP, "Anhalten");
    private final HBox running = new HBox(6, turning, busy, stop);
    private final TextArea code = new TextArea();
    private final LabPage page;
    private final QuestionPage questions;
    private final EmptyState empty = new EmptyState(Icons.FLASK, "");
    private final SplitPane split;
    private final MenuItem delete = new MenuItem("Auswertung löschen");
    private final Timeline seconds = new Timeline(new KeyFrame(Duration.seconds(1), event -> tick()));
    private final Runnable listener = () -> Platform.runLater(this::reload);
    private final Subscription asks;
    private List<Calculation> known = List.of();
    private Calculation shown;
    /** The user wants to ask something new although there are results. */
    private boolean asking;
    /** The question just asked, until its answer is there. */
    private String asked;
    /** What the script's field held when it was filled; anything else is the user's own work and stays. */
    private String filled = "";
    /** What the user wrote and has not run, while the field holds something else. */
    private String draft = "";
    private boolean filling, closed;

    /**
     * @param widened told how wide a chart may be whenever that changes
     * @param ask     from where the user comes with a security
     */
    LabPanel(Calculations calculations, IntConsumer widened, LabMarkets markets, AskLab ask, DesktopContext context, FxWorkspace workspace) {
        this.calculations = calculations;
        page = new LabPage(widened);
        questions = new QuestionPage(calculations, markets, context, workspace, new QuestionPage.Host() {
            @Override public void ask(ReadyQuestion question, String key, String name) {
                LabPanel.this.ask(question, key, name);
            }

            @Override public void writeScript() {
                write();
            }
        });
        split = new SplitPane(new StackPane(page, questions, empty));
        root.getStyleClass().add("lab");

        results.setId("lab-results");
        results.setPromptText("Auswertung");
        results.setAccessibleText("Auswertung");
        results.setMinWidth(90);
        results.setPrefWidth(420);
        results.setMaxWidth(420);
        results.setVisibleRowCount(16);
        results.setCellFactory(list -> new Entry());
        results.setButtonCell(new Chosen());
        results.valueProperty().addListener((property, before, value) -> {
            if (!filling && value != null) show(value);
        });
        run.setId("lab-run");
        AdvisorMay.press(run).setOnAction(event -> run());
        script.setId("lab-script");
        script.selectedProperty().addListener((property, before, on) -> script(on));
        add.setId("lab-add");
        add.setOnAction(event -> askAnew());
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
        display(null);
        enable();
        asks = ask.window(workspace, instrument -> {
            questions.about(instrument);
            askAnew();
        });
        // The first look at the kept results reads them from the disk, with all their charts.
        Thread.ofVirtual().name("lab-results").start(() -> {
            List<Calculation> kept = calculations.list();
            Platform.runLater(() -> {
                if (closed) return;
                calculations.listen(listener);
                // They are no news, so whoever is asking something already goes on.
                known = kept;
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

    /** The chosen result; the field says what it is for while none is. */
    private final class Chosen extends ListCell<Calculation> {
        @Override protected void updateItem(Calculation calculation, boolean none) {
            super.updateItem(calculation, none);
            setText(none || calculation == null ? results.getPromptText() : name(calculation));
        }
    }

    // ── What is shown ──────────────────────────────────────────

    /** Takes over what came, went or changed; a new result is shown at once unless the user is writing a script. */
    private void reload() {
        if (closed) return;
        List<Calculation> now = calculations.list();
        Calculation next = now.stream().filter(one -> known.stream().noneMatch(old -> old == one)).findFirst().orElse(null);
        if (next == null || writing() && !next.code().equals(code.getText())) next = kept(now);
        boolean waiting = asking || asked != null || script.isSelected();
        if (next == null && !waiting && !now.isEmpty()) next = now.get(0);
        known = now;
        choose(now, next);
        if (next == null) blank();
        else if (next != shown) show(next);
        questions.refresh();
        busy();
        enable();
    }

    private void choose(List<Calculation> now, Calculation value) {
        filling = true;
        if (!results.getItems().equals(now)) results.getItems().setAll(now);
        results.setValue(value);
        filling = false;
        results.setDisable(now.isEmpty());
    }

    private Calculation kept(List<Calculation> now) {
        return shown == null ? null : now.stream().filter(one -> one.number() == shown.number()).findFirst().orElse(null);
    }

    private void show(Calculation calculation) {
        boolean keep = writing() && !calculation.code().equals(code.getText());
        shown = calculation;
        asking = false;
        if (!keep) fill(calculation.code());
        enable();
        Thread.ofVirtual().name("lab-pictures").start(() -> {
            Map<PythonReport.Picture, Image> images = LabPage.decode(calculation);
            Platform.runLater(() -> {
                if (closed || shown != calculation) return;
                page.show(calculation, images);
                display(page);
                busy();
            });
        });
    }

    /** No result to show: the questions, what is being calculated, or a script of the user's that has not run. */
    private void blank() {
        shown = null;
        Optional<Calculations.Running> now = calculations.running();
        String title = asking ? null : now.map(Calculations.Running::title).orElse(asked);
        if (title != null) {
            empty.loading(title).action("Anhalten", () -> {
                empty.action(null, null);
                calculations.stop();
            });
            display(empty);
        } else if (script.isSelected()) {
            empty.show(Icons.FLASK, "Noch nicht gerechnet").reason(null).action(null, null);
            display(empty);
        } else if (calculations.obstacle().isPresent()) {
            empty.show(Icons.PLUG, calculations.obstacle().get()).reason(null).action(null, null);
            display(empty);
        } else {
            display(questions);
        }
    }

    /** What fills the window; null for nothing yet. Where the questions stand already, nothing leads to them. */
    private void display(Node content) {
        for (Node one : List.of(page, questions, empty)) one.setVisible(one == content);
        add.setDisable(content == questions);
    }

    private void busy() {
        Optional<Calculations.Running> now = calculations.running();
        // Otherwise the middle of the window says the same.
        running.setVisible(now.isPresent() && !empty.isVisible());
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

    // ── The questions ──────────────────────────────────────────

    /** The page with the questions, whatever is shown. */
    private void askAnew() {
        asking = true;
        fill("");
        script.setSelected(false);
        choose(known, null);
        blank();
        busy();
        enable();
    }

    /** An answer from an earlier day is there at once, and the one of today follows it. */
    private void ask(ReadyQuestion question, String key, String name) {
        if (calculations.running().isPresent() || asked != null) return;
        asking = false;
        asked = question.title(name);
        script.setSelected(false);
        Calculation before = calculations.answered(question, key, name).orElse(null);
        choose(known, before);
        if (before != null) show(before);
        else blank();
        enable();
        Thread.ofVirtual().name("lab").start(() -> {
            try {
                calculations.answer(question, key, name, "");
            } finally {
                Platform.runLater(() -> {
                    asked = null;
                    reload();
                });
            }
        });
    }

    // ── The script ─────────────────────────────────────────────

    /** Whether the script's field holds something of the user's that no result has yet. */
    private boolean writing() {
        return script.isSelected() && !code.getText().equals(filled);
    }

    private void fill(String text) {
        String before = code.getText();
        if (!before.equals(filled) && !before.isBlank()) draft = before;
        filled = text;
        if (!before.equals(text)) code.setText(text);
    }

    private void script(boolean on) {
        if (on && !split.getItems().contains(code)) {
            split.getItems().add(0, code);
            split.setDividerPositions(0.38);
            // Whoever opens a script is about to run one, and goes on with what they began.
            calculations.warmUp();
            if (shown == null && code.getText().isEmpty()) code.setText(draft);
        } else if (!on) {
            split.getItems().remove(code);
        }
        if (shown == null && asked == null) {
            // Without a result there is the script or the questions.
            asking = !on;
            blank();
        }
        busy();
        enable();
    }

    /** An empty field for a script of the user's own. */
    private void write() {
        asking = false;
        shown = null;
        choose(known, null);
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
            if (draft.equals(text)) draft = "";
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
        run.setDisable(calculations.running().isPresent() || asked != null || own && (code.getText().isBlank() || !script.isSelected()));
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
        asks.close();
        questions.close();
    }
}
