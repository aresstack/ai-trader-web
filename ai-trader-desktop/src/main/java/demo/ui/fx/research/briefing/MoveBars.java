package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingText;
import javafx.geometry.Orientation;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * Price moves one below the other on a common scale: a fall reaches to the left, a rise to the right. So one
 * sees without reading whether a share fell alone or together with its industry and its market.
 */
final class MoveBars extends Region {
    private static final double ROW = 21, BAR = 8, GAP = 8;
    /** Tiny moves stay tiny: the scale never gets finer than this many percent. */
    private static final double FINEST = 1;

    /** @param own the move this is about; the others are what it is compared with */
    record Row(String name, double percent, boolean own, String tooltip) {
    }

    private final Region zero = new Region();
    private final List<Label> names = new ArrayList<>();
    private final List<Label> values = new ArrayList<>();
    private final List<Region> bars = new ArrayList<>();
    private List<Row> rows = List.of();

    MoveBars() {
        getStyleClass().add("move-bars");
        zero.getStyleClass().add("zero");
    }

    void show(List<Row> next) {
        if (next.equals(rows)) return;
        rows = List.copyOf(next);
        names.clear();
        values.clear();
        bars.clear();
        for (Row row : rows) {
            Label name = new Label(row.name());
            Label value = new Label(BriefingText.signed(row.percent()));
            Region bar = new Region();
            bar.getStyleClass().addAll("bar", row.percent() > 0 ? "up" : "down");
            bar.setVisible(Math.abs(row.percent()) >= 0.005);
            if (row.own()) {
                name.getStyleClass().add("own");
                value.getStyleClass().add("own");
            } else {
                bar.getStyleClass().add("other");
            }
            name.setTooltip(new Tooltip(row.tooltip().isEmpty() ? row.name() : row.tooltip()));
            names.add(name);
            values.add(value);
            bars.add(bar);
        }
        getChildren().setAll(bars);
        getChildren().add(zero);
        getChildren().addAll(names);
        getChildren().addAll(values);
        zero.setVisible(!rows.isEmpty());
        requestLayout();
    }

    private static double widest(List<Label> labels) {
        return labels.stream().mapToDouble(label -> Math.ceil(label.prefWidth(-1))).max().orElse(0);
    }

    @Override protected void layoutChildren() {
        if (rows.isEmpty()) return;
        double width = getWidth();
        double value = widest(values);
        double name = Math.min(widest(names), Math.max(40, (width - value - 2 * GAP) * 0.55));
        double left = name + GAP;
        double room = Math.max(10, width - left - value - GAP);
        double most = Math.max(FINEST, rows.stream().mapToDouble(row -> Math.abs(row.percent())).max().orElse(0));
        double lowest = rows.stream().mapToDouble(Row::percent).min().orElse(0);
        double highest = rows.stream().mapToDouble(Row::percent).max().orElse(0);
        // The zero line leaves each side the room its longest bar needs.
        double toLeft = lowest < 0 ? Math.min(1, -lowest / most) : 0;
        double toRight = highest > 0 ? Math.min(1, highest / most) : 0;
        double both = Math.max(0.0001, Math.max(toLeft, 0.04) + Math.max(toRight, 0.04));
        double centre = left + room * Math.max(toLeft, 0.04) / both;
        double unit = room / both / most;
        for (int i = 0; i < rows.size(); i++) {
            double y = i * ROW;
            place(names.get(i), 0, y, name);
            double text = Math.ceil(values.get(i).prefWidth(-1));
            place(values.get(i), width - text, y, text);
            double length = Math.max(2, Math.abs(rows.get(i).percent()) * unit);
            double x = rows.get(i).percent() < 0 ? centre - length : centre;
            bars.get(i).resizeRelocate(snapPositionX(x), snapPositionY(y + (ROW - BAR) / 2), snapSizeX(length), BAR);
        }
        zero.resizeRelocate(snapPositionX(centre) - 0.5, 1, 1, rows.size() * ROW - 2);
    }

    private void place(Label label, double x, double y, double width) {
        double height = label.prefHeight(-1);
        label.resizeRelocate(snapPositionX(x), snapPositionY(y + (ROW - height) / 2), width, height);
    }

    @Override public Orientation getContentBias() {
        return null;
    }

    @Override protected double computePrefHeight(double width) {
        return rows.size() * ROW;
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return widest(names) + widest(values) + 2 * GAP + 120;
    }

    @Override protected double computeMinWidth(double height) {
        return 120;
    }
}
