package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The shares that show a signal at the moment, with the day they gave it and how they went since. Where none does, the ones
 * that gave it last. One click hands a share to the linked windows, a second one opens its chart.
 */
final class SignalShares extends VBox {
    /** So far back the signals of every share are kept. */
    private static final int LONGEST = 60;
    /** Prices are read share by share; so many are shown together, or the table would be drawn anew for each. */
    private static final int TOGETHER = 20;
    /** So many shares keep their prices for the next signal. */
    private static final int KEPT = 400;
    private static final double LINE = 78;
    /** The names of the columns and four shares: with fewer in sight the list is of little use. */
    private static final double LEAST = 124;

    /** What can be done with a share of the list. */
    interface Acts {
        void follow(SignalCourse.Prices share);

        void open(SignalCourse.Prices share);

        List<MenuItem> menu(SignalCourse.Prices share, Node owner);
    }

    /** Reads the stored prices of a share; on a worker. */
    interface Reader {
        Optional<SignalCourse.Prices> read(SignalDay signal);
    }

    /** @param prices null until they are read */
    private record Line(SignalDay signal, SignalCourse.Prices prices, SignalCourse course) {
        static Line of(SignalDay signal, SignalCourse.Prices prices) {
            return new Line(signal, prices, prices == null ? null : prices.since(signal.day()).orElse(null));
        }
    }

    private final Evidence evidence;
    private final Executor worker;
    private final Reader reader;
    private final Acts acts;
    private final Label title = new Label();
    private final Label note = new Label();
    private final TableView<Line> table = new TableView<>();
    private final EmptyState empty = new EmptyState(Icons.TARGET, "");
    private Consumer<Situation.Phase> onPhase = phase -> { };
    private final Map<String, SignalCourse.Prices> known = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, SignalCourse.Prices> eldest) {
            return size() > KEPT;
        }
    };
    /** The list as it is on screen; null for one that has to be filled anew. */
    private List<SignalDay> shown;
    /** Counts the lists, so that prices for one that is gone are not looked for any longer. */
    private volatile int turn;
    /** The share the user clicked before its prices were there. */
    private String following = "";
    private String focus = "";
    private boolean filling;

    SignalShares(Evidence evidence, Executor worker, Reader reader, Acts acts) {
        super(4);
        this.evidence = evidence;
        this.worker = worker;
        this.reader = reader;
        this.acts = acts;
        getStyleClass().add("signal-shares");
        title.getStyleClass().add("heading");
        title.setId("signal-shares-title");
        // In line with the title of the record beside it.
        title.setMinHeight(Ui.CONTROL_HEIGHT);
        note.getStyleClass().add("muted");
        note.setId("signal-shares-note");
        note.setWrapText(true);
        note.setMinHeight(Region.USE_PREF_SIZE);
        table.setId("signal-shares");
        table.setAccessibleText("Aktien, die das Signal zeigen");
        table.setPlaceholder(empty);
        table.setMinHeight(LEAST);
        VBox.setVgrow(table, Priority.ALWAYS);
        TableColumn<Line, Line> name = column("Aktie", Comparator.comparing((Line line) -> line.signal().name(), Collator.getInstance(Locale.GERMAN)),
                () -> new TextCell(line -> line.signal().name(), line -> ""));
        TableColumn<Line, Line> day = column("Signal am", Comparator.comparing((Line line) -> line.signal().day()).reversed(),
                () -> new TextCell(line -> HitRateLine.day(line.signal().day()), line -> ""));
        TableColumn<Line, Line> course = column("Verlauf", null, CourseCell::new);
        TableColumn<Line, Line> since = column("Seitdem", Comparator.comparing((Line line) -> line.course() == null ? null : line.course().since(),
                Comparator.nullsLast(Comparator.reverseOrder())), SinceCell::new);
        course.setPrefWidth(LINE);
        TableColumns.of(table, "signal-shares").always(name, day, since).fills(name, 110).optional(course).numbers(since)
                .explain(day, "Der Handelstag, mit dessen Schlusskurs das Signal gegeben war")
                .explain(course, "Der Kurs der Wochen vor dem Signal und seitdem. Die feine Linie ist der Schlusskurs am Tag des Signals.")
                .explain(since, "Vom Schlusskurs am Tag des Signals bis zum neuesten Schlusskurs").install();
        table.setRowFactory(view -> new Row());
        table.getSelectionModel().selectedItemProperty().addListener((observable, before, line) -> {
            if (!filling && line != null) follow(line);
        });
        table.setOnKeyPressed(event -> {
            if (event.getCode() != KeyCode.ENTER) return;
            selected().ifPresent(acts::open);
            event.consume();
        });
        InstrumentDrag.source(table, () -> selected().map(share -> InstrumentTransfer.of(share.instrument(), share.listing())));
        getChildren().addAll(title, note, table);
    }

    /** Told when the user wants the present state of the market instead of the chosen one. */
    void onPhase(Consumer<Situation.Phase> listener) {
        onPhase = listener;
    }

    /** @param recent how many trading days back a signal still counts as shown now */
    void show(String signal, Situation situation, int recent) {
        List<SignalDay> now = evidence.showing(signal, situation, recent);
        List<SignalDay> last = now.isEmpty() ? evidence.showing(signal, situation, LONGEST) : List.of();
        title.setText(now.isEmpty() ? "Gerade bei keiner Aktie" : now.size() == 1 ? "Gerade bei einer Aktie" : "Gerade bei " + EvidenceText.number(now.size()) + " Aktien");
        title.setTooltip(MeasureState.tip("Gezeigt " + within(recent) + ", " + situation.text() + "."));
        note.setText(last.isEmpty() ? "" : "In den letzten " + LONGEST + " Handelstagen " + (last.size() == 1 ? "bei einer:" : "bei " + EvidenceText.number(last.size()) + ":"));
        note.setVisible(!last.isEmpty());
        note.setManaged(!last.isEmpty());
        if (now.isEmpty() && last.isEmpty()) none(situation);
        put(now.isEmpty() ? last : now);
    }

    /** "am letzten Handelstag" or "in den letzten 3 Handelstagen". */
    static String within(int recent) {
        return recent == 1 ? "am letzten Handelstag" : "in den letzten " + recent + " Handelstagen";
    }

    private void none(Situation situation) {
        Situation.Phase present = evidence.phase(situation.market());
        if (situation.phase() != Situation.Phase.ANY && present != Situation.Phase.ANY && present != situation.phase()) {
            empty.show(Icons.TARGET, switch (present) {
                case RISING -> "Der Gesamtmarkt steigt gerade, in dieser Lage ist jetzt keine Aktie.";
                case FALLING -> "Der Gesamtmarkt fällt gerade, in dieser Lage ist jetzt keine Aktie.";
                default -> "Der Gesamtmarkt ist gerade unentschieden, in dieser Lage ist jetzt keine Aktie.";
            }).action("Lage von heute zeigen", () -> onPhase.accept(present));
        } else {
            empty.show(Icons.TARGET, "Auch in den letzten " + LONGEST + " Handelstagen hat es keine gezeigt.").action(null, null);
        }
    }

    private void put(List<SignalDay> signals) {
        if (signals.equals(shown)) return;
        shown = signals;
        int mine = ++turn;
        filling = true;
        try {
            List<Line> lines = signals.stream().map(signal -> Line.of(signal, known.get(signal.isin()))).toList();
            table.getItems().setAll(table.getComparator() == null ? lines : lines.stream().sorted(table.getComparator()).toList());
        } finally {
            filling = false;
        }
        focus(focus);
        List<SignalDay> missing = signals.stream().filter(signal -> !known.containsKey(signal.isin())).toList();
        if (!missing.isEmpty()) worker.execute(() -> read(missing, mine));
    }

    private void read(List<SignalDay> missing, int mine) {
        Map<String, SignalCourse.Prices> found = new HashMap<>();
        for (SignalDay signal : missing) {
            if (mine != turn) return;
            reader.read(signal).ifPresent(prices -> found.put(signal.isin(), prices));
            if (found.size() < TOGETHER && signal != missing.getLast()) continue;
            Map<String, SignalCourse.Prices> together = Map.copyOf(found);
            found.clear();
            Platform.runLater(() -> learn(together));
        }
    }

    private void learn(Map<String, SignalCourse.Prices> found) {
        known.putAll(found);
        filling = true;
        try {
            for (int i = 0; i < table.getItems().size(); i++) {
                Line line = table.getItems().get(i);
                if (line.prices() == null && found.containsKey(line.signal().isin())) table.getItems().set(i, Line.of(line.signal(), found.get(line.signal().isin())));
            }
            if (!table.getSortOrder().isEmpty()) table.sort();
        } finally {
            filling = false;
        }
        focus(focus);
        if (found.containsKey(following)) {
            String wanted = following;
            following = "";
            acts.follow(found.get(wanted));
        }
    }

    /** The prices of the shares are of another day now. */
    void forget() {
        known.clear();
        shown = null;
    }

    /** Marks the share the other windows look at, if it is in the list. */
    void focus(String isin) {
        focus = isin == null ? "" : isin;
        int at = -1;
        for (int i = 0; i < table.getItems().size(); i++) if (table.getItems().get(i).signal().isin().equalsIgnoreCase(focus)) at = i;
        if (table.getSelectionModel().getSelectedIndex() == at) return;
        filling = true;
        try {
            if (at < 0) table.getSelectionModel().clearSelection();
            else table.getSelectionModel().clearAndSelect(at);
        } finally {
            filling = false;
        }
    }

    private void follow(Line line) {
        focus = line.signal().isin();
        following = "";
        if (line.prices() != null) acts.follow(line.prices());
        else following = line.signal().isin();
    }

    private Optional<SignalCourse.Prices> selected() {
        return Optional.ofNullable(table.getSelectionModel().getSelectedItem()).map(Line::prices);
    }

    /** Stops reading. */
    void close() {
        turn++;
    }

    private TableColumn<Line, Line> column(String title, Comparator<Line> order, java.util.function.Supplier<TableCell<Line, Line>> cell) {
        TableColumn<Line, Line> column = new TableColumn<>(title);
        column.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue()));
        column.setCellFactory(ignored -> cell.get());
        column.setSortable(order != null);
        if (order != null) column.setComparator(order);
        table.getColumns().add(column);
        return column;
    }

    private final class Row extends TableRow<Line> {
        private ContextMenu open;

        Row() {
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && getItem() != null && getItem().prices() != null) acts.open(getItem().prices());
            });
            setOnContextMenuRequested(event -> {
                if (getItem() == null || getItem().prices() == null) return;
                if (open != null) open.hide();
                List<MenuItem> items = new ArrayList<>(acts.menu(getItem().prices(), this));
                open = new ContextMenu(items.toArray(MenuItem[]::new));
                if (!items.isEmpty()) open.show(this, event.getScreenX(), event.getScreenY());
                event.consume();
            });
        }
    }

    private static class TextCell extends TableCell<Line, Line> {
        private final Function<Line, String> text, tip;

        TextCell(Function<Line, String> text, Function<Line, String> tip) {
            this.text = text;
            this.tip = tip;
        }

        @Override protected void updateItem(Line line, boolean empty) {
            super.updateItem(line, empty);
            boolean none = empty || line == null;
            setText(none ? null : text.apply(line));
            String told = none ? "" : tip.apply(line);
            setTooltip(told.isEmpty() ? null : MeasureState.tip(told));
        }
    }

    private static final class SinceCell extends TextCell {
        SinceCell() {
            super(line -> line.course() == null || line.course().since() == null ? "–" : EvidenceText.percent(line.course().since()),
                    line -> line.course() == null ? "" : line.course().since() == null ? "Das Signal ist vom neuesten Handelstag."
                            : "Schlusskurs vom " + HitRateLine.day(line.course().newest()) + " gegen den vom " + HitRateLine.day(line.signal().day()));
        }

        @Override protected void updateItem(Line line, boolean empty) {
            super.updateItem(line, empty);
            Double since = empty || line == null || line.course() == null ? null : line.course().since();
            // What is shown as 0,0 has no direction.
            StyleSwitch.move(this, since == null || Math.abs(since) < 0.05 ? 0 : since);
        }
    }

    private static final class CourseCell extends TableCell<Line, Line> {
        private final Sparkline line = new Sparkline();

        CourseCell() {
            line.setPrefWidth(LINE);
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        @Override protected void updateItem(Line shown, boolean empty) {
            super.updateItem(shown, empty);
            if (empty || shown == null) {
                setGraphic(null);
                return;
            }
            if (shown.course() == null) line.clear();
            else line.show(shown.course().closes(), shown.course().signal());
            setGraphic(line);
        }
    }
}
