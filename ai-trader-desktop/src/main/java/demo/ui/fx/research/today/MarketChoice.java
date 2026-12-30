package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayCard;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;

import java.util.ArrayList;
import java.util.List;

/** The entries of a menu in which the user ticks what a card shows. The menu stays open while they do. */
final class MarketChoice {
    private MarketChoice() {
    }

    /** Freshly made each time a menu opens. */
    static List<MenuItem> items(TodayCard.Selectable card) {
        List<MenuItem> items = new ArrayList<>();
        for (TodayCard.Selectable.Option option : card.options()) {
            CheckBox box = new CheckBox(option.name());
            box.setSelected(option.shown());
            box.setFocusTraversable(false);
            box.setMaxWidth(Double.MAX_VALUE);
            box.setMinWidth(170);
            if (!option.missing().isEmpty()) {
                box.getStyleClass().add("missing");
                box.setTooltip(new Tooltip(option.missing()));
            }
            box.setOnAction(event -> {
                List<String> keys = shown(card);
                if (!box.isSelected() && keys.size() <= 1) {
                    // An empty card would look like a fault; the last one stays.
                    box.setSelected(true);
                    return;
                }
                if (box.isSelected()) keys.add(option.key());
                else keys.remove(option.key());
                card.choose(keys);
            });
            CustomMenuItem item = new CustomMenuItem(box, false);
            item.setText(option.name());
            items.add(item);
        }
        items.add(new SeparatorMenuItem());
        MenuItem standard = new MenuItem("Zurücksetzen");
        standard.setOnAction(event -> card.choose(List.of()));
        items.add(standard);
        return items;
    }

    /** What the card shows now, in its order. */
    static List<String> shown(TodayCard.Selectable card) {
        return new ArrayList<>(card.options().stream().filter(TodayCard.Selectable.Option::shown).map(TodayCard.Selectable.Option::key).toList());
    }

    /** Puts one in front of another, or at the end when {@code before} is null. */
    static void move(TodayCard.Selectable card, String key, String before) {
        List<String> keys = shown(card);
        if (!keys.remove(key)) return;
        int at = before == null ? -1 : keys.indexOf(before);
        keys.add(at < 0 ? keys.size() : at, key);
        card.choose(keys);
    }
}
