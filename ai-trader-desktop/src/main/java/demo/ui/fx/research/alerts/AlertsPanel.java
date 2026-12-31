package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.ListCondition;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.notify.NoticeCenter;
import demo.ui.fx.notify.NoticeTimes;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.TextWidths;
import demo.ui.fx.watchlist.ShortName;
import demo.ui.fx.workspace.DesktopContext;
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
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.util.Duration;

import java.text.Collator;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The window of the alarms: what has gone off on top, then what is being watched, the nearest first. It shows how far
 * each one still is and follows the prices by itself.
 */
final class AlertsPanel implements WorkspacePanel {
    /** Rows change their places at most so often, so that nothing jumps away under the mouse; milliseconds. */
    private static final long ORDER_EVERY = 5_000;
    /** From here on an alarm is as good as there; percent. */
    private static final double CLOSE = 1;
    private static final String FILTER = "filter";
    /** A bell that is crossed out. */
    private static final String BELL_OFF = Icons.BELL + " M4 3.5 L20 20.5";
    private static final Collator NAMES = Collator.getInstance(Locale.GERMAN);
    private static final String STAND_ID = "stand";
    /** The fonts of the cells, for whoever has to know a width before anything is drawn; how far it still is may be drawn bold. */
    private static final Font NAME = Font.font("Segoe UI", 12), ABOUT = Font.font("Segoe UI", 11), STAND = Font.font("Segoe UI", FontWeight.BOLD, 12);
    /** The two buttons that answer a proposal. */
    private static final double ANSWERS = 40;

    /** What of the alarms is shown. */
    private enum Show { ALL, WATCHED, GONE_OFF, FOCUS }

    /** One alarm in the list. Its cells follow the values, the row stays the same. */
    static final class Row {
        private final String id;
        private final ReadOnlyObjectWrapper<AlertView> view = new ReadOnlyObjectWrapper<>();
        private final ReadOnlyObjectWrapper<AlertCourse.Course> course = new ReadOnlyObjectWrapper<>(AlertCourse.Course.NONE);

        private Row(AlertView view) {
            id = view.alert().id();
            this.view.set(view);
        }

        AlertView view() {
            return view.get();
        }

        private Alert alert() {
            return view.get().alert();
        }
    }

    private final AlertDesk desk;
    private final AlertActions actions;
    private final AlertSupplies supplies;
    private final AlertPlaces places;
    private final NoticeCenter center;
    private final AlertUndo undo;
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final AlertMemo memo;
    private final Function<AlertView, Optional<Runnable>> trigger;
    private final Clock clock;

    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.ALERTS.label());
    private final BorderPane root = new BorderPane();
    private final TableView<Row> table = new TableView<>();
    private final ObservableList<Row> rows = FXCollections.observableArrayList();
    private final TableColumn<Row, AlertView> what = column("Alarm", "what", Comparator.comparing(view -> view.alert().text(), NAMES), () -> text((cell, view) -> {
        cell.setText(what(view));
        Confidential.mark(!view.alert().note().isEmpty(), cell);
        cell.setTooltip(new Tooltip(all(view)));
    }));
    private final TableColumns columns;
    private final Label status = new Label();
    private final ChoiceMenu<Show> filter = new ChoiceMenu<>("Welche Alarme die Liste zeigt");
    private final IconButton add = new IconButton(Icons.PLUS, "Alarm setzen");
    private final EmptyState nothing = new EmptyState(Icons.BELL, "");
    private final AlertCourses courses;
    private final Map<String, Row> known = new HashMap<>();
    private final Timeline clockwork = new Timeline(new KeyFrame(Duration.seconds(1), event -> look()));
    private final Subscription changes, elsewhere;
    private final Runnable gone;
    /** What the user has come for from a notice: on top until they look for something else, though it counts as seen by now. */
    private Set<String> brought = Set.of();
    /** The security the user is working with in the other windows. */
    private Selection focus;
    private long ordered;
    /** One of the rows is being dragged to another window. */
    private boolean leaving;
    private boolean closed;

    /**
     * @param trigger lets an alarm go off by hand, which only the demo can
     * @param gone    told when the window is closed
     */
    AlertsPanel(AlertDesk desk, AlertActions actions, AlertSupplies supplies, AlertPlaces places, NoticeCenter center, DesktopContext context,
                FxWorkspace workspace, AlertMemo memo, Function<AlertView, Optional<Runnable>> trigger, Clock clock, Runnable gone) {
        this.desk = desk;
        this.actions = actions;
        this.supplies = supplies;
        this.places = places;
        this.center = center;
        undo = new AlertUndo(desk, center::mention, clock);
        this.context = context;
        this.workspace = workspace;
        this.memo = memo;
        this.trigger = trigger;
        this.clock = clock;
        this.gone = gone;
        courses = new AlertCourses(context, clock, this::look);
        root.getStyleClass().add("alerts");
        root.setId("alerts-window");
        columns = table();
        root.setCenter(table);
        status.getStyleClass().add("panel-status");
        status.setId("alerts-status");
        status.setMaxWidth(Double.MAX_VALUE);
        status.setTooltip(new Tooltip());
        root.setBottom(status);
        root.setTop(head());
        InstrumentDrag.source(table, () -> {
            Optional<InstrumentTransfer> taken = selected().size() == 1 ? transfer(selected().getFirst().alert()) : Optional.empty();
            leaving = taken.isPresent();
            return taken;
        });
        table.addEventHandler(DragEvent.DRAG_DONE, event -> leaving = false);
        InstrumentDrag.target(root, dropped -> {
            // One of its own rows let go inside the window was only on its way out.
            if (leaving) return;
            Point2D middle = root.localToScreen(root.getWidth() / 2 - AlertInput.WIDTH / 2, 40);
            actions.open(root, middle.getX(), middle.getY(), dropped.resolved() ? dropped.instrument() : null, dropped.listing(), null);
        });
        changes = desk.onChange(() -> Platform.runLater(this::look));
        elsewhere = workspace.onEvent(event -> follow());
        follow();
        clockwork.setCycleCount(Animation.INDEFINITE);
        clockwork.play();
        look();
    }

    // ── The table ──────────────────────────────────────────────

    private TableColumns table() {
        table.setId("alerts-table");
        table.setItems(rows);
        table.setPlaceholder(nothing);
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        TableColumn<Row, AlertView> state = column("", "state", Comparator.comparing(AlertView::state), StateCell::new);
        TableColumn<Row, AlertView> name = column("Name", "name", Comparator.comparing(AlertsPanel::name, NAMES), NameCell::new);
        TableColumn<Row, AlertView> price = column("Kurs", "price", Comparator.comparing((AlertView view) -> view.spot() == null ? null : view.spot().price(),
                Comparator.nullsLast(Comparator.naturalOrder())), () -> text((cell, view) -> {
                    cell.setText(view.spot() == null ? "" : AlertText.price(view.spot().price(), AlertWords.followed(view)));
                    boolean other = view.follows() != null && view.alert().instrument() != null && !view.follows().instrumentId().equals(view.alert().instrument().id());
                    cell.setTooltip(view.spot() == null ? null : new Tooltip((other ? "Kurs des Basiswerts\n" : "") + view.follows().venue() + ", "
                            + NoticeTimes.moment(view.spot().time(), clock.instant(), clock.getZone())));
                }));
        TableColumn<Row, AlertView> stand = column("Stand", STAND_ID, AlertView.NEAREST_FIRST, StandCell::new);
        TableColumn<Row, AlertCourse.Course> course = new TableColumn<>("Verlauf");
        course.setId("course");
        course.setSortable(false);
        course.setCellValueFactory(cell -> cell.getValue().course.getReadOnlyProperty());
        course.setCellFactory(ignored -> new CourseCell());
        course.setPrefWidth(100);
        TableColumn<Row, AlertView> every = column("Wie oft", "every", Comparator.comparing(view -> view.alert().repeating()),
                () -> text((cell, view) -> cell.setText(view.alert().repeating() ? "jedes Mal" : "einmal")));
        TableColumn<Row, AlertView> until = column("Gilt bis", "until", Comparator.comparing((AlertView view) -> view.alert().until(),
                Comparator.nullsLast(Comparator.naturalOrder())), () -> text((cell, view) -> cell.setText(AlertWords.until(view.alert(), clock.getZone()))));
        TableColumn<Row, AlertView> by = column("Von", "by", Comparator.comparing(view -> view.alert().by(), NAMES),
                () -> text((cell, view) -> cell.setText(view.alert().by().isEmpty() ? "mir" : view.alert().by())));
        TableColumn<Row, AlertView> created = column("Gesetzt", "created", Comparator.comparing(view -> view.alert().created()),
                () -> text((cell, view) -> cell.setText(NoticeTimes.moment(view.alert().created(), clock.instant(), clock.getZone()))));
        table.getColumns().setAll(List.of(state, name, what, price, stand, course, every, until, by, created));
        state.setMinWidth(30);
        state.setMaxWidth(30);
        state.setResizable(false);
        table.setSortPolicy(sorted -> {
            if (brought.isEmpty()) arrange();
            else bring(Set.of());
            return true;
        });
        table.setRowFactory(view -> new AlertRow());
        // Several alarms can wait for the same security, and one about all shares or a date has none at all.
        ListPick.in(table, workspace, row -> transfer(row.alert()).orElse(null)).by(row -> row.id).everyRow().does(this::pick);
        table.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.DELETE) remove(selected());
            else if (event.getCode() == KeyCode.SPACE) selected().forEach(this::toggle);
            else return;
            event.consume();
        });
        menu();
        // Without room for a column of its own the alarm stands below the name, so nothing of it is lost in a narrow window.
        what.visibleProperty().addListener((observable, before, visible) -> lines());
        return TableColumns.of(table, "alerts").always(state, name, stand).fills(name).fills(what, 130).optional(what, price, course, until, every, by, created)
                .numbers(price, stand).offAtFirst(every, until, by, created)
                .explain(state, "Ob der Alarm gerade beobachtet wird. Ein Klick schaltet ihn aus und wieder ein.")
                .explain(stand, "Wie weit der Kurs noch weg ist. Nach dem Auslösen: wann und zu welchem Kurs.")
                .explain(course, "Der Kurs der letzten Wochen und die Marke, bei der der Alarm kommt.")
                .explain(by, "Wer den Alarm gesetzt hat: du selbst, ein Berater oder ein anderer Teil des Programms.").install();
    }

    /** Whether the alarm stands below the name of its security. */
    private boolean twoLines() {
        return !what.isVisible() && TableColumns.on(table) != null && TableColumns.on(table).isWanted(what);
    }

    private void lines() {
        boolean two = twoLines();
        if (table.getStyleClass().contains("two-lines") == two) return;
        if (two) table.getStyleClass().add("two-lines");
        else table.getStyleClass().remove("two-lines");
        table.refresh();
        TableColumns.on(table).refresh();
    }

    private static TableColumn<Row, AlertView> column(String title, String id, Comparator<AlertView> order, Supplier<TableCell<Row, AlertView>> cell) {
        TableColumn<Row, AlertView> column = new TableColumn<>(title);
        column.setId(id);
        column.setCellValueFactory(row -> row.getValue().view.getReadOnlyProperty());
        column.setComparator(order);
        column.setCellFactory(ignored -> cell.get());
        return column;
    }

    private static TableCell<Row, AlertView> text(BiConsumer<TableCell<Row, AlertView>, AlertView> show) {
        return new TableCell<>() {
            @Override protected void updateItem(AlertView view, boolean empty) {
                super.updateItem(view, empty);
                if (empty || view == null) {
                    setText(null);
                    setTooltip(null);
                } else {
                    show.accept(this, view);
                }
            }
        };
    }

    private static String name(AlertView view) {
        return view.alert().name().isEmpty() ? "Alle Werte" : view.alert().name();
    }

    /** The same where there is no room for all of it: of an alarm for a list the name of the list alone. */
    private static String brief(AlertView view) {
        return view.alert().condition() instanceof ListCondition list ? list.name() : name(view);
    }

    /** What it waits for, which security of a list is nearest to that, and why it was set. */
    private static String what(AlertView view) {
        String note = view.alert().note(), text = (view.state() == AlertView.State.PROPOSED ? "Vorschlag: " : "") + view.alert().text()
                + AlertWords.next(view).map(part -> "  ·  am nächsten: " + part.alert().name()).orElse("");
        return note.isEmpty() ? text : text + "  ·  " + note.replaceAll("\\s+", " ");
    }

    private String all(AlertView view) {
        return AlertWords.all(view, clock.instant(), clock.getZone());
    }

    /** The symbol of an alarm, which switches it as well. */
    private final class StateCell extends TableCell<Row, AlertView> {
        private final IconButton symbol = new IconButton(Icons.BELL, "");

        private StateCell() {
            getStyleClass().add("alert-state");
            symbol.setOnAction(event -> {
                if (getTableRow() != null && getTableRow().getItem() != null) toggle(getTableRow().getItem());
            });
        }

        @Override protected void updateItem(AlertView view, boolean empty) {
            super.updateItem(view, empty);
            setGraphic(empty || view == null ? null : symbol);
            if (empty || view == null) return;
            symbol.setIcon(switch (view.state()) {
                case FRESH, ARMED -> Icons.BELL;
                case PROPOSED -> Icons.BULB;
                case WAITING -> Icons.CLOCK;
                case DONE -> Icons.CHECK;
                case OFF, EXPIRED -> BELL_OFF;
            });
            symbol.setTooltipText(AlertWords.symbol(view));
        }
    }

    /** How far it still is. A proposal is answered right here. */
    private final class StandCell extends TableCell<Row, AlertView> {
        private final IconButton yes = new IconButton(Icons.CHECK, "Setzen"), no = new IconButton(Icons.CLOSE, "Ablehnen");
        private final HBox answers = new HBox(yes, no);

        private StandCell() {
            getStyleClass().add("alert-stand");
            answers.getStyleClass().add("alert-answers");
            yes.setOnAction(event -> answer(desk::arm));
            no.setOnAction(event -> answer(desk::remove));
        }

        private void answer(Consumer<String> say) {
            if (getItem() != null) say.accept(getItem().alert().id());
        }

        @Override protected void updateItem(AlertView view, boolean empty) {
            super.updateItem(view, empty);
            boolean there = !empty && view != null;
            boolean asks = there && view.state() == AlertView.State.PROPOSED;
            setText(there && !asks ? AlertWords.stand(view, clock.instant(), clock.getZone()) : null);
            setTooltip(there ? new Tooltip(all(view)) : null);
            setGraphic(asks ? answers : null);
            getStyleClass().remove("alert-close");
            if (there && view.state() == AlertView.State.ARMED && view.distance() != null && view.mark() != null && !view.beyond() && view.distance().percent() < CLOSE) {
                getStyleClass().add("alert-close");
            }
        }
    }

    /** The security; in a narrow window with the alarm below it. Both lines go on into the column beside, as far as nothing stands there. */
    private final class NameCell extends TableCell<Row, AlertView> {
        /** Between a name and what stands in the same line. */
        private static final double GAP = 10;
        private final Label name = new Label(), about = new Label();
        private String whole = "", brief = "";
        /** What the column beside needs in the line of the name. */
        private double stand;
        private final Region both = new VBox(name, about) {
            // The columns are measured before anything is on screen, and there a label has no width yet.
            @Override protected double computePrefWidth(double height) {
                return Math.max(TextWidths.of(whole, NAME), TextWidths.of(about.getText(), ABOUT));
            }

            @Override protected double computeMinWidth(double height) {
                return 0;
            }

            @Override protected void layoutChildren() {
                double beside = beside(), room = getWidth() + Math.max(0, beside - stand - GAP);
                String fitting = TextWidths.of(whole, name.getFont()) + 1 <= room ? whole : ShortName.of(brief, room, part -> TextWidths.of(part, name.getFont()) + 1);
                if (!fitting.equals(name.getText())) name.setText(fitting);
                double above = name.prefHeight(-1), below = about.prefHeight(-1), top = snapPositionY(Math.max(0, (getHeight() - above - below) / 2));
                name.resizeRelocate(0, top, room, above);
                about.resizeRelocate(0, top + above, getWidth() + beside, below);
            }
        };

        private NameCell() {
            getStyleClass().add("alert-name");
            about.getStyleClass().add("alert-about");
            setContentDisplay(ContentDisplay.LEFT);
            // A cell cuts off what is wider than itself; here it is meant to be.
            skinProperty().addListener((observable, before, skin) -> setClip(null));
        }

        @Override protected void updateItem(AlertView view, boolean empty) {
            super.updateItem(view, empty);
            boolean two = !empty && view != null && twoLines();
            setText(empty || view == null || two ? null : name(view));
            setGraphic(two ? both : null);
            setTooltip(empty || view == null ? null : new Tooltip(all(view)));
            if (!two) return;
            whole = name(view);
            brief = brief(view);
            about.setText(what(view));
            Confidential.mark(!view.alert().note().isEmpty(), about);
            stand = view.state() == AlertView.State.PROPOSED ? ANSWERS : TextWidths.of(AlertWords.stand(view, clock.instant(), clock.getZone()), STAND);
            both.requestLayout();
        }

        /** The width of the column that says how far the alarm still is, when it is the next one. */
        private double beside() {
            int next = table.getVisibleLeafIndex(getTableColumn()) + 1;
            return next > 0 && next < table.getVisibleLeafColumns().size() && STAND_ID.equals(table.getVisibleLeafColumn(next).getId())
                    ? table.getVisibleLeafColumn(next).getWidth() : 0;
        }
    }

    private static final class CourseCell extends TableCell<Row, AlertCourse.Course> {
        private final AlertCourse line = new AlertCourse();

        @Override protected void updateItem(AlertCourse.Course course, boolean empty) {
            super.updateItem(course, empty);
            setGraphic(empty || course == null ? null : line);
            if (empty || course == null) return;
            line.show(course);
        }
    }

    /** What has gone off stands out, what is not watched steps back. */
    private final class AlertRow extends TableRow<Row> {
        private final ChangeListener<AlertView> follow = (observable, before, now) -> look(now);

        private AlertRow() {
            itemProperty().addListener((observable, before, row) -> {
                if (before != null) before.view.removeListener(follow);
                if (row != null) row.view.addListener(follow);
                look(row == null ? null : row.view());
            });
        }

        private void look(AlertView view) {
            getStyleClass().removeAll("alert-fresh", "alert-quiet", "alert-proposed");
            if (view == null) return;
            if (brought.contains(view.alert().id())) {
                getStyleClass().add("alert-fresh");
                return;
            }
            switch (view.state()) {
                case FRESH -> getStyleClass().add("alert-fresh");
                case PROPOSED -> getStyleClass().add("alert-proposed");
                case DONE, OFF, EXPIRED -> getStyleClass().add("alert-quiet");
                default -> { }
            }
        }
    }

    // ── Keeping up ─────────────────────────────────────────────

    /** Takes over how the alarms stand now. */
    private void look() {
        if (closed) return;
        List<AlertView> all = desk.views();
        List<AlertView> shown = Stream.concat(all.stream().filter(this::wanted), reported()).toList();
        Set<String> ids = new HashSet<>();
        boolean moved = shown.size() != rows.size();
        for (AlertView view : shown) {
            ids.add(view.alert().id());
            Row row = known.get(view.alert().id());
            if (row == null) {
                known.put(view.alert().id(), row = new Row(view));
                moved = true;
            } else if (!view.equals(row.view())) {
                moved |= view.state() != row.view().state();
                row.view.set(view);
            }
            course(row);
        }
        moved |= known.keySet().retainAll(ids);
        long now = System.currentTimeMillis();
        if (moved || now - ordered > ORDER_EVERY && !(table.getContextMenu() != null && table.getContextMenu().isShowing())) arrange();
        summary(all);
    }

    /** What single securities of a list have reported and the user has seen: while they ask for it, or have come for it. */
    private Stream<AlertView> reported() {
        boolean every = filter.value() == Show.GONE_OFF;
        if (!every && brought.isEmpty()) return Stream.empty();
        return desk.reported().stream().filter(view -> !view.alert().unseen() && (every || brought.contains(view.alert().id())))
                .map(view -> new AlertView(view.alert(), AlertView.State.DONE, "", view.spot(), view.mark(), null, false, view.follows()));
    }

    /** Puts these alarms on top, whatever the list shows else, until the user sorts it or chooses what it shows. */
    void bring(Collection<String> alarms) {
        brought = Set.copyOf(alarms);
        if (!brought.isEmpty()) filter.setWanted(Show.ALL);
        look();
        arrange();
        table.refresh();
        if (!brought.isEmpty()) table.scrollTo(0);
    }

    private void course(Row row) {
        AlertView view = row.view();
        // What is over needs no price any more; it keeps the picture it had.
        if (view.state() == AlertView.State.OFF || view.state() == AlertView.State.EXPIRED || view.state() == AlertView.State.DONE) return;
        List<Double> closes = courses.of(view.follows() != null ? view.follows() : view.alert().listing());
        if (closes.isEmpty()) return;
        List<Double> prices = new ArrayList<>(closes);
        if (view.spot() != null) prices.add(view.spot().price().doubleValue());
        AlertCourse.Course next = new AlertCourse.Course(prices, view.mark() == null ? null : view.mark().doubleValue());
        if (!next.equals(row.course.get())) row.course.set(next);
    }

    /** Puts the rows in order: as the user has sorted them, else what matters most on top. */
    private void arrange() {
        ordered = System.currentTimeMillis();
        Comparator<Row> order = table.getComparator() != null && !table.getSortOrder().isEmpty() ? table.getComparator()
                : Comparator.comparing(Row::view, AlertView.NEAREST_FIRST);
        List<Row> next = known.values().stream().sorted(Comparator.comparing(Row::view, AlertView.NEAREST_FIRST)).sorted(order)
                .sorted(Comparator.comparing(row -> !brought.contains(row.id))).toList();
        if (next.equals(rows)) return;
        Set<Row> chosen = new HashSet<>(selected());
        rows.setAll(next);
        table.getSelectionModel().clearSelection();
        for (int i = 0; i < next.size(); i++) if (chosen.contains(next.get(i))) table.getSelectionModel().select(i);
    }

    private boolean wanted(AlertView view) {
        return switch (filter.value()) {
            case ALL -> true;
            case WATCHED -> view.state() == AlertView.State.ARMED || view.state() == AlertView.State.WAITING;
            case GONE_OFF -> view.state() == AlertView.State.FRESH || view.state() == AlertView.State.DONE
                    || view.alert().repeating() && view.alert().last() != null;
            // An alarm on a warrant is one on its share as well, and one for a whole list is one on each of its securities.
            case FOCUS -> aboutFocus(view.alert()) || view.parts().stream().map(AlertView::alert).anyMatch(this::aboutFocus);
        };
    }

    private boolean aboutFocus(Alert alert) {
        return alert.instrument() != null && subject(alert.instrument()).equals(subject(focus.instrument()));
    }

    private String subject(Instrument instrument) {
        return supplies.subject(instrument).id();
    }

    /** "7 beobachtet · 2 ausgelöst · 1 wartet"; why something waits stands in the tooltip. */
    private void summary(List<AlertView> all) {
        Map<AlertView.State, Long> count = all.stream().collect(Collectors.groupingBy(AlertView::state, Collectors.counting()));
        long fresh = count.getOrDefault(AlertView.State.FRESH, 0L), waiting = count.getOrDefault(AlertView.State.WAITING, 0L);
        long proposed = count.getOrDefault(AlertView.State.PROPOSED, 0L);
        List<String> parts = new ArrayList<>();
        if (fresh > 0) parts.add(fresh + " ausgelöst");
        if (proposed > 0) parts.add(proposed + (proposed == 1 ? " Vorschlag" : " Vorschläge"));
        parts.add(count.getOrDefault(AlertView.State.ARMED, 0L) + " beobachtet");
        if (waiting > 0) parts.add(waiting + (waiting == 1 ? " wartet" : " warten"));
        status.setText(String.join(" · ", parts));
        status.getTooltip().setText(waiting == 0 ? "Alle eingeschalteten Alarme werden beobachtet."
                : "Gerade nicht beobachtet:\n" + all.stream().filter(view -> view.state() == AlertView.State.WAITING)
                        .collect(Collectors.groupingBy(AlertView::waiting, Collectors.counting())).entrySet().stream()
                        .map(reason -> reason.getKey() + (reason.getValue() > 1 ? " (" + reason.getValue() + ")" : "")).sorted().collect(Collectors.joining("\n")));
        if (all.isEmpty()) nothing.show(Icons.BELL, "Noch kein Alarm gesetzt.").action("Alarm setzen", this::set);
        else nothing.show(Icons.BELL, "Davon gibt es gerade keinen.").action("Alle zeigen", () -> show(Show.ALL));
    }

    // ── Above the table ────────────────────────────────────────

    private Node head() {
        filter.setId("alerts-filter");
        filter.add(Show.ALL, "Alle").add(Show.WATCHED, "Überwacht").add(Show.GONE_OFF, "Ausgelöst").add(Show.FOCUS, "Nur ein Wert");
        focused();
        for (Show one : Show.values()) if (one.name().equals(memo.text(FILTER))) filter.setWanted(one);
        filter.setOnChosen(chosen -> {
            memo.text(FILTER, filter.wanted().name());
            bring(Set.of());
        });
        add.setId("alerts-add");
        // It only opens the strip; what is in it counts once the user has set it.
        AdvisorMay.press(add).setOnAction(event -> set());
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        HBox head = new HBox(filter, between, add);
        head.getStyleClass().add("toolbar");
        return head;
    }

    private void show(Show what) {
        filter.setWanted(what);
        memo.text(FILTER, what.name());
        bring(Set.of());
    }

    private void focused() {
        filter.setAvailable(Show.FOCUS, focus != null, focus == null ? "Nur der Wert im Fokus" : "Nur " + supplies.subject(focus.instrument()).name(), "keiner gewählt");
    }

    /** For the security the user is looking at; the strip lets them take another one. */
    private void set() {
        Node anchor = add.getScene() == null ? root : add;
        Bounds at = anchor.localToScreen(anchor.getBoundsInLocal());
        if (at == null) return;
        double x = anchor == add ? at.getMinX() : at.getCenterX() - AlertInput.WIDTH / 2, y = anchor == add ? at.getMaxY() + 4 : at.getMinY() + 40;
        actions.open(anchor, x, y, focus == null ? null : focus.instrument(), focus == null ? null : focus.listing(), null);
    }

    @Override public List<MenuItem> options() {
        MenuItem seen = item("Alle gesehen", desk::allSeen);
        seen.setDisable(desk.unseen().isEmpty());
        List<String> done = desk.views().stream().filter(view -> view.state() == AlertView.State.DONE || view.state() == AlertView.State.EXPIRED)
                .map(view -> view.alert().id()).toList();
        MenuItem clear = item("Erledigte löschen", () -> undo.remove(done));
        clear.setDisable(done.isEmpty());
        return List.of(columns.menu(), new SeparatorMenuItem(), seen, clear, new SeparatorMenuItem(), item("Ton und Ansage …", center::openSettings));
    }

    // ── What can be done with a row ────────────────────────────

    private void menu() {
        ContextMenu menu = new ContextMenu();
        List<Row> about = new ArrayList<>();
        // Filled before it opens, because a menu without any entry never does.
        table.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, event -> {
            about.clear();
            if (event.isKeyboardTrigger() || onRow(event.getTarget())) about.addAll(selected());
            menu.getItems().setAll(items(menu, about));
        });
        menu.setOnHidden(event -> menu.getItems().clear());
        InstrumentActions.attach(context.research(), menu, () -> about.size() != 1 ? Optional.empty()
                : transfer(about.getFirst().alert()).map(what -> new InstrumentActions.Target(what.instrument(), what.listing(), null, PanelKind.ALERTS, table)));
        table.setContextMenu(menu);
    }

    private static boolean onRow(Object clicked) {
        for (Node node = clicked instanceof Node start ? start : null; node != null; node = node.getParent()) {
            if (node instanceof TableRow<?> row) return !row.isEmpty();
        }
        return false;
    }

    private List<MenuItem> items(ContextMenu menu, List<Row> about) {
        List<Row> chosen = List.copyOf(about), alarms = chosen.stream().filter(AlertsPanel::own).toList();
        if (chosen.isEmpty()) return List.of(item("Alarm setzen …", this::set));
        List<MenuItem> items = new ArrayList<>();
        Set<AlertView.State> states = chosen.stream().map(row -> row.view().state()).collect(Collectors.toSet());
        if (states.contains(AlertView.State.FRESH)) items.add(item("Gesehen", () -> chosen.forEach(row -> desk.seen(row.id))));
        if (states.contains(AlertView.State.PROPOSED)) {
            items.add(item("Setzen", () -> each(chosen, AlertView.State.PROPOSED, desk::arm)));
            items.add(item("Ablehnen", () -> each(chosen, AlertView.State.PROPOSED, desk::remove)));
        }
        if (chosen.size() == 1) {
            Row row = chosen.getFirst();
            Alert whole = desk.find(row.alert().partOf()).orElse(null);
            if (places.of(row.alert()) != null) items.add(item("Zeigen", () -> open(row)));
            items.add(item(whole == null ? "Ändern …" : "Alarm für „" + list(whole) + "“ ändern …",
                    () -> actions.change(table, menu.getAnchorX(), menu.getAnchorY(), row.alert())));
            if (whole != null) items.add(item("Alarm für „" + list(whole) + "“ löschen", () -> undo.remove(List.of(whole.id()))));
        }
        if (alarms.isEmpty()) return items;
        boolean watched = states.contains(AlertView.State.ARMED) || states.contains(AlertView.State.WAITING);
        if (watched) items.add(item("Ausschalten", () -> {
            each(chosen, AlertView.State.ARMED, desk::disarm);
            each(chosen, AlertView.State.WAITING, desk::disarm);
        }));
        else if (!states.contains(AlertView.State.PROPOSED)) items.add(item("Einschalten", () -> alarms.forEach(row -> desk.arm(row.id))));
        if (chosen.size() == 1) trigger.apply(chosen.getFirst().view()).ifPresent(run -> items.add(item("Jetzt auslösen (Demo)", run)));
        items.add(item(alarms.size() == 1 ? "Löschen" : alarms.size() + " Alarme löschen", () -> remove(chosen)));
        return items;
    }

    private static String list(Alert whole) {
        return ((ListCondition) whole.condition()).name();
    }

    /** What one security of a list has reported goes with being seen; the alarm for the list stays. */
    private void remove(List<Row> chosen) {
        undo.remove(chosen.stream().filter(AlertsPanel::own).map(row -> row.id).toList());
        chosen.stream().filter(row -> !own(row)).forEach(row -> desk.seen(row.id));
    }

    private static void each(List<Row> rows, AlertView.State state, Consumer<String> change) {
        rows.stream().filter(row -> row.view().state() == state).map(row -> row.id).toList().forEach(change);
    }

    private static MenuItem item(String text, Runnable run) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> run.run());
        return item;
    }

    private void toggle(Row row) {
        AlertView.State state = row.view().state();
        if (state == AlertView.State.FRESH) desk.seen(row.id);
        // One security of a list is switched with the whole list only, and that has a row of its own.
        else if (!own(row)) return;
        else if (state == AlertView.State.ARMED || state == AlertView.State.WAITING) desk.disarm(row.id);
        else desk.arm(row.id);
    }

    /** Whether the row is an alarm, not just what one security of a list has reported. */
    private static boolean own(Row row) {
        return row.alert().partOf().isEmpty();
    }

    /** To what the alarm is about; whoever looks at one that has gone off has seen it. */
    private void open(Row row) {
        Runnable place = places.of(row.alert());
        if (place != null) place.run();
        if (row.alert().unseen()) desk.seen(row.id);
    }

    /**
     * Its security goes to the linked windows, like that of any list. Where a chart does not show what the alarm waited
     * for, such as news or a date, the window that does comes on screen instead of a chart.
     */
    private void pick(Row row, Chart chart) {
        Alert alert = row.alert();
        Runnable window = chart == Chart.NONE ? null : places.window(alert);
        CompletableFuture<?> passed = alert.instrument() == null ? CompletableFuture.completedFuture(null)
                : workspace.pick(alert.instrument(), alert.listing(), window == null ? chart : Chart.NONE);
        // A linked window that shows the security by then is brought to the front instead of a second one.
        if (window != null) passed.whenComplete((result, failure) -> window.run());
        if (chart != Chart.NONE && alert.unseen()) desk.seen(row.id);
    }

    private List<Row> selected() {
        return table.getSelectionModel().getSelectedItems().stream().filter(Objects::nonNull).toList();
    }

    private static Optional<InstrumentTransfer> transfer(Alert alert) {
        return alert.instrument() == null ? Optional.empty() : Optional.of(InstrumentTransfer.of(alert.instrument(), alert.listing()));
    }

    // ── The window ─────────────────────────────────────────────

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void refresh() {
        look();
    }

    @Override public void apply(PanelState state) {
    }

    /** The list belongs to no group of windows; it knows the security in focus by itself. */
    @Override public void selectionChanged(Selection selection) {
    }

    private void follow() {
        Selection now = workspace.focusSelection().orElse(null);
        if (closed || Objects.equals(now, focus)) return;
        focus = now;
        focused();
        look();
    }

    @Override public void close() {
        closed = true;
        clockwork.stop();
        changes.close();
        elsewhere.close();
        courses.close();
        gone.run();
    }
}
