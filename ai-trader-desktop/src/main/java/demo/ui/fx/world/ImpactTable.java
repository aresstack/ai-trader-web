package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The shares an event reaches with their prices, the user's own first, then industry by industry. Prices that arrive
 * change the lines in place: what is open, chosen and sorted stays so.
 */
final class ImpactTable {
    private static final String UP = "price-up", DOWN = "price-down";
    /** The width a name may claim before less important columns come back, and what stands before it in its cell. */
    private static final double LEAST_NAME = 150, MOST_NAME = 260, BEFORE_NAME = 46;

    private final TreeTableView<ImpactRow> view = new TreeTableView<>();
    private final TreeItem<ImpactRow> root = new TreeItem<>();
    private final Map<TreeTableColumn<ImpactRow, ?>, Function<ImpactRow, Comparable<?>>> orders = new LinkedHashMap<>();
    private final TreeTableColumn<ImpactRow, ImpactRow> name;
    private final TreeTableColumn<ImpactRow, ImpactRow> since;
    private final TableColumns columns;
    private final ContextMenu menu;
    /** Groups are open and industries closed until the user says otherwise; that holds for every event. */
    private final Set<String> turned = new HashSet<>();
    private List<ImpactRow> rows = List.of();
    private final Text measure = new Text();
    private String chosen = "";
    private double named = LEAST_NAME;
    private boolean quiet;

    /**
     * @param onChosen the user, or an advisor, has chosen a line; also called when its prices arrive
     * @param onOpen   a share was double-clicked
     * @param menu     the menu of a share; filled by whoever knows what can be done with one
     */
    ImpactTable(Consumer<ImpactRow> onChosen, Consumer<Company> onOpen, ContextMenu menu) {
        this.menu = menu;
        measure.setFont(Font.font("Segoe UI", 12));
        view.setId("world-impact");
        view.getStyleClass().add("world-impact");
        view.setAccessibleText("Betroffene Werte");
        view.setRoot(root);
        view.setShowRoot(false);
        root.setExpanded(true);
        view.setPlaceholder(new EmptyState(Icons.SECTOR, "Zu diesem Vorgang ist noch keine Wirkung hinterlegt."));

        name = column("name", "Wert", ImpactRow::name, row -> row.name().toLowerCase(Locale.GERMANY), null, null);
        TreeTableColumn<ImpactRow, ImpactRow> effect = column("effect", "Wirkung", row -> row.effect() == null ? "" : CaseText.effect(row.effect()),
                row -> row.effect() == null ? null : row.effect().ordinal(), null, row -> row.effect() == null ? null : CaseReasons.meaning(row.effect()));
        TreeTableColumn<ImpactRow, ImpactRow> price = column("price", "Kurs", ImpactRow::price, row -> row.move() == null ? null : row.move().price(), null, null);
        TreeTableColumn<ImpactRow, ImpactRow> today = column("today", "Heute", row -> CaseText.percent(row.today()), ImpactRow::today, ImpactRow::today, null);
        since = column("since", "Seitdem", row -> CaseText.percent(row.since()), ImpactRow::since, ImpactRow::since, null);
        TreeTableColumn<ImpactRow, ImpactRow> priced = column("priced", "Schon eingepreist?", ImpactRow::priced,
                row -> row.move() == null ? null : row.move().verdict().ordinal(), null,
                row -> row.move() == null ? null : row.move().verdict().meaning(row.effect()));
        TreeTableColumn<ImpactRow, ImpactRow> versus = column("versus", "Zur Branche", row -> CaseText.percent(row.versusIndustry()),
                ImpactRow::versusIndustry, null, null);
        TreeTableColumn<ImpactRow, ImpactRow> certainty = column("certainty", "Sicherheit", row -> row.certainty() == null ? "" : row.certainty().label(),
                row -> row.certainty() == null ? null : row.certainty().ordinal(), null,
                row -> row.certainty() == null ? null : CaseReasons.meaning(row.certainty()));
        view.getColumns().setAll(List.of(name, effect, price, today, since, priced, versus, certainty));
        view.setTreeColumn(name);

        view.setRowFactory(table -> new Line());
        columns = TableColumns.of(view, "world-impact").fills(name, LEAST_NAME).always(effect, since)
                .optional(price, today, priced, certainty, versus).numbers(price, today, since, versus)
                .explain(effect, "Was der Vorgang für das Geschäft bedeutet. Das sagt noch nicht, wohin der Kurs geht.")
                .explain(today, "Veränderung am letzten Handelstag gegenüber dem Tag davor")
                .explain(since, "Veränderung seit dem Zeitpunkt, der oben unter „Kurse seit“ gewählt ist. Bei einer Branche der Durchschnitt ihrer Aktien.")
                .explain(priced, "Hat der Kurs auf den Vorgang schon reagiert? Verglichen wird mit dem Markt, der Branche und den üblichen Schwankungen der Aktie.")
                .explain(versus, "Um wie viele Prozentpunkte die Aktie seitdem besser oder schlechter lief als der Durchschnitt ihrer Branche")
                .explain(certainty, "Wie sicher der Zusammenhang ist: belegt, wahrscheinlich oder Vermutung").install();
        // Setting the policy sorts at once, so it comes after everything the sorting needs.
        view.setSortPolicy(table -> {
            arrange();
            return true;
        });

        view.getSelectionModel().selectedItemProperty().addListener((observable, before, item) -> {
            if (quiet || item == null || item.getValue() == null) return;
            chosen = item.getValue().key();
            onChosen.accept(item.getValue());
        });
        view.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) company().ifPresent(onOpen);
        });
        view.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) company().ifPresent(onOpen);
        });
    }

    TreeTableView<ImpactRow> node() {
        return view;
    }

    /** The columns to choose from, for the window's menu. */
    Menu columns() {
        return columns.menu();
    }

    /** The share the chosen line stands for; empty for a group and an industry. */
    Optional<Company> company() {
        return selected().map(ImpactRow::company).map(step -> step.company());
    }

    Optional<ImpactRow> selected() {
        return ImpactRow.find(rows, chosen);
    }

    List<ImpactRow> rows() {
        return rows;
    }

    /** @param sinceText title of the column of moves, "Seit 12.12." */
    void show(List<ImpactRow> groups, String sinceText) {
        if (!sinceText.equals(since.getText())) {
            since.setText(sinceText);
            columns.refresh();
        }
        if (groups.equals(rows)) return;
        rows = groups;
        double longest = longest(groups);
        if (longest != named) {
            named = longest;
            columns.fills(name, longest);
        }
        arrange();
    }

    /** Names are read whole before another column takes their room; the shares inside an industry count once it is open. */
    private double longest(List<ImpactRow> groups) {
        double longest = LEAST_NAME;
        for (ImpactRow group : groups) {
            for (ImpactRow row : group.children()) {
                if (row.kind() == ImpactRow.Kind.NOTE) continue;
                measure.setText(row.name());
                longest = Math.max(longest, Math.ceil(measure.getLayoutBounds().getWidth()) + BEFORE_NAME);
            }
        }
        return Math.min(MOST_NAME, longest);
    }

    /** Chooses a line without telling anybody; opens what it stands in. */
    void select(String key) {
        chosen = key == null ? "" : key;
        quiet = true;
        try {
            mark(true);
        } finally {
            quiet = false;
        }
    }

    // ── Keeping the lines ───────────────────────────────────────

    /** Brings the lines up to date in the order the user has asked for; the groups themselves keep their places. */
    private void arrange() {
        List<ImpactRow> ordered = view.getSortOrder().isEmpty() ? rows : ImpactRow.sorted(rows, order());
        quiet = true;
        try {
            sync(root, ordered);
            mark(false);
        } finally {
            quiet = false;
        }
        columns.refresh();
    }

    private void sync(TreeItem<ImpactRow> parent, List<ImpactRow> children) {
        Map<String, TreeItem<ImpactRow>> before = new HashMap<>();
        for (TreeItem<ImpactRow> item : parent.getChildren()) before.put(item.getValue().key(), item);
        List<TreeItem<ImpactRow>> next = new ArrayList<>();
        for (ImpactRow row : children) {
            TreeItem<ImpactRow> item = before.get(row.key());
            if (item == null) item = line(row);
            else if (!row.equals(item.getValue())) item.setValue(row);
            sync(item, row.children());
            next.add(item);
        }
        if (!parent.getChildren().equals(next)) parent.getChildren().setAll(next);
    }

    private TreeItem<ImpactRow> line(ImpactRow row) {
        TreeItem<ImpactRow> item = new TreeItem<>(row);
        boolean usual = row.kind() == ImpactRow.Kind.GROUP;
        item.setExpanded(turned.contains(row.key()) != usual);
        item.expandedProperty().addListener((observable, before, open) -> {
            if (quiet) return;
            if (open == usual) turned.remove(row.key());
            else turned.add(row.key());
        });
        return item;
    }

    /** @param open also opens the industry the line stands in, and brings it into sight */
    private void mark(boolean open) {
        TreeItem<ImpactRow> item = find(root, chosen);
        if (item == null) {
            view.getSelectionModel().clearSelection();
            return;
        }
        if (open) for (TreeItem<ImpactRow> above = item.getParent(); above != null; above = above.getParent()) above.setExpanded(true);
        int row = view.getRow(item);
        if (row < 0) {
            view.getSelectionModel().clearSelection();
            return;
        }
        if (view.getSelectionModel().getSelectedItem() != item || view.getSelectionModel().getSelectedIndices().size() != 1) {
            view.getSelectionModel().clearAndSelect(row);
        }
        if (open && row > 8) view.scrollTo(Math.max(0, row - 2));
    }

    private static TreeItem<ImpactRow> find(TreeItem<ImpactRow> from, String key) {
        for (TreeItem<ImpactRow> item : from.getChildren()) {
            if (item.getValue().key().equals(key)) return item;
            TreeItem<ImpactRow> below = find(item, key);
            if (below != null) return below;
        }
        return null;
    }

    /** Unknown values stay at the end, whichever way the column is sorted. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Comparator<ImpactRow> order() {
        Comparator<ImpactRow> order = null;
        for (TreeTableColumn<ImpactRow, ?> column : view.getSortOrder()) {
            Function<ImpactRow, Comparable<?>> value = orders.get(column);
            if (value == null) continue;
            boolean down = column.getSortType() == TreeTableColumn.SortType.DESCENDING;
            Comparator<ImpactRow> next = (one, other) -> {
                Comparable first = value.apply(one);
                Comparable second = value.apply(other);
                if (first == null || second == null) return first == second ? 0 : first == null ? 1 : -1;
                return down ? second.compareTo(first) : first.compareTo(second);
            };
            order = order == null ? next : order.thenComparing(next);
        }
        return order == null ? (one, other) -> 0 : order;
    }

    // ── Lines and columns ───────────────────────────────────────

    /**
     * @param move colours the text by whether the price went up or down; null for a column that is no price move
     * @param tip  what the entry means; null for none
     */
    private TreeTableColumn<ImpactRow, ImpactRow> column(String id, String title, Function<ImpactRow, String> text, Function<ImpactRow, Comparable<?>> order,
                                                         Function<ImpactRow, Double> move, Function<ImpactRow, String> tip) {
        TreeTableColumn<ImpactRow, ImpactRow> column = new TreeTableColumn<>(title);
        column.setId(id);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getValue()));
        column.setCellFactory(made -> new TreeTableCell<>() {
            private final Tooltip explanation = new Tooltip();

            {
                explanation.setWrapText(true);
                explanation.setMaxWidth(360);
            }

            @Override protected void updateItem(ImpactRow row, boolean empty) {
                super.updateItem(row, empty);
                String shown = empty || row == null ? null : text.apply(row);
                setText(shown);
                Double percent = empty || row == null || move == null ? null : move.apply(row);
                style(UP, percent != null && percent >= 0.05);
                style(DOWN, percent != null && percent <= -0.05);
                String meaning = shown == null || shown.isEmpty() || tip == null ? null : tip.apply(row);
                if (meaning != null) explanation.setText(meaning);
                Tooltip wanted = meaning == null ? null : explanation;
                if (meaning != null ? getTooltip() != wanted : getTooltip() == explanation) setTooltip(wanted);
            }

            private void style(String name, boolean on) {
                if (on == getStyleClass().contains(name)) return;
                if (on) getStyleClass().add(name);
                else getStyleClass().remove(name);
            }
        });
        orders.put(column, order);
        return column;
    }

    private final class Line extends TreeTableRow<ImpactRow> {
        @Override protected void updateItem(ImpactRow row, boolean empty) {
            super.updateItem(row, empty);
            ImpactRow.Kind kind = empty || row == null ? null : row.kind();
            style("quote-group", kind == ImpactRow.Kind.GROUP);
            style("impact-note", kind == ImpactRow.Kind.NOTE);
            style("impact-industry", kind == ImpactRow.Kind.INDUSTRY);
            setContextMenu(kind == ImpactRow.Kind.COMPANY ? menu : null);
        }

        private void style(String name, boolean on) {
            if (on == getStyleClass().contains(name)) return;
            if (on) getStyleClass().add(name);
            else getStyleClass().remove(name);
        }
    }
}
