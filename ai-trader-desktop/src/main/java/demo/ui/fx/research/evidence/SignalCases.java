package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.PastCase;
import com.aresstack.aitrader.domain.evidence.PastCases;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CellTip;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.StyleSwitch;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.text.Collator;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The cases behind a hit rate, the newest first: when which share gave the signal, how its price went before and after, and
 * what a purchase had brought, with the share and with a typical warrant. For one share every case, those that still run
 * among them.
 */
final class SignalCases extends VBox {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final double LINE = 78;
    /** The names of the columns and four cases, as in the list of the shares. */
    private static final double LEAST = 124;
    /** Most answers come sooner; until then the list stays as it is, so that it does not flicker. */
    private static final Duration PATIENCE = Duration.millis(150);

    /**
     * What is listed.
     *
     * @param isin       one share; empty for all of them
     * @param days       trading days the share would have been held
     * @param measuredAt when the figures were put together: with new ones the same cases are read again
     */
    record Wish(EvidenceSubject signal, Situation situation, String isin, String name, int days, Instant measuredAt) {
        boolean one() {
            return !isin.isEmpty();
        }

        /** Whether only the time of the measurement is another one. */
        boolean again(Wish before) {
            return before != null && equals(new Wish(before.signal, before.situation, before.isin, before.name, before.days, measuredAt));
        }
    }

    /** Looks the cases up; on a worker. An {@link IllegalArgumentException} says in words for the user why there are none. */
    interface Reader {
        PastCases read(Wish wish) throws Exception;
    }

    private final Executor worker;
    private final Reader reader;
    private final SignalShares.Reader prices;
    private final SignalShares.Acts acts;
    private final Supplier<Boolean> current;
    private final Label note = new Label();
    private final TableView<PastCase> table = new TableView<>();
    private final TableColumn<PastCase, PastCase> name;
    private final TableColumns columns;
    private final CellTip tips = new CellTip();
    private final EmptyState empty = new EmptyState(Icons.TARGET, "");
    private final PauseTransition patience = new PauseTransition(PATIENCE);
    /** What the list shows or is about to show; null as long as nobody has looked. */
    private Wish wish;
    private int days = EvidenceReport.HEADLINE_DAYS;
    /** Counts the wishes, so that nobody looks for what is no longer wanted. */
    private volatile int turn;

    /**
     * @param workspace seen from the window the list is in; may be null
     * @param prices    reads the prices of a share, for what else can be done with it
     * @param current   whether the measurement follows the rules in force
     * @param warrants  whether what a warrant had brought is of use to the user
     */
    SignalCases(Executor worker, FxWorkspace workspace, Reader reader, SignalShares.Reader prices, SignalShares.Acts acts, Supplier<Boolean> current, boolean warrants) {
        super(4);
        this.worker = worker;
        this.reader = reader;
        this.prices = prices;
        this.acts = acts;
        this.current = current;
        note.getStyleClass().add("muted");
        note.setId("signal-cases-note");
        note.setWrapText(true);
        note.setMinHeight(Region.USE_PREF_SIZE);
        say("", "");
        table.setId("signal-cases");
        table.setAccessibleText("Frühere Fälle des Signals");
        table.setPlaceholder(empty);
        table.setMinHeight(LEAST);
        VBox.setVgrow(table, Priority.ALWAYS);
        name = column("Aktie", Comparator.comparing(PastCase::name, Collator.getInstance(Locale.GERMAN)), () -> new TextCell(PastCase::name));
        TableColumn<PastCase, PastCase> day = column("Signal am", Comparator.comparing(PastCase::day).reversed(), () -> new TextCell(one -> DAY.format(one.day())));
        TableColumn<PastCase, PastCase> course = column("Verlauf", null, CourseCell::new);
        TableColumn<PastCase, PastCase> move = column("Danach", Comparator.comparing(PastCase::move, Comparator.nullsLast(Comparator.reverseOrder())), MoveCell::new);
        TableColumn<PastCase, PastCase> warrant = column("Schein", Comparator.comparing(PastCase::warrant, Comparator.nullsLast(Comparator.reverseOrder())),
                () -> new TextCell(one -> one.warrant() == null ? "–" : EvidenceText.whole(one.warrant())));
        course.setPrefWidth(LINE);
        if (!warrants) table.getColumns().remove(warrant);
        columns = TableColumns.of(table, "signal-cases").always(name, day, move).fills(name, 110).optional(warrant, course).numbers(move, warrant)
                .explain(day, "Der Handelstag, mit dessen Schlusskurs das Signal gegeben war")
                .explain(course, "Der Kurs der Wochen vor dem Signal und danach bis zum Ende der Haltedauer. Die feine Linie ist der Tag des Signals.")
                .explain(move, "Was nach der gewählten Haltedauer herausgekommen wäre: gekauft zum ersten Kurs am Tag nach dem Signal, ohne Kosten")
                .explain(warrant, EvidenceText.WARRANT).install();
        table.setRowFactory(view -> new Row());
        ListPick.in(table, workspace, SignalCases::share).by(SignalCases::key).does((one, chart) -> stored(one,
                found -> acts.pick(one.isin(), found.map(known -> InstrumentTransfer.of(known.instrument(), known.listing())).orElse(share(one)), chart)));
        InstrumentDrag.source(table, () -> Optional.ofNullable(table.getSelectionModel().getSelectedItem()).map(SignalCases::share));
        patience.setOnFinished(event -> {
            table.getItems().clear();
            say("", "");
            empty.loading("Die Fälle werden gesucht");
        });
        getChildren().addAll(note, table);
    }

    private static InstrumentTransfer share(PastCase one) {
        return InstrumentTransfer.byId(one.isin(), one.name());
    }

    /** Finds the share with its venue: it stands with the stored prices, so that nothing here needs a connection. */
    private void stored(PastCase one, Consumer<Optional<SignalCourse.Prices>> then) {
        SignalDay signal = new SignalDay(one.isin(), one.name(), one.market(), wish.signal().id(), one.day());
        worker.execute(() -> {
            Optional<SignalCourse.Prices> found = prices.read(signal);
            Platform.runLater(() -> then.accept(found));
        });
    }

    private static String key(PastCase one) {
        return one.isin() + " " + one.day();
    }

    void show(Wish next) {
        if (next.equals(wish)) return;
        boolean quietly = next.again(wish);
        wish = next;
        int mine = ++turn;
        if (!quietly) patience.playFromStart();
        worker.execute(() -> {
            if (mine != turn) return;
            PastCases found = PastCases.none(next.days());
            String trouble = "";
            try {
                found = reader.read(next);
            } catch (IllegalArgumentException told) {
                trouble = told.getMessage();
            } catch (Exception failure) {
                trouble = "Die Fälle sind gerade nicht zu haben.";
            }
            PastCases cases = found;
            String problem = trouble;
            Platform.runLater(() -> {
                if (mine == turn) fill(next, cases, problem);
            });
        });
    }

    private void fill(Wish wanted, PastCases cases, String problem) {
        patience.stop();
        days = wanted.days();
        columns.show(name, !wanted.one());
        String marked = marked();
        table.getItems().setAll(table.getComparator() == null ? cases.newest() : cases.newest().stream().sorted(table.getComparator()).toList());
        mark(marked);
        if (cases.newest().isEmpty()) {
            say("", "");
            empty.show(Icons.TARGET, !problem.isEmpty() ? problem : !current.get() ? "Gerade wird nach geänderten Regeln neu gemessen, danach sind die Fälle wieder da."
                    : !wanted.one() ? "In dieser Lage kam das Signal bisher nicht vor."
                    : wanted.name() + (wanted.situation().days().isEmpty() ? " hat dieses Signal in den gemessenen Kursen nie gezeigt." : " hat dieses Signal in dieser Lage nie gezeigt."));
        } else if (wanted.one()) {
            Expectation expectation = wanted.signal().expectation();
            say(EvidenceText.counted(cases, expectation), usual(wanted, cases, expectation) + "So wenige Fälle können Zufall sein. Ob das Signal etwas taugt, zeigt die Trefferquote über alle Aktien.");
        } else {
            int listed = cases.newest().size();
            // How many there are in all stands in the record, which leaves out those nothing can be compared with. A second number beside it would only confuse.
            say((cases.finished() > listed ? "Die neuesten " + EvidenceText.number(listed) + " Fälle" : "Alle Fälle") + ", " + days + (days == 1 ? " Tag" : " Tage") + " gehalten",
                    "Nur Fälle, deren Haltedauer vorbei ist. Ein paar davon zählt die Trefferquote nicht mit, weil es am selben Tag zu wenige vergleichbare Aktien gab.");
        }
    }

    private static String usual(Wish wanted, PastCases cases, Expectation expectation) {
        double share = expectation == Expectation.LOWER ? cases.usualLower() : cases.usualHigher();
        if (Double.isNaN(share)) return "";
        return "An beliebigen Tagen" + (wanted.situation().days().isEmpty() ? "" : " dieser Lage") + " stand " + wanted.name() + " nach " + EvidenceText.tradingDays(cases.days()) + " in "
                + Math.round(share) + " % der Fälle " + (expectation == Expectation.LOWER ? "tiefer" : "höher") + ". ";
    }

    private void say(String text, String more) {
        note.setText(text);
        note.setTooltip(more.isEmpty() ? null : MeasureState.tip(more));
        note.setVisible(!text.isEmpty());
        note.setManaged(!text.isEmpty());
    }

    private String marked() {
        PastCase one = table.getSelectionModel().getSelectedItem();
        return one == null ? "" : key(one);
    }

    /** The case the user has marked stays marked when the list is read again. */
    private void mark(String key) {
        if (key.isEmpty() || key.equals(marked())) return;
        table.getSelectionModel().clearSelection();
        for (int i = 0; i < table.getItems().size(); i++) if (key(table.getItems().get(i)).equals(key)) table.getSelectionModel().clearAndSelect(i);
    }

    /** Stops looking. */
    void close() {
        turn++;
        patience.stop();
    }

    private TableColumn<PastCase, PastCase> column(String title, Comparator<PastCase> order, Supplier<TableCell<PastCase, PastCase>> cell) {
        TableColumn<PastCase, PastCase> column = new TableColumn<>(title);
        column.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue()));
        column.setCellFactory(ignored -> cell.get());
        column.setSortable(order != null);
        if (order != null) column.setComparator(order);
        table.getColumns().add(column);
        return column;
    }

    private final class Row extends TableRow<PastCase> {
        private ContextMenu open;

        Row() {
            setOnContextMenuRequested(event -> {
                PastCase one = getItem();
                if (one == null) return;
                if (open != null) open.hide();
                double x = event.getScreenX(), y = event.getScreenY();
                event.consume();
                stored(one, found -> {
                    if (found.isEmpty() || !one.equals(getItem()) || getScene() == null) return;
                    List<MenuItem> items = acts.menu(found.get(), this);
                    open = new ContextMenu(items.toArray(MenuItem[]::new));
                    if (!items.isEmpty()) open.show(this, x, y);
                });
            });
        }
    }

    private static class TextCell extends TableCell<PastCase, PastCase> {
        private final Function<PastCase, String> text;

        TextCell(Function<PastCase, String> text) {
            this.text = text;
        }

        @Override protected void updateItem(PastCase one, boolean empty) {
            super.updateItem(one, empty);
            setText(empty || one == null ? null : text.apply(one));
        }
    }

    private final class MoveCell extends TextCell {
        MoveCell() {
            super(one -> one.move() == null ? "–" : (one.passed() < days ? "bisher " : "") + EvidenceText.percent(one.move()));
            tips.on(this, () -> getItem() == null ? "" : EvidenceText.told(getItem(), days));
        }

        @Override protected void updateItem(PastCase one, boolean empty) {
            super.updateItem(one, empty);
            Double move = empty || one == null ? null : one.move();
            // What is shown as 0,0 has no direction.
            StyleSwitch.move(this, move == null || Math.abs(move) < 0.05 ? 0 : move);
        }
    }

    private static final class CourseCell extends TableCell<PastCase, PastCase> {
        private final Sparkline line = new Sparkline();

        CourseCell() {
            line.setPrefWidth(LINE);
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        @Override protected void updateItem(PastCase one, boolean empty) {
            super.updateItem(one, empty);
            if (empty || one == null) {
                setGraphic(null);
                return;
            }
            line.around(one.closes(), one.signal());
            setGraphic(line);
        }
    }
}
