package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.python.CellText;
import com.aresstack.aitrader.application.python.PythonReport;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.TableColumns;
import javafx.beans.binding.DoubleBinding;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * A table of a result. Unlike the program's own tables nobody knows its columns beforehand and all of them count, so it
 * is as wide as its entries need and scrolls sideways in a narrow window instead of leaving columns out.
 */
final class LabTable extends TableView<List<Object>> {
    /** So many rows of a long table are in sight, the others are scrolled to; for a few more than these nobody should have to. */
    private static final int ROWS = 14, WITHOUT_SCROLLING = 20;
    private static final double HEAD = 25, SCROLL_BAR = 9;
    private static final double CELL_PADDING = 14, TITLE_PADDING = 26, NARROWEST = 44, TEXT = 300;
    private static final Font CELL_FONT = Font.font("Segoe UI", 12), NAME_FONT = Font.font("Segoe UI", FontWeight.BOLD, 12);
    private static final Font TITLE_FONT = Font.font("Segoe UI", FontWeight.BOLD, 11);
    private static final Comparator<Object> ORDER = order();
    /** All rows are in sight. JavaFX shows the bar at the side then as well, once there is one at the bottom; the style takes it away. */
    private static final PseudoClass WHOLE = PseudoClass.getPseudoClass("whole");

    private final DoubleBinding rowHeight = ThemeManager.get().row(24);
    private final PythonReport.Table table;
    private final List<Boolean> grouped = new ArrayList<>();
    /** What each column needs, and what it gets when the window is too narrow for that. */
    private final double[] natural, least;
    private double most = 2, needed = 2;
    private boolean alone;

    LabTable(PythonReport.Table table) {
        this.table = table;
        natural = new double[table.columns().size()];
        least = new double[natural.length];
        getStyleClass().add("lab-table");
        setAccessibleText(table.title().isEmpty() ? "Tabelle" : table.title());
        setPlaceholder(new Text(""));
        for (int at = 0; at < natural.length; at++) {
            PythonReport.Column column = table.columns().get(at);
            boolean number = column.kind() == PythonReport.Kind.NUMBER;
            grouped.add(!number || !names(at));
            natural[at] = Math.max(NARROWEST, Math.max(width(LabWords.heading(column.name()), TITLE_FONT) + TITLE_PADDING, longest(at) + CELL_PADDING));
            least[at] = number ? natural[at] : Math.min(natural[at], TEXT);
            getColumns().add(column(at, column, number));
        }
        for (int at = 0; at < natural.length; at++) {
            most += natural[at];
            needed += least[at];
        }
        setMinWidth(0);
        setPrefWidth(most + bar());
        setMaxWidth(most + bar());
        setItems(FXCollections.observableArrayList(table.rows()));
        setContextMenu(menu());
        widthProperty().addListener((property, before, width) -> share(width.doubleValue()));
        heightProperty().addListener((property, before, height) -> whole());
        rowHeight.addListener((property, before, height) -> requestLayout());
        share(0);
    }

    /** The only thing on the page: it may use the window's whole height. */
    void alone() {
        alone = true;
        requestLayout();
    }

    /** The table with tabs between the columns, as a spreadsheet takes it from the clipboard. */
    String copy(String separator) {
        StringBuilder text = new StringBuilder(String.join(separator, table.columns().stream().map(column -> quoted(LabWords.heading(column.name()), separator)).toList()));
        for (List<Object> row : getItems()) {
            text.append('\n');
            for (int at = 0; at < natural.length; at++) {
                Object value = row.get(at);
                if (at > 0) text.append(separator);
                text.append(value == null ? "" : switch (value) {
                    case Double exact -> Double.toString(exact).replace('.', ',');
                    // A headline that begins like a formula must stay a text in a spreadsheet.
                    case String words when words.matches("(?s)[=+\\-@\t\r].*") -> quoted("'" + words, separator);
                    default -> quoted(CellText.of(value, 0, false), separator);
                });
            }
        }
        return text.toString();
    }

    private static String quoted(String text, String separator) {
        return text.contains(separator) || text.contains("\"") || text.contains("\n") ? '"' + text.replace("\"", "\"\"") + '"' : text;
    }

    private ContextMenu menu() {
        MenuItem copy = new MenuItem("Tabelle kopieren");
        copy.setOnAction(event -> LabFiles.copy(copy("\t")));
        MenuItem save = new MenuItem("Tabelle speichern …");
        save.setOnAction(event -> LabFiles.saveTable(this, table.title(), copy(";")));
        return new ContextMenu(copy, save);
    }

    private TableColumn<List<Object>, Object> column(int at, PythonReport.Column column, boolean number) {
        TableColumn<List<Object>, Object> created = new TableColumn<>(LabWords.heading(column.name()));
        created.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(row.getValue().get(at)));
        created.setComparator(column.kind() == PythonReport.Kind.TIME ? Comparator.comparing(LabTable::day, Comparator.nullsFirst(Comparator.naturalOrder())) : ORDER);
        created.setMinWidth(NARROWEST);
        if (number) created.getStyleClass().add(TableColumns.NUMBER_STYLE);
        if (at < table.index()) created.getStyleClass().add("lab-index");
        created.setCellFactory(unused -> new TableCell<>() {
            @Override protected void updateItem(Object value, boolean empty) {
                super.updateItem(value, empty);
                String text = empty ? null : text(at, value);
                setText(text);
                setTooltip(text != null && natural[at] > getTableColumn().getWidth() + 1 && width(text, font(at)) + CELL_PADDING > getTableColumn().getWidth()
                        ? new Tooltip(text) : null);
            }
        });
        return created;
    }

    private String text(int column, Object value) {
        String text = CellText.of(value, table.columns().get(column).digits(), grouped.get(column)).replace('\n', ' ');
        return !(value instanceof String) ? text : column < table.index() ? LabWords.row(text) : LabWords.cell(text);
    }

    /** Numbers that name something, above all years: a dot between the thousands would only disturb. */
    private boolean names(int column) {
        if (table.columns().get(column).digits() > 0) return false;
        return table.rows().stream().map(row -> row.get(column)).allMatch(value -> value == null
                || value instanceof Long number && number >= 1500 && number <= 2500);
    }

    private double longest(int column) {
        // The entry with the most letters is the widest one or nearly so; a minus sign is narrower than a digit.
        return table.rows().stream().map(row -> text(column, row.get(column))).max(Comparator.comparingInt(String::length))
                .map(text -> width(table.columns().get(column).kind() == PythonReport.Kind.NUMBER ? text.replaceAll("[\\d-]", "0") : text, font(column))).orElse(0.0);
    }

    /** What names the rows is written in bold. */
    private Font font(int column) {
        return column < table.index() ? NAME_FONT : CELL_FONT;
    }

    private static double width(String text, Font font) {
        Text ruler = new Text(text);
        ruler.setFont(font);
        return Math.ceil(ruler.getLayoutBounds().getWidth());
    }

    /** Long texts give way first; what is left of the window's width goes back to them. */
    private void share(double width) {
        double part = most > needed ? Math.max(0, Math.min(1, (width - bar() - needed) / (most - needed))) : 0;
        for (int at = 0; at < natural.length; at++) {
            double wide = Math.floor(least[at] + (natural[at] - least[at]) * part);
            // At exactly 80 JavaFX takes the width for its own default and measures the column again.
            getColumns().get(at).setPrefWidth(wide == 80 ? 79.5 : wide);
        }
        whole();
    }

    private void whole() {
        pseudoClassStateChanged(WHOLE, (alone || table.rows().size() <= WITHOUT_SCROLLING) && getHeight() >= computePrefHeight(getWidth()) - 0.5);
    }

    private double bar() {
        return table.rows().size() > WITHOUT_SCROLLING ? SCROLL_BAR : 0;
    }

    // As high as its rows, and the bar at the bottom where the width asks for one.

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefHeight(double width) {
        int rows = table.rows().size();
        return height(alone || rows <= WITHOUT_SCROLLING ? rows : ROWS) + (width >= 0 && width < needed + bar() ? SCROLL_BAR : 0);
    }

    @Override protected double computeMaxHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computeMinHeight(double width) {
        double whole = computePrefHeight(width);
        return alone ? Math.min(whole, height(5)) : whole;
    }

    private double height(int rows) {
        return HEAD + rows * rowHeight.get() + 3;
    }

    private static Comparator<Object> order() {
        Collator german = Collator.getInstance(Locale.GERMANY);
        return Comparator.nullsFirst((first, second) -> first instanceof Number a && second instanceof Number b ? Double.compare(a.doubleValue(), b.doubleValue())
                : german.compare(first.toString(), second.toString()));
    }

    /** "30.12.2026 09:15" as a text that sorts by time. */
    private static String day(Object value) {
        if (value == null) return null;
        String text = value.toString();
        return text.matches("\\d\\d\\.\\d\\d\\.\\d{4}.*") ? text.substring(6, 10) + text.substring(3, 5) + text.substring(0, 2) + text.substring(10) : text;
    }
}
