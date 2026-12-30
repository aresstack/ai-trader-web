package demo.ui.fx.research.sources;

import com.aresstack.aitrader.application.exchanges.QuoteText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceStatus;
import com.aresstack.aitrader.application.sources.SourceStatus.Part;
import com.aresstack.aitrader.application.sources.SourceStatus.State;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings.NewsSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.KeePassAccess;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.stage.Window;
import javafx.util.Duration;

import java.text.Collator;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The window "Datenquellen": every outside provider the program reads, whether it really delivers right now, and
 * the one step that helps where it does not. The states come from the requests the program makes anyway; a window
 * the user opens asks those nobody has needed yet.
 */
final class DataSourcesPanel implements WorkspacePanel {
    /** So often the times are counted on, and a closed KeePass is looked for again. */
    private static final Duration TICK = Duration.seconds(10);
    private static final Collator NAMES = Collator.getInstance(Locale.GERMAN);
    /** What gives nothing comes first when the user sorts by it, what is fine last. */
    private static final List<State> WORST_FIRST = List.of(State.FAILED, State.WAITS, State.PARTLY, State.UNTRIED, State.OFF, State.EMPTY,
            State.ASKING, State.DELIVERS);

    /**
     * How a provider stands in the list.
     *
     * @param asked the user has just asked for it, and the answer is still on its way
     * @param step  what helps; null where there is nothing to do
     * @param when  when it last delivered, in words
     */
    record Seen(SourceStatus status, boolean asked, SourceSteps.Step step, String when) {
        State state() {
            return asked ? State.ASKING : status.state();
        }

        private String way() {
            return step == null ? "" : step.text();
        }

        /** Whether the cells would show the same. */
        private boolean like(Seen other) {
            return other != null && asked == other.asked && status.equals(other.status) && when.equals(other.when) && way().equals(other.way());
        }

        /** The state in words, and what came when it delivers. */
        String text() {
            State state = state();
            if (state != State.DELIVERS) return asked ? state.label() : status.text();
            String parts = status.parts().stream().filter(part -> part.items() > 1).map(Part::text).collect(Collectors.joining(", "));
            return parts.isEmpty() ? state.label() : state.label() + " · " + parts;
        }
    }

    /** One provider in the list. Its cells follow the state, the row stays the same. */
    static final class Row {
        private final String id;
        private final ReadOnlyObjectWrapper<Seen> seen = new ReadOnlyObjectWrapper<>();

        private Row(String id) {
            this.id = id;
        }

        String id() {
            return id;
        }

        Seen seen() {
            return seen.get();
        }
    }

    private final DataSources sources;
    private final Accesses accesses;
    private final ConnectionController broker;
    private final Runnable opened;
    private final FxWorkspace workspace;
    private final Clock clock;
    private final SourceSteps steps;

    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.DATA_SOURCES.label());
    private final BorderPane root = new BorderPane();
    /** In the order of what they are for; the table shows them so until the user sorts. */
    private final ObservableList<Row> rows = FXCollections.observableArrayList();
    private final TableView<Row> table = new TableView<>();
    private final TableColumns columns;
    private final IconButton keys = new IconButton(Icons.PLUG, "Zugänge und Schlüssel");
    /** Those the user has asked for and that have not answered yet. */
    private final Set<String> asked = new HashSet<>();
    private final Timeline clockwork = new Timeline(new KeyFrame(TICK, event -> tick()));
    private final AtomicBoolean pending = new AtomicBoolean();
    private final ChangeListener<ConnectionController.State> login = (state, before, now) -> look();
    private final List<Subscription> watched = new ArrayList<>();
    private boolean closed;

    /**
     * @param accesses null in a program without any
     * @param broker   null without a broker
     * @param gdelt    switches GDELT on or off; blocks
     * @param opened   the user looks at the list: what nobody has asked yet is asked; returns at once
     */
    DataSourcesPanel(DataSources sources, Accesses accesses, ConnectionController broker, Consumer<Boolean> gdelt, Runnable opened,
                     FxWorkspace workspace, Clock clock) {
        this.sources = sources;
        this.accesses = accesses;
        this.broker = broker;
        this.opened = opened;
        this.workspace = workspace;
        this.clock = clock;
        steps = new SourceSteps(accesses, broker, gdelt, new Desk());
        root.getStyleClass().add("sources");
        root.setId("data-sources");
        root.setCenter(table);
        columns = table();
        keys.setId("sources-access");
        keys.setOnAction(event -> access(KeePassAccess.ID));
        watched.add(sources.observe(status -> soon()));
        // Coupled or not, a source without its key says the same; what helps is another step.
        if (accesses != null) watched.add(accesses.keePass().observe(this::soon));
        if (broker != null) broker.stateProperty().addListener(login);
        clockwork.setCycleCount(Animation.INDEFINITE);
        clockwork.play();
        look();
    }

    @Override public void opened() {
        opened.run();
    }

    /** What the steps of the rows lead to. */
    private final class Desk implements SourceSteps.Desk {
        @Override public void ask(String id) {
            DataSourcesPanel.this.ask(List.of(id));
        }

        @Override public boolean asks(String id) {
            return sources.canCheck(id);
        }

        @Override public void keePass() {
            if (accesses != null) work(accesses.keePass()::check);
            DataSourcesPanel.this.ask(rows.stream().filter(row -> SourceSteps.waitsForKeePass(row.seen().status())).map(Row::id).toList());
        }

        @Override public void access(String id) {
            DataSourcesPanel.this.access(id);
        }

        @Override public void feeds() {
            MarketIntelUi.askFeeds(window());
        }

        @Override public void subscriptions() {
            topics();
        }

        @Override public void work(Runnable doing) {
            if (accesses != null) accesses.worker().execute(doing);
            else Thread.ofVirtual().name("data-sources").start(doing);
        }
    }

    private Window window() {
        return root.getScene() == null ? null : root.getScene().getWindow();
    }

    /** Leads to where keys, names and addresses are entered. */
    private void access(String id) {
        if (accesses != null) accesses.open(window(), id);
    }

    // ── The list ───────────────────────────────────────────────

    private TableColumns table() {
        table.setId("data-sources-table");
        SortedList<Row> shown = new SortedList<>(rows);
        shown.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(shown);
        table.setPlaceholder(new EmptyState(Icons.PLUG, "Hier ist noch keine Datenquelle eingerichtet."));
        TableColumn<Row, Seen> name = column("Quelle", "source", Comparator.comparing(seen -> seen.status().source().name(), NAMES), NameCell::new);
        TableColumn<Row, Seen> group = column("Für", "group", Comparator.comparing(seen -> seen.status().source().group()),
                () -> text("source-quiet", seen -> seen.status().source().group().label()));
        TableColumn<Row, Seen> delivers = column("Liefert", "delivers", Comparator.comparing(seen -> seen.status().source().delivers(), NAMES),
                () -> text("source-quiet", seen -> seen.status().source().delivers()));
        TableColumn<Row, Seen> state = column("Stand", "state", Comparator.comparing(seen -> WORST_FIRST.indexOf(seen.state())),
                DataSourcesPanel::stateCell);
        TableColumn<Row, Seen> when = column("Zuletzt", "delivered", Comparator.comparing((Seen seen) -> seen.status().delivered(),
                Comparator.nullsLast(Comparator.<Instant>naturalOrder().reversed())), () -> text("source-quiet", Seen::when));
        TableColumn<Row, Seen> step = column("Nächster Schritt", "step", Comparator.comparing((Seen seen) -> seen.way().isEmpty())
                .thenComparing(Seen::way, NAMES), StepCell::new);
        table.getColumns().setAll(List.of(name, group, delivers, state, when, step));
        table.setRowFactory(view -> new SourceRow());
        // Why something does not come is worth more than what it is for.
        return TableColumns.of(table, "data-sources").always(name, step).fills(state, 320).optional(when, group, delivers).offAtFirst(delivers)
                .explain(state, "Was bei den letzten Abfragen herauskam. Ein Klick auf den Titel holt nach oben, was nicht liefert.")
                .explain(when, "Wann zuletzt wirklich Daten kamen, auch vor dem letzten Neustart.")
                .explain(step, "Was du tun kannst, damit die Quelle liefert.").install();
    }

    private static TableColumn<Row, Seen> column(String title, String id, Comparator<Seen> order, Supplier<TableCell<Row, Seen>> cell) {
        TableColumn<Row, Seen> column = new TableColumn<>(title);
        column.setId(id);
        column.setCellValueFactory(row -> row.getValue().seen.getReadOnlyProperty());
        column.setComparator(order);
        column.setCellFactory(ignored -> cell.get());
        return column;
    }

    private static TableCell<Row, Seen> text(String style, java.util.function.Function<Seen, String> say) {
        TableCell<Row, Seen> cell = new TableCell<>() {
            @Override protected void updateItem(Seen seen, boolean empty) {
                super.updateItem(seen, empty);
                setText(empty || seen == null ? null : say.apply(seen));
            }
        };
        cell.getStyleClass().add(style);
        return cell;
    }

    /** The parts of the subscriptions are called what the user wants to read about. */
    private static TableCell<Row, Seen> stateCell() {
        TableCell<Row, Seen> cell = text("source-state", Seen::text);
        cell.itemProperty().addListener((observable, before, seen) ->
                Confidential.mark(seen != null && seen.status().source().id().equals(SourceCatalog.SUBSCRIPTIONS.id()), cell));
        return cell;
    }

    /** The provider with the sign of its state, so that what is wrong is seen without reading. */
    private static final class NameCell extends TableCell<Row, Seen> {
        private State shown;

        @Override protected void updateItem(Seen seen, boolean empty) {
            super.updateItem(seen, empty);
            State state = empty || seen == null ? null : seen.state();
            setText(state == null ? null : seen.status().source().name());
            if (state == shown) return;
            shown = state;
            setGraphic(state == null ? null : sign(state));
        }

        private static Node sign(State state) {
            Node sign;
            if (state == State.ASKING) {
                ProgressIndicator turning = new ProgressIndicator();
                turning.setMinSize(12, 12);
                turning.setPrefSize(12, 12);
                turning.setMaxSize(12, 12);
                sign = turning;
            } else {
                sign = Icons.of(switch (state) {
                    case DELIVERS, EMPTY -> Icons.CHECK;
                    case PARTLY, FAILED -> Icons.ALERT;
                    case WAITS -> Icons.PLUG;
                    case OFF -> Icons.MINIMIZE;
                    case UNTRIED, ASKING -> Icons.CLOCK;
                }, 13);
            }
            sign.getStyleClass().addAll("source-sign", "source-" + state.name().toLowerCase(Locale.ROOT));
            return sign;
        }
    }

    /** What helps, as a link; while only waiting helps, as words. */
    private static final class StepCell extends TableCell<Row, Seen> {
        private final Hyperlink link = new Hyperlink();

        private StepCell() {
            link.getStyleClass().add("source-step");
            link.setFocusTraversable(false);
            link.setOnAction(event -> {
                link.setVisited(false);
                Seen seen = getItem();
                if (seen != null && seen.step() != null && seen.step().go() != null) seen.step().go().run();
            });
        }

        @Override protected void updateItem(Seen seen, boolean empty) {
            super.updateItem(seen, empty);
            SourceSteps.Step step = empty || seen == null ? null : seen.step();
            boolean waits = step != null && step.go() == null;
            setText(waits ? step.text() : null);
            setGraphic(step == null || waits ? null : link);
            if (step != null) link.setText(step.text());
        }
    }

    /** What the provider is for and on which terms, and what each of its parts brought. */
    private final class SourceRow extends TableRow<Row> {
        private final Tooltip tip = new Tooltip();
        private final ChangeListener<Seen> follow = (seen, before, now) -> show(now);

        private SourceRow() {
            tip.setWrapText(true);
            tip.setMaxWidth(460);
            itemProperty().addListener((observable, before, row) -> {
                if (before != null) before.seen.removeListener(follow);
                if (row != null) row.seen.addListener(follow);
                show(row == null ? null : row.seen());
            });
            ContextMenu menu = new ContextMenu(new MenuItem(""));
            menu.setOnShowing(event -> menu.getItems().setAll(items(getItem())));
            contextMenuProperty().bind(javafx.beans.binding.Bindings.when(emptyProperty()).then((ContextMenu) null).otherwise(menu));
        }

        private void show(Seen seen) {
            getStyleClass().remove("source-out");
            setTooltip(seen == null ? null : tip);
            if (seen == null) return;
            if (seen.state() == State.OFF) getStyleClass().add("source-out");
            tip.setText(about(seen));
        }
    }

    private String about(Seen seen) {
        SourceStatus status = seen.status();
        List<String> lines = new ArrayList<>();
        lines.add(status.source().name() + ": " + status.source().delivers());
        if (!status.source().terms().isEmpty()) lines.add(sentence(status.source().terms()));
        if (status.state() == State.WAITS || status.state() == State.OFF) lines.add(sentence(status.text()));
        for (Part part : status.parts()) {
            String came = part.state() == State.FAILED ? part.reason() : part.state().label()
                    + (part.delivered() == null ? "" : ", " + QuoteText.age(part.delivered(), clock.instant(), clock.getZone()));
            lines.add(part.text() + ": " + came);
        }
        return String.join("\n", lines);
    }

    private static String sentence(String text) {
        return text.isEmpty() ? text : text.substring(0, 1).toUpperCase(Locale.GERMAN) + text.substring(1);
    }

    private List<MenuItem> items(Row row) {
        if (row == null) return List.of();
        SourceStatus status = row.seen().status();
        List<MenuItem> items = new ArrayList<>();
        MenuItem ask = item("Jetzt prüfen", () -> ask(List.of(row.id)));
        if (status.need().missing()) {
            ask.setDisable(true);
            MenuTips.tip(ask, "Geht erst, wenn nichts mehr fehlt: " + status.text() + ".");
        } else if (row.seen().state() == State.ASKING) {
            ask.setDisable(true);
            MenuTips.tip(ask, "Die Antwort ist schon unterwegs.");
        } else if (!sources.canCheck(row.id)) {
            ask.setDisable(true);
            MenuTips.tip(ask, "Diese Quelle wird von selbst gefragt, sobald ein Fenster sie braucht.");
        }
        items.add(ask);
        if (steps.optional(row.id)) {
            boolean off = status.state() == State.OFF;
            items.add(item(off ? "Einschalten" : "Ausschalten", () -> steps.use(row.id, off)));
        }
        if (steps.entered(row.id)) items.add(item("Zugang einrichten …", () -> access(row.id)));
        if (row.id.equals(SourceCatalog.FEEDS.id())) items.add(item("Feeds wählen …", () -> MarketIntelUi.askFeeds(window())));
        if (row.id.equals(SourceCatalog.SUBSCRIPTIONS.id())) {
            items.add(item("Abos öffnen", this::topics));
        }
        return items;
    }

    /** The news window with what the user and the advisors follow; there it is also cancelled. */
    private void topics() {
        workspace.execute(new WorkspaceCommand.ShowNews(NewsSettings.following("")));
    }

    private static MenuItem item(String text, Runnable run) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> run.run());
        return item;
    }

    // ── Keeping up ─────────────────────────────────────────────

    /** Many answers often arrive at once, e.g. one per feed; the list follows them all in one go. */
    private void soon() {
        if (pending.compareAndSet(false, true)) Platform.runLater(this::look);
    }

    /** Takes over how the providers stand now. */
    private void look() {
        pending.set(false);
        if (closed) return;
        List<SourceStatus> now = sources.all();
        // Another set of providers only at the start, while the features still make them known one after the other.
        if (!now.stream().map(status -> status.source().id()).toList().equals(rows.stream().map(Row::id).toList())) {
            rows.setAll(now.stream().map(status -> new Row(status.source().id())).toList());
        }
        for (int i = 0; i < now.size(); i++) {
            SourceStatus status = now.get(i);
            Row row = rows.get(i);
            boolean waiting = asked.contains(row.id);
            Seen next = new Seen(status, waiting, waiting ? null : steps.of(status).orElse(null),
                    status.delivered() == null ? "" : QuoteText.age(status.delivered(), clock.instant(), clock.getZone()));
            if (!next.like(row.seen())) row.seen.set(next);
        }
        long delivering = now.stream().filter(status -> status.state() == State.DELIVERS || status.state() == State.PARTLY).count();
        title.set(PanelKind.DATA_SOURCES.label() + (now.isEmpty() ? "" : " · " + delivering + " von " + now.size() + " liefern"));
    }

    private void tick() {
        look();
        // Nobody tells when the user opens KeePass. Back from there with this window in front of them, they find it noticed;
        // once it is open, everything that waited for it is asked by itself.
        if (accesses != null && accesses.keePass().coupled() && window() != null && window().isFocused()
                && rows.stream().anyMatch(row -> SourceSteps.waitsForKeePass(row.seen().status()))) {
            accesses.worker().execute(accesses.keePass()::look);
        }
    }

    /** Asks these providers now; their rows show it until the answers are there. */
    private void ask(List<String> ids) {
        List<String> now = ids.stream().filter(asked::add).toList();
        if (now.isEmpty()) return;
        look();
        Thread.ofPlatform().daemon().name("data-sources-ask").start(() -> SourceChecks.ask(sources, now, id -> Platform.runLater(() -> {
            asked.remove(id);
            look();
        })));
    }

    // ── The window ─────────────────────────────────────────────

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<Node> headerControls() {
        return accesses == null ? List.of() : List.of(keys);
    }

    @Override public List<MenuItem> options() {
        // The frame of a window in the middle has a sign for it, that of a side window has not.
        return List.of(item("Alle jetzt prüfen", this::refresh), columns.menu());
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void refresh() {
        ask(SourceChecks.all(sources, clock.instant()));
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        closed = true;
        clockwork.stop();
        watched.forEach(Subscription::close);
        if (broker != null) broker.stateProperty().removeListener(login);
    }
}
