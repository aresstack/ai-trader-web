package demo.ui.fx.ui;

import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * A form in columns: the names below each other, beside them the fields, all equally wide. A wide window shows several
 * such columns, each read from top to bottom; a narrow one shows one. Nothing is cut and nothing stands askew, whatever
 * fields there are.
 *
 * <pre>{@code
 * FieldGrid form = new FieldGrid();
 * form.add("Emittent", issuer);
 * form.add("Basispreis", FieldGrid.range(from, to));
 * }</pre>
 *
 * <p>It is a grid so that name and field are known to belong together; the places are its own.</p>
 */
public final class FieldGrid extends GridPane {
    private static final double ROW = Ui.CONTROL_HEIGHT, LINE = 4, BEFORE = 8, BETWEEN = 24;
    /** So wide a field is at least, and at most where there is room to spare. */
    private static final double LEAST = 156, MOST = 210;
    /** More columns than this would be read as a table. */
    private static final int COLUMNS = 4;

    private record Entry(Label name, Region field) {
    }

    private final List<Entry> entries = new ArrayList<>();
    private FieldGrid beside;
    private int placedAcross, placedCount;

    public FieldGrid() {
        getStyleClass().add("field-grid");
    }

    /** A further field; its name explains itself through the glossary where that knows the term. */
    public Label add(String name, Region field) {
        return add(name, name, field);
    }

    /** @param term what the glossary knows the name by, e.g. "Spread" for "Spread in %" */
    public Label add(String name, String term, Region field) {
        Label label = new Label(name);
        label.getStyleClass().add("field-name");
        label.setLabelFor(field);
        Terms.explain(label, term);
        entries.add(new Entry(label, field));
        placedAcross = 0;
        getChildren().addAll(label, field);
        return label;
    }

    /** Two fields for one name, "from – to", each as wide as the other. */
    public static HBox range(Region from, Region to) {
        Label dash = new Label("–");
        dash.setMinWidth(Region.USE_PREF_SIZE);
        HBox range = beside(from, dash, to);
        from.setPrefWidth(10);
        to.setPrefWidth(10);
        HBox.setHgrow(to, Priority.ALWAYS);
        return range;
    }

    /** What belongs to one name; the first part takes the room that is left. */
    public static HBox beside(Region first, Region... others) {
        HBox box = new HBox(4, first);
        box.getChildren().addAll(others);
        box.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(first, Priority.ALWAYS);
        return box;
    }

    public void clear() {
        entries.clear();
        placedAcross = 0;
        getChildren().clear();
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** Two forms below each other: their columns stand below each other too, as long as both are in sight. */
    public void alignWith(FieldGrid other) {
        beside = other;
        other.beside = this;
        visibleProperty().addListener(observable -> other.requestLayout());
        other.visibleProperty().addListener(observable -> requestLayout());
    }

    // ── Room ────────────────────────────────────────────────────

    /** The columns for a width: where each begins, and how wide its names and all fields are. */
    private record Columns(double[] starts, double[] names, double field) {
        int count() {
            return names.length;
        }
    }

    private Columns columns(double width) {
        double room = width - sides();
        double[] names = names(COLUMNS);
        for (int count = COLUMNS - 1; count > 0 && taken(names) > room; count--) names = names(count);
        double named = 0;
        for (double name : names) named += name + BEFORE;
        double field = Math.max(0, Math.floor(Math.min(MOST, (room + BETWEEN - named) / names.length - BETWEEN)));
        double[] starts = new double[names.length];
        for (int at = 1; at < starts.length; at++) starts[at] = starts[at - 1] + names[at - 1] + BEFORE + field + BETWEEN;
        return new Columns(starts, names, field);
    }

    /** The widest name of every column, of at most so many columns; fewer when that is enough for all fields. */
    private double[] names(int most) {
        FieldGrid other = beside != null && beside.isVisible() ? beside : null;
        double[] names = new double[Math.max(1, Math.max(used(most), other == null ? 0 : other.used(most)))];
        widen(names);
        if (other != null) other.widen(names);
        return names;
    }

    private int used(int most) {
        return entries.isEmpty() ? 0 : (entries.size() - 1) / down(most) + 1;
    }

    private void widen(double[] names) {
        for (int at = 0; at < entries.size(); at++) {
            int column = at / down(names.length);
            names[column] = Math.max(names[column], Math.ceil(entries.get(at).name().prefWidth(-1)));
        }
    }

    private static double taken(double[] names) {
        double taken = -BETWEEN;
        for (double name : names) taken += name + BEFORE + LEAST + BETWEEN;
        return taken;
    }

    private double sides() {
        return snappedLeftInset() + snappedRightInset();
    }

    /** How many fields stand below each other. */
    private int down(int across) {
        return Math.max(1, (entries.size() + across - 1) / across);
    }

    @Override protected void layoutChildren() {
        Columns columns = columns(getWidth());
        int down = down(columns.count());
        place(columns.count(), down);
        for (int at = 0; at < entries.size(); at++) {
            Entry entry = entries.get(at);
            int column = at / down;
            double x = snappedLeftInset() + columns.starts()[column], y = snappedTopInset() + at % down * (ROW + LINE), names = columns.names()[column];
            double height = entry.name().prefHeight(-1);
            entry.name().resizeRelocate(x, Math.round(y + (ROW - height) / 2), names, height);
            entry.field().resizeRelocate(x + names + BEFORE, y, columns.field(), ROW);
        }
    }

    /** Where each stands is told to the grid as well: a name and its field are neighbours in one row. */
    private void place(int across, int down) {
        if (across == placedAcross && placedCount == entries.size()) return;
        placedAcross = across;
        placedCount = entries.size();
        for (int at = 0; at < entries.size(); at++) {
            int column = at / down * 2, row = at % down;
            setConstraints(entries.get(at).name(), column, row);
            setConstraints(entries.get(at).field(), column + 1, row);
        }
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computePrefHeight(double width) {
        if (entries.isEmpty()) return 0;
        int down = down(columns(width < 0 ? computePrefWidth(-1) : width).count());
        return snappedTopInset() + down * ROW + (down - 1) * LINE + snappedBottomInset();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return sides() + taken(names(2));
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computeMaxWidth(double height) {
        return Double.MAX_VALUE;
    }

    @Override protected double computeMaxHeight(double width) {
        return Double.MAX_VALUE;
    }
}
