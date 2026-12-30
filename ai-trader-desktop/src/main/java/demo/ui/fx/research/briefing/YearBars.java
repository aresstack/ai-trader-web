package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BusinessTrend;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * One value per year as small columns on a common ground line, the newest one in full colour. A loss hangs
 * below the line. The numbers stand in the tooltip of each column.
 */
public final class YearBars extends Region {
    private static final double WIDEST = 16, GAP = 4, HEIGHT = 26;

    private final Region ground = new Region();
    private final List<Region> bars = new ArrayList<>();
    private List<Double> values = List.of();

    public YearBars() {
        getStyleClass().add("year-bars");
        ground.getStyleClass().add("ground");
        setMinSize(40, HEIGHT);
        setPrefSize(96, HEIGHT);
        setMaxHeight(HEIGHT);
    }

    void show(BusinessTrend.Row row) {
        show(row.bars().stream().map(bar -> bar.value().doubleValue()).toList(), row.bars().stream().map(bar -> bar.year() + ": " + row.text(bar.value())).toList());
    }

    /**
     * @param next     one value per year, the oldest first
     * @param tooltips what each of them is, e.g. "2025: 6,2 Mrd. €"
     */
    public void show(List<Double> next, List<String> tooltips) {
        bars.clear();
        for (int i = 0; i < next.size(); i++) {
            Region column = new Region();
            column.getStyleClass().add("bar");
            if (i == next.size() - 1) column.getStyleClass().add("newest");
            if (next.get(i) < 0) column.getStyleClass().add("below");
            Tooltip.install(column, new Tooltip(tooltips.get(i)));
            bars.add(column);
        }
        values = List.copyOf(next);
        getChildren().setAll(bars);
        getChildren().add(ground);
        requestLayout();
    }

    @Override protected void layoutChildren() {
        if (values.isEmpty()) return;
        double width = getWidth(), height = getHeight();
        double highest = Math.max(0, values.stream().mapToDouble(Double::doubleValue).max().orElse(0));
        double lowest = Math.min(0, values.stream().mapToDouble(Double::doubleValue).min().orElse(0));
        double span = highest - lowest;
        if (span <= 0) span = 1;
        double zero = Math.round(height * highest / span);
        double slot = Math.min(WIDEST + GAP, (width + GAP) / values.size());
        for (int i = 0; i < values.size(); i++) {
            double length = Math.max(2, Math.abs(values.get(i)) / span * height);
            double y = values.get(i) < 0 ? zero : zero - length;
            bars.get(i).resizeRelocate(snapPositionX(i * slot), snapPositionY(y), Math.max(2, snapSizeX(slot - GAP)), snapSizeY(length));
        }
        ground.setVisible(lowest < 0);
        ground.resizeRelocate(0, zero, slot * values.size() - GAP, 1);
    }
}
