package demo.ui.fx.research.company;

import demo.ui.fx.research.briefing.Bits;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * One figure over the years as columns on a common ground line, the oldest at the left. A loss hangs below the line, an
 * expected value is pale with a dashed edge. Every column names its number as long as the names have room beside each
 * other; the newest goes first, and the tooltip always says it.
 */
final class YearColumns extends Region {
    private static final double WIDEST = 24, SLOT = 78, LABEL = 15, BARS = 74;

    /**
     * @param text     the number as it is read, e.g. "6,2 Mrd. €"
     * @param expected true for an estimate of the analysts
     */
    record Value(String year, double value, String text, boolean expected) {
    }

    private final Region ground = new Region();
    private final List<Region> bars = new ArrayList<>();
    private final List<Region> areas = new ArrayList<>();
    private final List<Label> years = new ArrayList<>(), texts = new ArrayList<>();
    private List<Value> values = List.of();

    YearColumns() {
        getStyleClass().add("year-columns");
        ground.getStyleClass().add("ground");
    }

    void show(List<Value> next) {
        if (next.equals(values)) return;
        values = List.copyOf(next);
        bars.clear();
        areas.clear();
        years.clear();
        texts.clear();
        for (int i = 0; i < values.size(); i++) {
            Value value = values.get(i);
            Region bar = new Region(), area = new Region();
            bar.getStyleClass().add("bar");
            bar.setMouseTransparent(true);
            if (value.expected()) bar.getStyleClass().add("expected");
            else if (i == values.size() - 1 || values.get(i + 1).expected()) bar.getStyleClass().add("newest");
            if (value.value() < 0) bar.getStyleClass().add("below");
            area.getStyleClass().add("area");
            Bits.tip(area, value.year() + ": " + value.text() + (value.expected() ? "\nErwartet von den Analysten" : ""));
            Label year = Bits.whole(value.year(), "tick"), text = Bits.whole(value.text(), "column-value");
            year.setMouseTransparent(true);
            text.setMouseTransparent(true);
            bars.add(bar);
            areas.add(area);
            years.add(year);
            texts.add(text);
        }
        List<Node> all = new ArrayList<>(areas);
        all.addAll(bars);
        all.add(ground);
        all.addAll(years);
        all.addAll(texts);
        getChildren().setAll(all);
        requestLayout();
    }

    boolean isEmpty() {
        return values.isEmpty();
    }

    @Override protected double computePrefHeight(double width) {
        boolean losses = values.stream().anyMatch(value -> value.value() < 0);
        return snappedTopInset() + LABEL + BARS + (losses ? LABEL : 0) + LABEL + 3 + snappedBottomInset();
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefWidth(double height) {
        return snappedLeftInset() + SLOT * Math.max(1, values.size()) + snappedRightInset();
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected void layoutChildren() {
        if (values.isEmpty()) return;
        double left = snappedLeftInset(), top = snappedTopInset() + LABEL, wide = getWidth() - left - snappedRightInset();
        double slot = Math.min(SLOT, wide / values.size()), bar = Math.min(WIDEST, Math.max(4, slot * 0.5));
        double highest = Math.max(0, values.stream().mapToDouble(Value::value).max().orElse(0));
        double lowest = Math.min(0, values.stream().mapToDouble(Value::value).min().orElse(0));
        double span = highest > lowest ? highest - lowest : 1;
        double zero = snapPositionY(top + BARS * highest / span), foot = getHeight() - snappedBottomInset() - LABEL;
        double free = Double.MAX_VALUE;
        for (int i = values.size() - 1; i >= 0; i--) {
            double x = left + i * slot, middle = x + slot / 2, value = values.get(i).value();
            double length = Math.max(2, Math.abs(value) / span * BARS), y = value < 0 ? zero : zero - length;
            bars.get(i).resizeRelocate(snapPositionX(middle - bar / 2), snapPositionY(y), snapSizeX(bar), snapSizeY(length));
            areas.get(i).resizeRelocate(x, 0, slot, getHeight());
            centre(years.get(i), middle, foot, slot);
            Label text = texts.get(i);
            double needs = Math.ceil(text.prefWidth(-1));
            boolean fits = middle + needs / 2 <= Math.min(free, getWidth() + 2) && middle - needs / 2 >= -2;
            text.setVisible(fits);
            if (!fits) continue;
            centre(text, middle, value < 0 ? y + length + 1 : y - LABEL, needs);
            free = middle - needs / 2 - 4;
        }
        ground.resizeRelocate(left, zero, slot * values.size(), 1);
    }

    private void centre(Label label, double middle, double y, double most) {
        double width = Math.min(most, Math.ceil(label.prefWidth(-1)));
        label.resizeRelocate(snapPositionX(middle - width / 2), snapPositionY(y), width, LABEL);
    }
}
