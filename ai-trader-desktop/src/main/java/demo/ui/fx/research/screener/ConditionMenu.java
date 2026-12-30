package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorPlacement;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.research.screener.Condition;
import com.aresstack.aitrader.analysis.research.screener.Condition.Comparison;
import com.aresstack.aitrader.analysis.research.screener.ConditionText;
import com.aresstack.aitrader.analysis.research.screener.Measure;
import com.aresstack.aitrader.analysis.research.screener.Operand;
import com.aresstack.aitrader.analysis.research.screener.UsualConditions;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/** What a condition can be about, as menus. Every entry starts with a usual value, so it finds something at once. */
final class ConditionMenu {
    private ConditionMenu() {
    }

    /** Numbers, indicators, patterns and sectors. */
    static List<MenuItem> conditions(Consumer<Condition> chosen) {
        List<MenuItem> items = new ArrayList<>(comparisons(chosen));
        items.add(new SeparatorMenuItem());
        items.add(item("Muster", "Ein Chart- oder Kerzenmuster wurde erkannt, zum Beispiel ein Doppelboden.", () -> chosen.accept(UsualConditions.pattern())));
        Menu sectors = new Menu("Branche");
        Arrays.stream(Sector.values()).sorted(Comparator.comparing(Sector::label))
                .forEach(sector -> sectors.getItems().add(item(sector.label(), "", () -> chosen.accept(UsualConditions.of(sector)))));
        items.add(sectors);
        return items;
    }

    /** What stands on the left side of a comparison. */
    static List<MenuItem> comparisons(Consumer<Condition> chosen) {
        List<MenuItem> items = new ArrayList<>();
        for (Measure.Group group : Measure.Group.values()) {
            Menu menu = new Menu(group.label());
            for (Measure measure : Measure.of(group)) {
                menu.getItems().add(item(measure.label(), measure.help(), () -> chosen.accept(UsualConditions.of(measure))));
            }
            items.add(menu);
        }
        Menu lines = new Menu("Linien am Kurs"), indicators = new Menu("Indikatoren");
        UsualConditions.indicators(IndicatorPlacement.OVERLAY).forEach(type -> lines.getItems().add(indicator(type, chosen)));
        UsualConditions.indicators(IndicatorPlacement.PANE).forEach(type -> indicators.getItems().add(indicator(type, chosen)));
        items.add(lines);
        items.add(indicators);
        return items;
    }

    private static MenuItem indicator(IndicatorType type, Consumer<Condition> chosen) {
        return item(label(type), type.label(), () -> chosen.accept(UsualConditions.of(type)));
    }

    /** The name in the menu: the short one people know, and what it stands for. */
    private static String label(IndicatorType type) {
        if (type == IndicatorType.SMA) return "Tage-Linie (Gleitender Durchschnitt)";
        String name = ConditionText.name(type);
        if (!name.equals(type.shortName())) return name;
        return type.label().startsWith(name) || type.label().contains("(") ? type.label() : name + " (" + type.label() + ")";
    }

    /** What the left side can be compared with besides a number: lines on the same scale. */
    static List<MenuItem> others(Comparison one, String number, Consumer<Operand> chosen) {
        List<MenuItem> items = new ArrayList<>();
        items.add(item(number, "Mit einem festen Wert vergleichen.", () -> chosen.accept(null)));
        if (onPriceScale(one.left())) {
            items.add(new SeparatorMenuItem());
            for (IndicatorType type : UsualConditions.indicators(IndicatorPlacement.OVERLAY)) {
                IndicatorSpec spec = IndicatorSpec.of(type);
                IndicatorSpec usual = type == IndicatorType.SMA ? spec.with("period", 200) : spec;
                List<UsualConditions.Line> lines = UsualConditions.lines(type);
                if (lines.size() < 2 || type == IndicatorType.SUPERTREND) {
                    items.add(item(label(type), type.label(), () -> chosen.accept(Operand.of(usual))));
                    continue;
                }
                Menu menu = new Menu(label(type));
                lines.forEach(line -> menu.getItems().add(item(line.label(), "", () -> chosen.accept(new Operand.OfIndicator(usual, line.key())))));
                items.add(menu);
            }
        } else if (one.left() instanceof Operand.OfIndicator indicator) {
            items.add(new SeparatorMenuItem());
            for (UsualConditions.Line line : UsualConditions.lines(indicator.spec().type())) {
                if (line.key().equals(lineOf(indicator))) continue;
                items.add(item(name(line), "", () -> chosen.accept(new Operand.OfIndicator(indicator.spec(), line.key()))));
            }
        }
        return items;
    }

    static String name(UsualConditions.Line line) {
        return line.key().equals("signal") ? "Signallinie" : line.label();
    }

    /** Whether there is anything but a number to compare the left side with. */
    static boolean comparable(Operand left) {
        return onPriceScale(left) || left instanceof Operand.OfIndicator indicator && UsualConditions.lines(indicator.spec().type()).size() > 1;
    }

    static boolean onPriceScale(Operand operand) {
        return operand instanceof Operand.OfMeasure one && one.measure() == Measure.PRICE
                || operand instanceof Operand.OfIndicator indicator && indicator.spec().type().placement() == IndicatorPlacement.OVERLAY;
    }

    /** The key of the line an operand means. */
    static String lineOf(Operand.OfIndicator indicator) {
        return indicator.line().isEmpty() ? UsualConditions.lines(indicator.spec().type()).getFirst().key() : indicator.line();
    }

    /** An entry that explains itself when the pointer rests on it. */
    static MenuItem item(String text, String help, Runnable run) {
        MenuItem item;
        if (help == null || help.isBlank() || help.equals(text)) {
            item = new MenuItem(text);
        } else {
            Label label = new Label(text);
            Tooltip tip = new Tooltip(help);
            tip.setWrapText(true);
            tip.setMaxWidth(340);
            label.setTooltip(tip);
            item = new CustomMenuItem(label);
            // Whoever reads the menu without seeing it finds the entry by its text.
            item.setText(text);
        }
        item.setOnAction(event -> run.run());
        return item;
    }
}
