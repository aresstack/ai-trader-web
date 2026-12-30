package demo.ui.fx.research.finder;

import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.Toolbar;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * What the provider found, as he lists it: his columns in his order. Sorting and turning the page ask him again,
 * because only he knows all the hits.
 */
final class CriteriaHits extends BorderPane {
    private static final String CODE = "wkn", ISIN = "isin", KIND = "typ", PRICE = "brief", DESCENDING = "DESCENDING", ASCENDING = "ASCENDING";
    /** Columns of words; all others are numbers and days. */
    private static final Set<String> WORDS = Set.of(CODE, ISIN, KIND, "name", "basiswert", "emittent", "börse", "börsenplatz", "barriere berührt");
    /** The rest by its importance: what the user can do without last, then what only products of this type have, and what he can do without first. */
    private static final List<String> FIRST = List.of("knock out", "knock-out", "basispreis", "fälligkeit"),
            LAST = List.of("hebel", "geld", "omega", "abstand zum k.o.", "spread", "impl. vola", "emittent", "bez.verh.", "bezugsverhältnis", "börse", "börsenplatz", ISIN);

    private final StackPane place = new StackPane();
    private final EmptyState empty = new EmptyState(Icons.SEARCH, "");
    private final IconButton previous = new IconButton(Icons.ARROW_RIGHT, "Vorherige Seite"), next = new IconButton(Icons.ARROW_RIGHT, "Nächste Seite");
    private final Label number = new Label();
    private final Toolbar turning = new Toolbar(previous, number, next);
    private final Consumer<String> sorted;
    private TableView<DerivativeHit> table;
    private TableColumns columns;
    private ContextMenu menu;
    private Consumer<TableView<DerivativeHit>> equip = built -> { };
    private Runnable opened = () -> { };
    private FinderResultPage page;
    private Node search;
    private boolean filling;

    /**
     * @param sorted told the provider's key of the wanted order, e.g. "ASK:ASCENDING"; empty for his own
     * @param turned told which page is wanted
     */
    CriteriaHits(Consumer<String> sorted, IntConsumer turned) {
        this.sorted = sorted;
        setMinSize(0, 0);
        place.setMinSize(0, 0);
        previous.setRotate(180);
        previous.setId("criteria-previous");
        next.setId("criteria-next");
        previous.setOnAction(event -> turned.accept(page.page() - 1));
        next.setOnAction(event -> turned.accept(page.page() + 1));
        number.getStyleClass().add("caption");
        setCenter(place);
        nothing(Icons.SEARCH, "");
    }

    /** What is added to every table that is built, e.g. where its rows can be dragged to. */
    void equip(ContextMenu rows, Runnable onOpen, Consumer<TableView<DerivativeHit>> further) {
        menu = rows;
        opened = onOpen;
        equip = further;
    }

    // ── Showing ─────────────────────────────────────────────────

    /** Shows a page with at least one hit; the marked one stays marked when it is there again. */
    void show(FinderResultPage found) {
        String marked = selected().map(DerivativeHit::identifier).orElse("");
        boolean other = page == null || table == null || !page.columns().equals(found.columns())
                || !page.query().productType().equals(found.query().productType()) || kinds(page) > 1 != kinds(found) > 1;
        page = found;
        filling = true;
        if (other) build(found);
        table.getItems().setAll(found.hits());
        order(found);
        filling = false;
        found.hits().stream().filter(hit -> hit.identifier().equals(marked)).findFirst().ifPresent(table.getSelectionModel()::select);
        if (!place.getChildren().equals(List.of(table))) place.getChildren().setAll(table);
        boolean several = found.hasPrevious() || found.hasNext();
        previous.setDisable(!found.hasPrevious());
        next.setDisable(!found.hasNext());
        number.setText("Seite " + found.page() + (found.pageCount() > 0 ? " von " + found.pageCount() : ""));
        setBottom(several ? turning : null);
        if (marked.isEmpty()) table.scrollTo(0);
    }

    /** Nothing to list, and why. */
    EmptyState nothing(String icon, String text) {
        page = null;
        setBottom(null);
        place.getChildren().setAll(empty);
        return empty.show(icon, text).reason(null).action(null, null);
    }

    /** What a share is chosen with where the window has none. */
    void offer(Node field) {
        search = field;
    }

    /** Asks for a share; it can be chosen right here. */
    EmptyState choose(String text) {
        EmptyState asked = nothing(Icons.SEARCH, text);
        if (search != null) {
            VBox both = new VBox(8, empty, search);
            both.setAlignment(Pos.CENTER);
            both.setMinSize(0, 0);
            place.getChildren().setAll(both);
        }
        return asked;
    }

    void loading(String text) {
        nothing(Icons.SEARCH, "").loading(text);
    }

    boolean isEmpty() {
        return page == null;
    }

    /** How many kinds of products a page lists, e.g. calls and puts. */
    private static long kinds(FinderResultPage page) {
        return page.columns().stream().filter(column -> plain(column).equals(KIND)).findFirst()
                .map(column -> page.hits().stream().map(hit -> hit.cell(column)).distinct().count()).orElse(0L);
    }

    private static String plain(String column) {
        return column.strip().toLowerCase(Locale.GERMANY);
    }

    private void build(FinderResultPage found) {
        table = new TableView<>();
        table.setId("finder-results");
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        // The provider sorts; nothing is put in another order here.
        table.setSortPolicy(view -> true);
        boolean several = kinds(found) > 1;
        List<TableColumn<DerivativeHit, String>> always = new ArrayList<>(), names = new ArrayList<>(), rest = new ArrayList<>(), numbers = new ArrayList<>();
        for (String title : found.columns()) {
            TableColumn<DerivativeHit, String> column = new TableColumn<>(title);
            column.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().cell(title)));
            column.setSortable(found.sortKeys().containsKey(title));
            table.getColumns().add(column);
            String name = plain(title);
            if (!WORDS.contains(name)) numbers.add(column);
            if (name.equals(CODE)) names.addFirst(column);
            else if (name.equals(ISIN)) names.add(column);
            else if (name.equals(PRICE) || name.equals(KIND) && several) always.add(column);
            else rest.add(column);
        }
        rest.sort(Comparator.comparingInt(column -> importance(column.getText(), found)));
        columns = TableColumns.of(table, "provider-" + found.query().kind().name().toLowerCase(Locale.ROOT) + "-" + found.query().productType().toLowerCase(Locale.ROOT))
                .names(names.toArray(TableColumn[]::new)).always(always.toArray(TableColumn[]::new)).optional(rest.toArray(TableColumn[]::new)).numbers(numbers.toArray(TableColumn[]::new));
        names.stream().filter(column -> names.size() > 1 && plain(column.getText()).equals(ISIN)).forEach(columns::offAtFirst);
        columns.install();
        table.getSortOrder().addListener((ListChangeListener<TableColumn<DerivativeHit, ?>>) change -> sort());
        // A second click on a title turns the order around.
        table.getColumns().forEach(column -> column.sortTypeProperty().addListener((observable, before, now) -> sort()));
        table.setContextMenu(menu);
        table.setRowFactory(view -> {
            TableRow<DerivativeHit> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && !row.isEmpty()) opened.run();
            });
            return row;
        });
        equip.accept(table);
    }

    /** The lower, the longer a column stays in a narrow window. */
    private static int importance(String title, FinderResultPage found) {
        String name = plain(title);
        // Only some of the products have this at all, e.g. a cap.
        if (found.hits().stream().filter(hit -> hit.cell(title).isBlank()).count() * 2 > found.hits().size()) return FIRST.size() + LAST.size() + 1;
        return FIRST.contains(name) ? FIRST.indexOf(name) : LAST.contains(name) ? FIRST.size() + 1 + LAST.indexOf(name) : FIRST.size();
    }

    // ── Order ───────────────────────────────────────────────────

    private void sort() {
        if (filling || page == null) return;
        String wanted = "";
        if (!table.getSortOrder().isEmpty()) {
            TableColumn<DerivativeHit, ?> column = table.getSortOrder().getFirst();
            String key = page.sortKeys().get(column.getText());
            if (key == null) return;
            wanted = key + ":" + (column.getSortType() == TableColumn.SortType.DESCENDING ? DESCENDING : ASCENDING);
        }
        if (!wanted.equals(page.query().sort())) sorted.accept(wanted);
    }

    /** The arrow in the titles shows the order the provider has used. */
    private void order(FinderResultPage found) {
        table.getSortOrder().clear();
        String sort = found.query().sort();
        int end = sort.lastIndexOf(':');
        if (end < 0) return;
        String title = found.sortKeys().entrySet().stream().filter(entry -> entry.getValue().equals(sort.substring(0, end))).map(Map.Entry::getKey).findFirst().orElse("");
        table.getColumns().stream().filter(column -> column.getText().equals(title)).findFirst().ifPresent(column -> {
            column.setSortType(sort.endsWith(DESCENDING) ? TableColumn.SortType.DESCENDING : TableColumn.SortType.ASCENDING);
            table.getSortOrder().add(column);
        });
    }

    // ── What is marked ──────────────────────────────────────────

    Optional<DerivativeHit> selected() {
        return table == null || page == null ? Optional.empty() : Optional.ofNullable(table.getSelectionModel().getSelectedItem());
    }

    /** The marked hits, or all of the page when it is at most one. */
    List<DerivativeHit> several() {
        List<DerivativeHit> marked = table == null ? List.of() : List.copyOf(table.getSelectionModel().getSelectedItems());
        return marked.size() > 1 || page == null ? marked : page.hits();
    }

    /** Which columns there are, for the menu of the window. */
    Optional<MenuItem> columns() {
        return columns == null || page == null ? Optional.empty() : Optional.of(columns.menu());
    }

    TableView<DerivativeHit> table() {
        return table;
    }
}
