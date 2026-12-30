package demo.ui.fx.ui;

import javafx.scene.control.Control;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;

import java.util.function.Supplier;

/**
 * What the cells of a table say when the mouse rests on them. A tooltip is a window of its own with a scene and its styles,
 * and one for every cell takes longer to make than all the rest of the table. Here all cells share a single one, which is
 * made when the mouse gets to the first cell that has something to say:
 *
 * <pre>{@code
 * private final CellTip tips = new CellTip();
 * // in the constructor of the cell; asked each time the mouse comes
 * tips.on(this, () -> getItem() == null ? "" : getItem().reason());
 * }</pre>
 */
public final class CellTip {
    private static final double WIDEST = 380;

    private Tooltip tip;

    /** @param text what to say about the cell as it is now; null or empty for nothing */
    public void on(Control cell, Supplier<String> text) {
        cell.addEventHandler(MouseEvent.MOUSE_ENTERED, event -> {
            String told = text.get();
            if (told != null && !told.isBlank()) {
                Tooltip shared = tip();
                shared.setText(Ui.unitsKept(told));
                if (cell.getTooltip() != shared) cell.setTooltip(shared);
            } else if (tip != null && cell.getTooltip() == tip) {
                cell.setTooltip(null);
            }
        });
    }

    private Tooltip tip() {
        if (tip == null) {
            tip = new Tooltip();
            tip.setWrapText(true);
            tip.setMaxWidth(WIDEST);
        }
        return tip;
    }
}
