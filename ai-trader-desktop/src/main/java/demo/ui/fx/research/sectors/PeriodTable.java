package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.sectors.Period;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree;
import demo.ui.fx.research.screener.Change;
import javafx.geometry.HPos;
import javafx.geometry.VPos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Pane;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * A share or a group of shares above everything it is part of, e.g. a chip maker, its industry, its sector and the market,
 * with what each did over a day, a week, a month and a quarter. So one sees whether it moves alone. Where the names need
 * the room a period gives way, not the name.
 */
final class PeriodTable extends Pane {
    private static final double GAP = 10, LINE = 3;
    /** The week leaves first: the day and the month say more about a sector. */
    private static final List<Period> LEAVING = List.of(Period.WEEK, Period.QUARTER);

    private record Line(Label name, Map<Period, Label> values) {
    }

    private final Map<Period, Label> titles = new EnumMap<>(Period.class);
    private List<Line> lines = List.of();

    PeriodTable() {
        getStyleClass().add("period-table");
        for (Period period : Period.values()) {
            Label title = new Label(Texts.title(period));
            title.getStyleClass().add("caption");
            titles.put(period, title);
        }
        setMinWidth(0);
    }

    /**
     * @param rows from the smallest to the largest: a share, its industry, its sector, the market
     * @param main the one of them it is about
     */
    void show(List<SectorTree.Row> rows, SectorTree.Row main) {
        show(rows, main, main.name());
    }

    /** @param called what to call the main one here, e.g. because its name already stands above */
    void show(List<SectorTree.Row> rows, SectorTree.Row main, String called) {
        List<Line> next = new ArrayList<>();
        for (SectorTree.Row row : rows) {
            Label name = new Label(row == main ? called : row.name());
            name.getStyleClass().add(row == main ? "period-main" : "period-name");
            name.setTooltip(new Tooltip(row.name()));
            Map<Period, Label> values = new EnumMap<>(Period.class);
            for (Period period : Period.values()) {
                Label value = new Label(Change.percent(row.change(period), 1));
                Change.colour(value, row.change(period), 2);
                values.put(period, value);
            }
            next.add(new Line(name, values));
        }
        lines = next;
        getChildren().setAll(titles.values());
        for (Line line : lines) {
            getChildren().add(line.name());
            getChildren().addAll(line.values().values());
        }
    }

    /** The periods there is room for at the moment. */
    List<Period> periods() {
        return titles.entrySet().stream().filter(title -> title.getValue().isVisible()).map(Map.Entry::getKey).toList();
    }

    private double names() {
        return lines.stream().mapToDouble(line -> line.name().prefWidth(-1)).max().orElse(0);
    }

    private double numbers(Period period) {
        return snapSizeX(Math.max(titles.get(period).prefWidth(-1), lines.stream().mapToDouble(line -> line.values().get(period).prefWidth(-1)).max().orElse(0)));
    }

    private double numbers(List<Period> periods) {
        return periods.stream().mapToDouble(period -> GAP + numbers(period)).sum();
    }

    private double line() {
        double title = titles.get(Period.DAY).prefHeight(-1);
        return snapSizeY(lines.stream().mapToDouble(line -> line.name().prefHeight(-1)).reduce(title, Math::max));
    }

    @Override protected double computePrefWidth(double height) {
        return snapSizeX(names()) + numbers(List.of(Period.values()));
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefHeight(double width) {
        return (lines.size() + 1) * line() + lines.size() * LINE;
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), names = names(), height = line();
        List<Period> shown = new ArrayList<>(List.of(Period.values()));
        for (Period leaving : LEAVING) if (names + numbers(shown) > width) shown.remove(leaving);
        Map<Period, Double> ends = new EnumMap<>(Period.class);
        double end = width;
        for (Period period : shown.reversed()) {
            ends.put(period, end);
            end -= numbers(period) + GAP;
        }
        for (Period period : Period.values()) place(titles.get(period), ends.get(period), 0, height);
        for (int i = 0; i < lines.size(); i++) {
            double top = (i + 1) * (height + LINE);
            layoutInArea(lines.get(i).name(), 0, top, Math.max(0, end), height, 0, null, true, true, HPos.LEFT, VPos.CENTER);
            for (Period period : Period.values()) place(lines.get(i).values().get(period), ends.get(period), top, height);
        }
    }

    /** @param end where the number ends; null when its column has no room */
    private void place(Label label, Double end, double top, double height) {
        label.setVisible(end != null);
        if (end == null) return;
        double width = snapSizeX(label.prefWidth(-1));
        layoutInArea(label, end - width, top, width, height, 0, HPos.RIGHT, VPos.CENTER);
    }
}
