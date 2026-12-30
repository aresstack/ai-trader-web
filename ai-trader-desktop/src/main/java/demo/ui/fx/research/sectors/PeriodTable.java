package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.sectors.Period;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree;
import javafx.geometry.HPos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.List;

/**
 * A share or a group of shares above everything it is part of, e.g. a chip maker, its industry, its sector and the market,
 * with what each did over a day, a week, a month and a quarter. So one sees whether it moves alone.
 */
final class PeriodTable extends GridPane {
    PeriodTable() {
        getStyleClass().add("period-table");
        setHgap(10);
        setVgap(3);
        ColumnConstraints names = new ColumnConstraints(40, 120, Double.MAX_VALUE);
        names.setHgrow(Priority.ALWAYS);
        getColumnConstraints().add(names);
        for (Period period : Period.values()) {
            ColumnConstraints numbers = new ColumnConstraints(Region.USE_PREF_SIZE, Region.USE_COMPUTED_SIZE, Region.USE_PREF_SIZE);
            numbers.setHalignment(HPos.RIGHT);
            getColumnConstraints().add(numbers);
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
        getChildren().clear();
        for (Period period : Period.values()) {
            Label title = new Label(Texts.title(period));
            title.getStyleClass().add("caption");
            add(title, period.ordinal() + 1, 0);
        }
        for (int i = 0; i < rows.size(); i++) {
            SectorTree.Row row = rows.get(i);
            Label name = new Label(row == main ? called : row.name());
            name.getStyleClass().add(row == main ? "period-main" : "period-name");
            name.setMinWidth(0);
            name.setTooltip(new Tooltip(row.name()));
            add(name, 0, i + 1);
            for (Period period : Period.values()) {
                Label value = new Label(Texts.percent(row.change(period), 1));
                Texts.colour(value, row.change(period));
                add(value, period.ordinal() + 1, i + 1);
            }
        }
    }
}
