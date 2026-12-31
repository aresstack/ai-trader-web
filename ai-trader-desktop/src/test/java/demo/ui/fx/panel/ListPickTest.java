package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.Workspace;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** A click only marks, a double click and Enter pick, and the dotted frame shows what the other windows show; with the real mouse and keys. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ListPickTest {
    /** @param id tells two rows for the same share apart */
    private record Row(String id, String name, String venue, int price) {
        static Row of(String name) {
            return new Row(name, name, "XET", 100);
        }

        InstrumentTransfer transfer() {
            return name.startsWith("#") ? null : InstrumentTransfer.of(instrument(name), listing(name, venue));
        }
    }

    private static final PseudoClass PICKED = PseudoClass.getPseudoClass("picked");
    private static final Row A = Row.of("Alpha"), B = Row.of("Beta"), C = Row.of("Gamma"), D = Row.of("Delta");

    private final Workspace desk = new Workspace(WorkspaceState.empty("test", "Test"));
    private final List<String> picked = new ArrayList<>();
    private final ObservableList<Row> rows = FXCollections.observableArrayList(A, B, C, D);
    private FxWorkspace workspace;
    private Stage stage;
    private Robot robot;

    @BeforeAll static void toolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test of this run has started it.
        }
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            if (stage != null) stage.close();
            if (workspace != null) workspace.close();
            return null;
        });
    }

    @Test void aClickAndTheArrowKeysOnlyMarkAndADoubleClickOrEnterPicks() throws Exception {
        TableView<Row> table = table();
        click(row(table, "Beta"), 1);
        press(KeyCode.DOWN);
        press(KeyCode.DOWN);
        press(KeyCode.UP);
        assertEquals("Gamma", onFx(() -> table.getSelectionModel().getSelectedItem().name()));
        assertEquals(List.of(), picked, "the user can walk through the list and nothing jumps");
        assertEquals("", framed(table));

        press(KeyCode.ENTER);
        assertEquals(List.of("Gamma THERE"), picked);
        assertEquals("Gamma", framed(table));

        click(row(table, "Alpha"), 1);
        assertEquals("Gamma", framed(table), "the frame stays when another row is marked");
        assertEquals("Alpha", onFx(() -> table.getSelectionModel().getSelectedItem().name()));

        click(row(table, "Delta"), 2);
        assertEquals(List.of("Gamma THERE", "Delta THERE"), picked);
        assertEquals("Delta", framed(table));

        // The second click of a pair on something else, and a double click below the rows, pick nothing.
        click(row(table, "Alpha"), 1);
        click(row(table, "Beta"), 1);
        click(empty(table), 2);
        assertEquals(2, picked.size(), picked::toString);
    }

    @Test void aRowThatStandsForNoInstrumentIsPickedInAListThatKnowsWhatToDoWithIt() throws Exception {
        rows.add(Row.of("#unknown"));
        TableView<Row> table = table();
        click(row(table, "#unknown"), 2);
        press(KeyCode.ENTER);
        assertEquals(List.of(), picked, "a heading is nothing to pick");

        TableView<Row> every = table(ListPick::everyRow);
        click(row(every, "#unknown"), 2);
        press(KeyCode.ENTER);
        assertEquals(List.of("#unknown THERE", "#unknown THERE"), picked, "with the mouse as well as with the keyboard");
        assertEquals("", framed(every), "no window shows it");
    }

    @Test void theFrameFollowsWhatTheOtherWindowsShow() throws Exception {
        TableView<Row> table = table();
        shows("Beta", "XET");
        await("the windows show Beta", () -> "Beta".equals(framed(table)));
        // Sorted, filtered and filled anew: the frame stays at the value, not at the place.
        onFx(() -> {
            table.getItems().sort(Comparator.comparing(Row::name).reversed());
            return null;
        });
        assertEquals("Beta", framed(table));
        onFx(() -> {
            rows.setAll(A, C);
            return null;
        });
        await("Beta is gone, and so is its frame", () -> framed(table).isEmpty());
        onFx(() -> {
            table.setItems(FXCollections.observableArrayList(D, B));
            return null;
        });
        await("Beta is back", () -> "Beta".equals(framed(table)));
        shows("Omega", "XET");
        await("nothing in the list is shown any more", () -> framed(table).isEmpty());
        assertEquals(List.of(), picked);
    }

    @Test void ofTwoRowsForOneShareThePickedOneWearsTheFrame() throws Exception {
        rows.setAll(A, new Row("Alpha at another venue", "Alpha", "FRA", 100), B, new Row("Beta again", "Beta", "XET", 100));
        TableView<Row> table = table(pick -> pick.by(Row::id));
        shows("Alpha", "FRA");
        await("the row at the venue that is shown", () -> onFx(() -> frames(table)).equals(List.of("Alpha at another venue")));
        click(onFx(() -> cell(table, "Beta again")), 2);
        await("the row the user picked", () -> onFx(() -> frames(table)).equals(List.of("Beta again")));
        // A newer state of the same row, such as an order with another price.
        onFx(() -> {
            rows.set(3, new Row("Beta again", "Beta", "XET", 101));
            return null;
        });
        Thread.sleep(200);
        assertEquals(List.of("Beta again"), onFx(() -> frames(table)));
    }

    @Test void nothingMovesWhenARowIsPicked() throws Exception {
        TableView<Row> table = onFx(() -> filled(new TableView<>(rows)));
        ListView<Row> list = onFx(() -> {
            ListView<Row> made = new ListView<>(rows);
            made.setCellFactory(view -> new ListCell<>() {
                @Override protected void updateItem(Row row, boolean empty) {
                    super.updateItem(row, empty);
                    setText(empty || row == null ? null : row.name() + "\nzweite Zeile");
                }
            });
            return made;
        });
        TreeTableView<Row> tree = onFx(this::tree);
        onFx(() -> {
            workspace = workspace();
            ListPick.in(table, workspace, Row::transfer);
            ListPick.in(list, workspace, Row::transfer);
            ListPick.in(tree, workspace, Row::transfer);
            show(new HBox(4, table, list, tree));
            return null;
        });
        for (Theme theme : Theme.values()) {
            onFx(() -> {
                theme.apply(stage.getScene());
                return null;
            });
            shows("Omega", "XET");
            await("no frame", () -> onFx(() -> frames(table).isEmpty() && frames(list).isEmpty() && frames(tree).isEmpty()));
            List<String> before = onFx(() -> places(table, list, tree));
            assertTrue(before.size() > 20, before::toString);
            shows("Beta", "XET");
            await("a frame in every list", () -> onFx(() -> frames(table).size() == 1 && frames(list).size() == 1 && frames(tree).size() == 1));
            assertEquals(before, onFx(() -> places(table, list, tree)), "neither text nor height of a row changes");
            onFx(() -> {
                UiPreview.write(stage.getScene().getRoot(), "list-pick-" + theme.name().toLowerCase(java.util.Locale.ROOT) + ".png");
                return null;
            });
        }
        // Picked in a list and in a tree as in a table.
        click(onFx(() -> cell(list, "Gamma")), 2);
        assertEquals("Gamma", framed(tree));
        click(onFx(() -> cell(tree, "Alpha")), 2);
        assertEquals("Alpha", framed(list));
        assertEquals(List.of("Gamma THERE", "Alpha THERE"), picked);
        click(onFx(() -> cell(tree, "# Gruppe")), 2);
        assertEquals(2, picked.size(), "a heading stands for nothing");
    }

    @Test void aDragAndAButtonInTheRowDoTheirOwnWork() throws Exception {
        AtomicInteger drags = new AtomicInteger(), presses = new AtomicInteger();
        TableView<Row> table = onFx(() -> {
            TableView<Row> made = filled(new TableView<>(rows));
            TableColumn<Row, String> star = new TableColumn<>("Stern");
            star.setCellFactory(column -> new TableCell<>() {
                private final Button button = new Button("x");

                {
                    button.setOnAction(event -> presses.incrementAndGet());
                }

                @Override protected void updateItem(String item, boolean empty) {
                    super.updateItem(item, empty);
                    setGraphic(empty ? null : button);
                }
            });
            star.setCellValueFactory(cell -> new SimpleStringProperty("x"));
            made.getColumns().add(star);
            made.setRowFactory(view -> {
                TableRow<Row> row = new TableRow<>();
                row.setOnDragDetected(event -> {
                    drags.incrementAndGet();
                    ClipboardContent content = new ClipboardContent();
                    content.putString("row");
                    row.startDragAndDrop(TransferMode.ANY).setContent(content);
                    event.consume();
                });
                return row;
            });
            workspace = workspace();
            ListPick.in(made, workspace, Row::transfer);
            show(made);
            return made;
        });
        click(onFx(() -> cell(table, "Beta").lookup(".button")), 2);
        assertEquals(2, presses.get());
        assertEquals(List.of(), picked, "a button pressed twice picks nothing");

        click(row(table, "Gamma"), 2);
        assertEquals(List.of("Gamma THERE"), picked);
        assertEquals(0, drags.get(), "a double click does not begin to drag");

        drag(row(table, "Alpha"), row(table, "Delta"));
        await("dragged", () -> drags.get() == 1);
        assertEquals(List.of("Gamma THERE"), picked, "a drag picks nothing");
    }

    @Test void whoeverSelectsInTheUsersPlaceMeansTheValueButNoChart() throws Exception {
        TableView<Row> table = table();
        onFx(() -> {
            table.getSelectionModel().select(B);
            // What Grid does after an advisor or a lesson has selected a row.
            ((Runnable) table.getProperties().get("aitrader.advisor.picks")).run();
            return null;
        });
        assertEquals(List.of("Beta NONE"), picked);
    }

    // ---- the lists

    private TableView<Row> table() throws Exception {
        return table(pick -> pick);
    }

    private TableView<Row> table(java.util.function.UnaryOperator<ListPick<Row>> rules) throws Exception {
        return onFx(() -> {
            workspace = workspace();
            TableView<Row> table = filled(new TableView<>(rows));
            rules.apply(ListPick.in(table, workspace, Row::transfer));
            show(table);
            return table;
        });
    }

    private static TableView<Row> filled(TableView<Row> table) {
        for (String title : List.of("Name", "Platz")) {
            TableColumn<Row, String> column = new TableColumn<>(title);
            column.setCellValueFactory(cell -> new SimpleStringProperty(title.equals("Name") ? cell.getValue().name() : cell.getValue().venue()));
            column.setPrefWidth(90);
            table.getColumns().add(column);
        }
        return table;
    }

    private TreeTableView<Row> tree() {
        TreeItem<Row> root = new TreeItem<>(), group = new TreeItem<>(Row.of("# Gruppe"));
        rows.forEach(row -> group.getChildren().add(new TreeItem<>(row)));
        group.setExpanded(true);
        root.getChildren().add(group);
        TreeTableView<Row> tree = new TreeTableView<>(root);
        tree.setShowRoot(false);
        TreeTableColumn<Row, String> name = new TreeTableColumn<>("Name");
        name.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getValue().name()));
        name.setPrefWidth(160);
        tree.getColumns().add(name);
        return tree;
    }

    private void show(Parent content) {
        stage = new Stage();
        Scene scene = new Scene(new VBox(new Label("Listen"), content), 640, 320);
        Theme.DARK.apply(scene);
        stage.setScene(scene);
        stage.setX(20);
        stage.setY(20);
        stage.show();
        stage.requestFocus();
        robot = new Robot();
    }

    // ---- the workspace

    /** Notes what is picked, and shows it as linked windows would. */
    private FxWorkspace workspace() {
        return new FxWorkspace(desk, command -> {
            if (command instanceof WorkspaceCommand.PickInstrument pick) {
                picked.add(pick.instrument().name() + " " + pick.chart());
                shows(pick.instrument(), pick.listing());
            }
            return CompletableFuture.completedFuture(CommandResult.ok(desk.state()));
        });
    }

    private void shows(String name, String venue) {
        shows(instrument(name), listing(name, venue));
    }

    private void shows(Instrument instrument, Listing listing) {
        Selection selection = new Selection(instrument, listing);
        desk.update(state -> new Workspace.Transition(new WorkspaceState(state.perspectiveId(), state.name(), state.tools(),
                Map.of(WorkspaceState.FOCUS_GROUP, selection), state.scopes(), state.panels(), state.stack(), state.connection(), state.version() + 1),
                List.of(new WorkspaceEvent.InstrumentSelected(state.version() + 1, WorkspaceState.FOCUS_GROUP, selection, null))));
    }

    private static Instrument instrument(String name) {
        return new Instrument("ID-" + name, name, "XET", "EUR", "", "", null, List.of());
    }

    private static Listing listing(String name, String venue) {
        return new Listing(new ListingId("ID-" + name + "." + venue), "ID-" + name, venue, venue, "EUR", null);
    }

    // ---- what is seen

    /** The name in the framed row; empty for none. */
    private String framed(Node list) throws Exception {
        Thread.sleep(120);
        List<String> frames = onFx(() -> frames(list));
        assertTrue(frames.size() < 2, frames::toString);
        return frames.isEmpty() ? "" : frames.getFirst();
    }

    private static List<String> frames(Node list) {
        return cells(list).stream().filter(cell -> cell.getPseudoClassStates().contains(PICKED)).map(cell -> item(cell).map(Row::id).orElse("empty")).toList();
    }

    private static List<IndexedCell<?>> cells(Node list) {
        String kind = list instanceof ListView ? ".list-cell" : list instanceof TableView ? ".table-row-cell" : ".tree-table-row-cell";
        List<IndexedCell<?>> found = new ArrayList<>();
        for (Node node : list.lookupAll(kind)) if (node.isVisible() && node instanceof IndexedCell<?> cell) found.add(cell);
        found.sort(Comparator.comparing(IndexedCell::getIndex));
        return found;
    }

    private static Optional<Row> item(IndexedCell<?> cell) {
        return cell.isEmpty() ? Optional.empty() : Optional.ofNullable((Row) cell.getItem());
    }

    private static Node cell(Node list, String id) {
        return cells(list).stream().filter(cell -> item(cell).filter(row -> row.id().equals(id)).isPresent()).findFirst().orElseThrow();
    }

    private static Node row(TableView<Row> table, String name) throws Exception {
        return onFx(() -> cell(table, name));
    }

    private static Node empty(TableView<Row> table) throws Exception {
        return onFx(() -> cells(table).stream().filter(IndexedCell::isEmpty).findFirst().orElseThrow());
    }

    /** Where every row and every text lies. */
    private static List<String> places(Node... lists) {
        List<String> found = new ArrayList<>();
        for (Node list : lists) {
            for (IndexedCell<?> cell : cells(list)) {
                if (cell.isEmpty()) continue;
                found.add(at(cell));
                cell.lookupAll(".text").stream().filter(Text.class::isInstance).forEach(text -> found.add(((Text) text).getText() + " " + at(text)));
            }
        }
        return found;
    }

    private static String at(Node node) {
        Bounds place = node.localToScene(node.getLayoutBounds());
        return "%.2f %.2f %.2f %.2f".formatted(place.getMinX(), place.getMinY(), place.getWidth(), place.getHeight());
    }

    // ---- mouse and keys

    private void click(Node node, int times) throws Exception {
        point(node);
        onFx(() -> {
            for (int i = 0; i < times; i++) {
                robot.mousePress(MouseButton.PRIMARY);
                robot.mouseRelease(MouseButton.PRIMARY);
            }
            return null;
        });
        Thread.sleep(150);
    }

    private void drag(Node from, Node to) throws Exception {
        point(from);
        onFx(() -> {
            robot.mousePress(MouseButton.PRIMARY);
            return null;
        });
        for (int step = 0; step < 6; step++) {
            onFx(() -> {
                robot.mouseMove(robot.getMouseX() + 3, robot.getMouseY() + 6);
                return null;
            });
            Thread.sleep(40);
        }
        point(to);
        onFx(() -> {
            robot.mouseRelease(MouseButton.PRIMARY);
            return null;
        });
        Thread.sleep(200);
    }

    private void point(Node node) throws Exception {
        onFx(() -> {
            Bounds bounds = node.localToScreen(node.getBoundsInLocal());
            robot.mouseMove(bounds.getMinX() + Math.min(bounds.getWidth() / 2, 60), bounds.getCenterY());
            return null;
        });
        Thread.sleep(80);
    }

    private void press(KeyCode key) throws Exception {
        onFx(() -> {
            robot.keyType(key);
            return null;
        });
        Thread.sleep(120);
    }
}
