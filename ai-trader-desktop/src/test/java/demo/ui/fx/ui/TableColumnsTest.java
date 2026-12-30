package demo.ui.fx.ui;

import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.toolwindow.Icons;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Control;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Labeled;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TableView;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A table in a window of changing width: readable from the start, and it remembers what the user makes of it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TableColumnsTest {
    private record Quote(String name, String price, String change, String venue, String volume, String time) {
    }

    private static final List<Quote> QUOTES = List.of(
            new Quote("Demo Industrie AG", "98,33", "+0,49 %", "Demo Xetra", "100.000", "09:31:08"),
            new Quote("Demo Versicherungen AG", "1.205,25", "-10,32 %", "Demo Tradegate Exchange", "1.250.000", "09:31:12"),
            new Quote("Demo US Corp", "147,08", "+0,17 %", "Demo Xetra", "80", "09:30:59"));

    private Stage stage;
    private TableView<Quote> table;
    private TableColumn<Quote, String> name, price, change, venue, volume, time;
    private TableColumns columns;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        ColumnMemory.get().install(null);
        fx(() -> {
            build();
            table.getItems().setAll(QUOTES);
            stage = new Stage();
            Scene scene = new Scene(new StackPane(table), 700, 240);
            ThemeManager.get().style(scene);
            stage.setScene(scene);
            stage.show();
            return null;
        });
        settle();
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            stage.close();
            return null;
        });
        ColumnMemory.get().install(null);
    }

    private void build() {
        table = new TableView<>(FXCollections.observableArrayList());
        name = column("Name", Quote::name);
        price = column("Kurs", Quote::price);
        change = column("Veränderung", Quote::change);
        venue = column("Handelsplatz", Quote::venue);
        volume = column("Volumen", Quote::volume);
        time = column("Zeit", Quote::time);
        table.getColumns().setAll(List.of(name, venue, price, change, volume, time));
        table.setPlaceholder(new EmptyState(Icons.STAR, "Diese Watchlist ist noch leer."));
        columns = TableColumns.of(table, "test-quotes").fills(name).always(price, change).optional(time, volume, venue)
                .numbers(price, change, volume).explain(change, "Seit dem Schluss des letzten Handelstags.").install();
    }

    @Test void nothingImportantIsCutAndNothingHasToBeScrolledInAnyWidth() throws Exception {
        for (double width : new double[]{720, 520, 430, 360, 720}) {
            width(width);
            assertEquals(width, fx(() -> shown().stream().mapToDouble(TableColumnBase::getWidth).sum()), 12, "the table is filled at " + width);
            for (TableColumn<Quote, String> column : List.of(name, price, change)) {
                assertTrue(fx(column::isVisible), column.getText() + " stays at " + width);
                assertEquals(List.of(), fx(() -> cut(column)), column.getText() + " is whole at " + width);
            }
            fx(() -> {
                UiPreview.write(stage.getScene().getRoot(), "table-columns-" + (int) stage.getScene().getWidth() + ".png");
                return null;
            });
        }
    }

    /** By itself JavaFX builds the cells of thirty rows for every column when a table is first shown, for widths that are replaced at once. */
    @Test void aTableThatOpensIsNotMeasuredTwice() throws Exception {
        java.util.concurrent.atomic.AtomicInteger needless = new java.util.concurrent.atomic.AtomicInteger();
        fx(() -> {
            build();
            for (TableColumn<Quote, String> column : List.of(name, price, change, venue, volume, time)) {
                column.setCellFactory(ignored -> {
                    if (StackWalker.getInstance().walk(frames -> frames.anyMatch(frame -> frame.getClassName().endsWith(".TableColumnHeader")))) needless.incrementAndGet();
                    return new TableCell<>();
                });
            }
            table.getItems().setAll(QUOTES);
            stage.getScene().setRoot(new StackPane(table));
            return null;
        });
        settle();
        assertEquals(0, needless.get());
        assertEquals(700, fx(() -> shown().stream().mapToDouble(TableColumnBase::getWidth).sum()), 12, "the widths are there all the same");
    }

    /** The rows push columns out and bring the upright scroll bar, both while the window is being arranged. */
    @Test void rowsThatArriveLaterLeaveNothingToScrollSideways() throws Exception {
        List<Quote> many = java.util.stream.IntStream.range(0, 30).mapToObj(k -> QUOTES.get(k % QUOTES.size())).toList();
        for (double width : new double[]{238, 270, 360, 430, 565, 720}) {
            width(width);
            fx(() -> {
                build();
                javafx.scene.layout.VBox pane = new javafx.scene.layout.VBox(new javafx.scene.control.Label("Treffer"), table);
                javafx.scene.layout.VBox.setVgrow(table, javafx.scene.layout.Priority.ALWAYS);
                stage.getScene().setRoot(pane);
                return null;
            });
            settle();
            fx(() -> table.getItems().setAll(many));
            settle();
            assertFalse(fx(() -> table.lookupAll(".scroll-bar").stream().anyMatch(bar -> bar.isVisible()
                    && ((javafx.scene.control.ScrollBar) bar).getOrientation() == javafx.geometry.Orientation.HORIZONTAL)), "a sideways bar at " + width);
            double columns = fx(() -> shown().stream().mapToDouble(TableColumnBase::getWidth).sum());
            for (Node row : fx(() -> List.copyOf(table.lookupAll(".table-row-cell")))) {
                if (!fx(row::isVisible)) continue;
                assertEquals(columns, fx(() -> ((javafx.scene.Parent) row).getChildrenUnmodifiable().stream().filter(cell -> cell instanceof TableCell<?, ?>)
                        .mapToDouble(cell -> cell.getLayoutBounds().getWidth()).sum()), 1, "the entries stand below their titles at " + width);
            }
        }
    }

    /** A table that opens empty shows the same titles as with its first rows: nothing leaves when the names arrive. */
    @Test void theNameHasItsPlaceBeforeTheFirstRowsArrive() throws Exception {
        width(480);
        fx(() -> {
            build();
            columns.fills(name, 160);
            stage.getScene().setRoot(new StackPane(table));
            return null;
        });
        settle();
        List<String> empty = fx(this::titles);
        assertTrue(fx(name::getWidth) >= 160, "the name has room: " + fx(name::getWidth));
        fx(() -> table.getItems().setAll(QUOTES));
        settle();
        assertEquals(empty, fx(this::titles));
        assertEquals(List.of("Name", "Kurs", "Veränderung", "Volumen", "Zeit"), empty);
    }

    @Test void inAVeryNarrowWindowOnlyTheNameIsShortened() throws Exception {
        width(270);
        assertEquals(List.of(), fx(() -> cut(price)));
        assertEquals(List.of(), fx(() -> cut(change)));
        assertFalse(fx(() -> cut(name)).isEmpty());
        assertEquals(270, fx(() -> shown().stream().mapToDouble(TableColumnBase::getWidth).sum()), 12);
        fx(() -> {
            UiPreview.write(stage.getScene().getRoot(), "table-columns-270.png");
            return null;
        });
    }

    @Test void theLeastImportantColumnLeavesFirstAndComesBackByItself() throws Exception {
        assertEquals(List.of("Name", "Handelsplatz", "Kurs", "Veränderung", "Volumen", "Zeit"), fx(this::titles));
        width(520);
        assertEquals(List.of("Name", "Kurs", "Veränderung", "Volumen", "Zeit"), fx(this::titles));
        width(310);
        assertEquals(List.of("Name", "Kurs", "Veränderung"), fx(this::titles));
        assertTrue(fx(() -> columns.isSqueezedOut(venue)), "still wanted, only without room");
        width(700);
        assertEquals(List.of("Name", "Handelsplatz", "Kurs", "Veränderung", "Volumen", "Zeit"), fx(this::titles));
    }

    @Test void oneOfTheColumnsThatNameARowAlwaysStays() throws Exception {
        fx(() -> {
            columns.names(time, name);
            return null;
        });
        width(200);
        assertTrue(fx(time::isVisible), "the first named one stays although it was optional");
        fx(() -> {
            columns.choose(false, time);
            columns.choose(false, name);
            return null;
        });
        settle();
        assertFalse(fx(time::isVisible));
        assertTrue(fx(name::isVisible), "the last one cannot be switched off");
    }

    @Test void figuresStandRightAlignedBelowTheirTitle() throws Exception {
        assertEquals("CENTER_RIGHT", fx(() -> cells(price).get(0).getAlignment().name()));
        assertEquals("CENTER_LEFT", fx(() -> cells(name).get(0).getAlignment().name()));
        assertEquals("CENTER_RIGHT", fx(() -> title("Kurs").getAlignment().name()));
    }

    @Test void aColumnGrowsWithAPriceThatGetsLonger() throws Exception {
        width(330);
        double before = fx(price::getWidth);
        fx(() -> table.getItems().set(0, new Quote("Demo Industrie AG", "1.234.567,8900", "+0,49 %", "Demo Xetra", "1", "09:31:08")));
        settle();
        settle();
        assertTrue(fx(price::getWidth) > before + 20, "wider than before");
        assertEquals(List.of(), fx(() -> cut(price)));
    }

    @Test void aColumnSwitchedOffStaysOffInTheNextWindowOfThisKind() throws Exception {
        fx(() -> {
            CheckMenuItem item = (CheckMenuItem) columns.menu().getItems().stream().filter(entry -> entry.getText().equals("Volumen")).findFirst().orElseThrow();
            assertTrue(item.isSelected());
            item.setSelected(false);
            item.getOnAction().handle(null);
            return null;
        });
        settle();
        assertEquals(List.of("Name", "Handelsplatz", "Kurs", "Veränderung", "Zeit"), fx(this::titles));
        reopen();
        assertEquals(List.of("Name", "Handelsplatz", "Kurs", "Veränderung", "Zeit"), fx(this::titles));
        fx(() -> {
            columns.reset();
            return null;
        });
        settle();
        assertEquals(List.of("Name", "Handelsplatz", "Kurs", "Veränderung", "Volumen", "Zeit"), fx(this::titles));
        reopen();
        assertEquals(List.of("Name", "Handelsplatz", "Kurs", "Veränderung", "Volumen", "Zeit"), fx(this::titles));
    }

    @Test void aDraggedWidthIsKeptAndTheOthersMakeRoom() throws Exception {
        double before = fx(venue::getWidth);
        assertTrue(fx(() -> table.resizeColumn(venue, 40)));
        settle();
        assertEquals(before + 40, fx(venue::getWidth), 1);
        assertEquals(700, fx(() -> shown().stream().mapToDouble(TableColumnBase::getWidth).sum()), 12);
        width(800);
        assertEquals(before + 40, fx(venue::getWidth), 1, "also when the window changes");
        reopen();
        assertEquals(before + 40, fx(venue::getWidth), 1, "and in the next window");
    }

    @Test void anotherOrderAndSortingAreRemembered() throws Exception {
        fx(() -> {
            // What a drag of the title "Zeit" to the front and a click on it leave behind.
            Node header = header("Zeit");
            press(header);
            table.getColumns().setAll(List.of(time, name, venue, price, change, volume));
            time.setSortType(TableColumn.SortType.DESCENDING);
            table.getSortOrder().setAll(List.of(time));
            release(header);
            return null;
        });
        settle();
        reopen();
        assertEquals(List.of("Zeit", "Name", "Handelsplatz", "Kurs", "Veränderung", "Volumen"), fx(this::titles));
        assertEquals(List.of("Zeit"), fx(() -> table.getSortOrder().stream().map(TableColumnBase::getText).toList()));
        assertEquals("09:31:12", fx(() -> table.getItems().get(0).time()), "sorted again, the latest first");
    }

    @Test void theApplicationMaySwitchAColumnItself() throws Exception {
        fx(() -> {
            volume.setVisible(false);
            return null;
        });
        settle();
        width(480);
        width(700);
        assertEquals(List.of("Name", "Handelsplatz", "Kurs", "Veränderung", "Zeit"), fx(this::titles), "room alone does not bring it back");
        fx(() -> {
            columns.show(volume, true);
            return null;
        });
        settle();
        assertTrue(fx(volume::isVisible));
        assertEquals(ColumnMemory.Layout.NONE, ColumnMemory.get().of("test-quotes"), "not the user's choice, so not remembered");
    }

    @Test void whatIsCutCanBeReadInItsTooltip() throws Exception {
        width(230);
        fx(() -> {
            IndexedCell<?> cell = cells(name).stream().filter(entry -> entry.getText().startsWith("Demo Versicherungen")).findFirst().orElseThrow();
            assertTrue(TableColumns.cut(cell), "the test needs a name that is cut");
            enter(cell);
            assertNotNull(cell.getTooltip());
            assertEquals("Demo Versicherungen AG", cell.getTooltip().getText());
            return null;
        });
        width(700);
        fx(() -> {
            IndexedCell<?> cell = cells(name).stream().filter(entry -> entry.getText().startsWith("Demo Versicherungen")).findFirst().orElseThrow();
            enter(cell);
            assertNull(cell.getTooltip(), "nothing is cut, nothing to say");
            return null;
        });
    }

    @Test void columnsAddedLaterFitIn() throws Exception {
        TableColumn<Quote, String> extra = column("Währung", quote -> "EUR");
        width(900);
        fx(() -> table.getColumns().add(extra));
        settle();
        assertTrue(fx(extra::isVisible));
        width(700);
        assertTrue(fx(venue::isVisible));
        assertFalse(fx(extra::isVisible), "without a word about it, it is the least important");
    }

    @Test void aTreeTableFollowsTheSameRules() throws Exception {
        TreeTableView<Quote> tree = new TreeTableView<>();
        TreeTableColumn<Quote, String> treeName = treeColumn("Name", Quote::name);
        TreeTableColumn<Quote, String> treePrice = treeColumn("Kurs", Quote::price);
        TreeTableColumn<Quote, String> treeVenue = treeColumn("Handelsplatz", Quote::venue);
        fx(() -> {
            TreeItem<Quote> root = new TreeItem<>();
            QUOTES.forEach(quote -> root.getChildren().add(new TreeItem<>(quote)));
            tree.setRoot(root);
            tree.setShowRoot(false);
            tree.getColumns().setAll(List.of(treeName, treeVenue, treePrice));
            TableColumns.of(tree, "test-tree").fills(treeName).always(treePrice).optional(treeVenue).numbers(treePrice).install();
            ((StackPane) stage.getScene().getRoot()).getChildren().setAll(tree);
            return null;
        });
        width(440);
        assertTrue(fx(treeVenue::isVisible));
        width(290);
        assertFalse(fx(treeVenue::isVisible));
        assertEquals(290, fx(() -> tree.getVisibleLeafColumns().stream().mapToDouble(TableColumnBase::getWidth).sum()), 12);
        fx(() -> {
            UiPreview.write(tree, "table-columns-tree.png");
            for (Node node : tree.lookupAll(".tree-table-cell")) {
                if (node instanceof IndexedCell<?> cell && !cell.isEmpty()) assertFalse(TableColumns.cut(cell), cell.getText());
            }
            return null;
        });
    }

    @Test void anEmptyTableSaysSoInOneSentence() throws Exception {
        fx(() -> {
            table.getItems().clear();
            return null;
        });
        settle();
        fx(() -> {
            EmptyState empty = (EmptyState) table.getPlaceholder();
            int[] pressed = {0};
            empty.action("Wert suchen", () -> pressed[0]++);
            stage.getScene().getRoot().layout();
            assertTrue(empty.isVisible());
            assertEquals("Diese Watchlist ist noch leer.", empty.text());
            UiPreview.write(stage.getScene().getRoot(), "empty-state-table.png");
            ((javafx.scene.control.Button) empty.lookup(".empty-action")).fire();
            assertEquals(1, pressed[0]);
            return null;
        });
        assertEquals(700, fx(() -> shown().stream().mapToDouble(TableColumnBase::getWidth).sum()), 12, "the titles stay in order");
    }

    // ---- helpers ----

    private void reopen() throws Exception {
        fx(() -> {
            build();
            table.getItems().setAll(QUOTES);
            table.sort();
            ((StackPane) stage.getScene().getRoot()).getChildren().setAll(table);
            return null;
        });
        settle();
    }

    private static TableColumn<Quote, String> column(String title, Function<Quote, String> value) {
        TableColumn<Quote, String> column = new TableColumn<>(title);
        column.setCellValueFactory(row -> new ReadOnlyStringWrapper(value.apply(row.getValue())));
        return column;
    }

    private static TreeTableColumn<Quote, String> treeColumn(String title, Function<Quote, String> value) {
        TreeTableColumn<Quote, String> column = new TreeTableColumn<>(title);
        column.setCellValueFactory(row -> new ReadOnlyStringWrapper(row.getValue().getValue() == null ? "" : value.apply(row.getValue().getValue())));
        return column;
    }

    private List<TableColumn<Quote, ?>> shown() {
        return List.copyOf(table.getVisibleLeafColumns());
    }

    private List<String> titles() {
        return shown().stream().map(TableColumnBase::getText).toList();
    }

    private List<IndexedCell<?>> cells(TableColumn<Quote, String> column) {
        java.util.ArrayList<IndexedCell<?>> cells = new java.util.ArrayList<>();
        for (Node node : table.lookupAll(".table-cell")) {
            if (node instanceof TableCell<?, ?> cell && cell.getTableColumn() == column && !cell.isEmpty() && cell.getIndex() >= 0) cells.add(cell);
        }
        return cells;
    }

    private List<String> cut(TableColumn<Quote, String> column) {
        return cells(column).stream().filter(TableColumns::cut).map(Labeled::getText).toList();
    }

    private Node header(String title) {
        return table.lookupAll(".column-header").stream().filter(node -> node instanceof javafx.scene.control.skin.TableColumnHeader header
                && header.getTableColumn() != null && title.equals(header.getTableColumn().getText())).findFirst().orElseThrow();
    }

    private Labeled title(String title) {
        return (Labeled) header(title).lookup(".label");
    }

    private void width(double width) throws Exception {
        fx(() -> {
            stage.setWidth(stage.getWidth() + width - stage.getScene().getWidth());
            return null;
        });
        settle();
    }

    private static void press(Node node) {
        fire(node, MouseEvent.MOUSE_PRESSED);
    }

    private static void release(Node node) {
        fire(node, MouseEvent.MOUSE_RELEASED);
    }

    private static void enter(Node node) {
        fire(node, MouseEvent.MOUSE_ENTERED_TARGET);
    }

    private static void fire(Node node, javafx.event.EventType<MouseEvent> type) {
        Event.fireEvent(node, new MouseEvent(node, node, type, 4, 4, 4, 4, javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false,
                type == MouseEvent.MOUSE_PRESSED, false, false, false, false, false, null));
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }

    /** Lets layout passes and the short waits of the columns come to rest. */
    private static void settle() throws Exception {
        for (int k = 0; k < 7; k++) {
            Thread.sleep(100);
            fx(() -> null);
        }
    }
}
