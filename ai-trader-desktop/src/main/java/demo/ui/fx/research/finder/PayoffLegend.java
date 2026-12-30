package demo.ui.fx.research.finder;

import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.shape.Line;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Which line is which product, and what each of them brings for what is asked: as many beside each other as there is
 * room for. A click on a name chooses the product; the mouse on it brings its line forward.
 */
final class PayoffLegend extends Region {
    private static final double ROW = 17, SWATCH = 14, GAP = 6, BETWEEN = 20, CROSS = 14;
    /** Room for the longest names with their figures, and where more of it only tears them apart. */
    private static final double LEAST = 330, MOST = 400;

    /**
     * @param slot   its colour, see {@link Compared}
     * @param held   whether it stays until it is taken out
     * @param result what it brings, e.g. "+214 €"
     */
    record Entry(String key, int slot, String name, boolean chosen, boolean held, String result, String percent) {
    }

    private static final class Row {
        private final Line swatch = new Line();
        private final Label name = new Label(), result = new Label(), percent = new Label();
        private final Button away = new Button(null, Icons.of(Icons.CLOSE, 8));
        private Entry entry;
    }

    private final List<Row> rows = new ArrayList<>();
    private List<Entry> entries = List.of();
    private Consumer<String> picked = key -> { }, released = key -> { }, pointed = key -> { };

    PayoffLegend() {
        setId("finder-payoff-legend");
        getStyleClass().add("payoff-legend");
        setMinWidth(0);
        addEventHandler(MouseEvent.MOUSE_MOVED, event -> pointed.accept(at(event)));
        addEventHandler(MouseEvent.MOUSE_EXITED, event -> pointed.accept(null));
        addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            String key = at(event);
            if (event.getButton() == MouseButton.PRIMARY && key != null) picked.accept(key);
        });
    }

    void setOnPick(Consumer<String> listener) {
        picked = listener;
    }

    void setOnRelease(Consumer<String> listener) {
        released = listener;
    }

    /** Told the product the mouse is on, null when it is on none. */
    void setOnPoint(Consumer<String> listener) {
        pointed = listener;
    }

    void show(List<Entry> next) {
        boolean others = next.size() != entries.size();
        entries = List.copyOf(next);
        while (rows.size() < entries.size()) rows.add(row());
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            boolean used = i < entries.size();
            for (var node : List.of(row.swatch, row.name, row.result, row.percent, row.away)) node.setVisible(used);
            if (!used) continue;
            Entry entry = entries.get(i);
            if (row.entry == null || row.entry.slot() != entry.slot() || row.entry.chosen() != entry.chosen()) {
                row.swatch.getStyleClass().setAll("swatch", PayoffChart.slot(entry.slot()));
                row.name.getStyleClass().setAll("label", entry.chosen() ? "chosen-name" : "name");
                if (entry.chosen()) row.swatch.getStyleClass().add("chosen");
            }
            row.entry = entry;
            row.name.setText(entry.name());
            row.result.setText(entry.result());
            row.percent.setText(entry.percent());
            row.away.setVisible(entry.held());
        }
        if (others) requestParentLayout();
        requestLayout();
    }

    private Row row() {
        Row row = new Row();
        row.swatch.setManaged(false);
        row.result.getStyleClass().add("result");
        row.percent.getStyleClass().add("percent");
        for (Label label : List.of(row.name, row.result, row.percent)) {
            label.setManaged(false);
            label.setMouseTransparent(true);
        }
        row.away.getStyleClass().add("away");
        row.away.setFocusTraversable(false);
        row.away.setManaged(false);
        row.away.setTooltip(new Tooltip("Aus dem Bild nehmen"));
        row.away.setOnAction(event -> released.accept(row.entry.key()));
        getChildren().addAll(row.swatch, row.name, row.result, row.percent, row.away);
        return row;
    }

    private int across(double width) {
        return (int) Math.max(1, Math.min(Math.max(1, entries.size()), Math.floor((width + BETWEEN) / (LEAST + BETWEEN))));
    }

    private int down(double width) {
        int across = across(width);
        return (entries.size() + across - 1) / across;
    }

    private String at(MouseEvent event) {
        for (int i = 0; i < entries.size(); i++) {
            Label name = rows.get(i).name;
            if (event.getY() >= name.getLayoutY() && event.getY() < name.getLayoutY() + ROW && event.getX() >= name.getLayoutX() - SWATCH - GAP
                    && event.getX() < rows.get(i).percent.getLayoutX() + rows.get(i).percent.getWidth()) return entries.get(i).key();
        }
        return null;
    }

    @Override protected void layoutChildren() {
        if (entries.isEmpty()) return;
        int across = across(getWidth()), down = down(getWidth());
        double wide = Math.min(MOST, (getWidth() + BETWEEN) / across - BETWEEN), result = 0, percent = 0;
        boolean anyHeld = entries.stream().anyMatch(Entry::held);
        for (int i = 0; i < entries.size(); i++) {
            rows.get(i).name.applyCss();
            rows.get(i).result.applyCss();
            rows.get(i).percent.applyCss();
            result = Math.max(result, Math.ceil(rows.get(i).result.prefWidth(-1)));
            percent = Math.max(percent, Math.ceil(rows.get(i).percent.prefWidth(-1)));
        }
        double cross = anyHeld ? CROSS + GAP : 0;
        for (int i = 0; i < entries.size(); i++) {
            Row row = rows.get(i);
            double x = i / down * (wide + BETWEEN), y = i % down * ROW, end = x + wide;
            ChartParts.line(row.swatch, x + 1, y + ROW / 2, x + SWATCH - 1, y + ROW / 2);
            row.away.resizeRelocate(end - CROSS, y + (ROW - CROSS) / 2, CROSS, CROSS);
            row.percent.resizeRelocate(end - cross - percent, y, percent, ROW);
            row.result.resizeRelocate(end - cross - percent - GAP - result, y, result, ROW);
            double from = x + SWATCH + GAP;
            row.name.resizeRelocate(from, y, Math.max(0, Math.min(Math.ceil(row.name.prefWidth(-1)), end - cross - percent - result - 2 * GAP - from)), ROW);
        }
    }

    @Override public javafx.geometry.Orientation getContentBias() {
        return javafx.geometry.Orientation.HORIZONTAL;
    }

    @Override protected double computePrefWidth(double height) {
        return LEAST;
    }

    @Override protected double computePrefHeight(double width) {
        return down(width < 0 ? LEAST : width) * ROW;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    List<Entry> entries() {
        return entries;
    }
}
