package demo.ui.fx.ui;

import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;

import java.util.ArrayList;
import java.util.List;

/** Keeps the dividers of a menu in order whose entries come from several places. */
public final class MenuDividers {
    private MenuDividers() {
    }

    /** The entries without a divider at the start, at the end or next to another one. */
    public static List<MenuItem> tidy(List<MenuItem> items) {
        List<MenuItem> kept = new ArrayList<>();
        MenuItem waiting = null;
        for (MenuItem item : items) {
            if (item instanceof SeparatorMenuItem) {
                waiting = item;
                continue;
            }
            if (waiting != null && !kept.isEmpty()) kept.add(waiting);
            waiting = null;
            kept.add(item);
        }
        return kept;
    }
}
