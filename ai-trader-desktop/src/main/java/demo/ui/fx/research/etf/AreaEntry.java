package demo.ui.fx.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfArea;
import demo.ui.fx.research.screener.Change;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * A line among the areas somebody can choose from: an area, or the heading above those of one kind.
 *
 * @param area null for a heading
 */
record AreaEntry(EtfArea.Kind kind, EtfArea area) {
    static List<AreaEntry> of(List<EtfArea> areas) {
        List<AreaEntry> entries = new ArrayList<>();
        for (EtfArea.Kind kind : EtfArea.Kind.values()) {
            List<EtfArea> inside = areas.stream().filter(area -> area.kind() == kind).toList();
            if (inside.isEmpty()) continue;
            entries.add(new AreaEntry(kind, null));
            inside.forEach(area -> entries.add(new AreaEntry(kind, area)));
        }
        return entries;
    }

    String label() {
        return area == null ? kind.label() : area.label();
    }

    /**
     * What the largest fund of an area did in a year.
     *
     * @param fund its name
     */
    record Year(double change, String fund) {
    }

    /** An area by its name with what it did in a year, so that the strong and the weak ones are seen at a glance. */
    static final class Cell extends ListCell<AreaEntry> {
        private final Function<EtfArea, Year> years;
        private final Label name = new Label(), year = new Label();
        private final HBox line = new HBox(6, name, year);
        private final Tooltip tip = new Tooltip();

        /** @param years null while nothing is known about an area */
        Cell(Function<EtfArea, Year> years) {
            this.years = years;
            name.setMinWidth(0);
            name.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(name, Priority.ALWAYS);
            year.setMinWidth(Region.USE_PREF_SIZE);
            line.setAlignment(Pos.CENTER_LEFT);
            tip.setWrapText(true);
            tip.setMaxWidth(340);
            getStyleClass().add("area-cell");
            // The name gives way, never the list.
            setPrefWidth(0);
        }

        @Override protected void updateItem(AreaEntry entry, boolean none) {
            super.updateItem(entry, none);
            getStyleClass().remove("area-heading");
            boolean heading = !none && entry != null && entry.area() == null;
            setDisable(heading);
            setText(null);
            if (none || entry == null) {
                setGraphic(null);
                setTooltip(null);
                return;
            }
            if (heading) getStyleClass().add("area-heading");
            name.setText(entry.label());
            Year known = heading ? null : years.apply(entry.area());
            double change = known == null ? Double.NaN : known.change();
            year.setText(Double.isNaN(change) ? "" : Change.percent(change, 0));
            Change.colour(year, change, 0);
            if (!heading) tip.setText(entry.area().meaning() + (Double.isNaN(change) ? "" : "\n" + Change.percent(change, 1) + " in einem Jahr (" + known.fund() + ")"));
            setTooltip(heading ? null : tip);
            setGraphic(line);
        }
    }
}
