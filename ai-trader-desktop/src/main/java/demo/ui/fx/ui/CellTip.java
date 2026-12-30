package demo.ui.fx.ui;

import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Labeled;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.stage.WindowEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * What the rows and cells of a table say when the mouse rests on them. A tooltip is a window of its own with a scene and its
 * styles, and one for every cell takes longer to make than all the rest of the table. Here all of them share a single one,
 * which is made when the mouse gets to the first that has something to say:
 *
 * <pre>{@code
 * private final CellTip tips = new CellTip();
 * // in the constructor of the cell or the row; asked each time the mouse comes
 * tips.on(this, () -> getItem() == null ? "" : getItem().reason());
 * }</pre>
 *
 * <p>A row, a cell in it and a button in that cell may each say something: whatever lies furthest inside speaks. What a cell
 * shows with an ellipsis is told whole as well.
 */
public final class CellTip {
    private static final double WIDEST = 420;

    /** For what the mouse is on, by how many others that say something lie around it. */
    private final List<Shared> made = new ArrayList<>(1);

    /** @param text what to say about the row, the cell or the button in it as it is now; null or empty for nothing */
    public void on(Control cell, Supplier<String> text) {
        cell.addEventHandler(MouseEvent.MOUSE_ENTERED, event -> {
            Supplier<String> words = () -> whole(cell, text.get());
            if (blank(words.get())) {
                if (!(cell.getTooltip() instanceof Shared)) return;
                cell.setTooltip(null);
                if (cell instanceof IndexedCell<?> bare) TableColumns.tip(bare);
                return;
            }
            Shared tip = within(cell);
            tip.say(words);
            if (cell.getTooltip() != tip) cell.setTooltip(tip);
        });
    }

    private Shared within(Control cell) {
        int around = 0;
        for (Node outer = cell.getParent(); outer != null; outer = outer.getParent()) {
            if (outer instanceof Control control && control.getTooltip() instanceof Shared tip && made.contains(tip)) around++;
        }
        while (made.size() <= around) made.add(new Shared());
        return made.get(around);
    }

    private static String whole(Control cell, String told) {
        if (blank(told) || !(cell instanceof Labeled label) || !TableColumns.cut(label) || told.contains(label.getText())) return told;
        return label.getText() + "\n" + told;
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }

    private static final class Shared extends Tooltip {
        private Supplier<String> words = () -> "";

        Shared() {
            setWrapText(true);
            setMaxWidth(WIDEST);
            // The row may have become that of something else while the mouse rested on it.
            addEventHandler(WindowEvent.WINDOW_SHOWING, event -> say(words));
        }

        void say(Supplier<String> now) {
            words = now;
            String told = now.get();
            if (!blank(told)) setText(Ui.unitsKept(told));
        }
    }
}
