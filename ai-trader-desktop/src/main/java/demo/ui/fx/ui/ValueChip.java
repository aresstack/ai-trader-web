package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;

import java.util.List;
import java.util.function.Supplier;

/**
 * Current state shown as a quiet, clickable value with a small chevron, e.g. "5 min" or
 * "Frankfurt". Clicking opens a compact menu to change it; no permanent combo box.
 */
public class ValueChip extends Button {
    private final ContextMenu menu = new ContextMenu();
    private Supplier<List<MenuItem>> items = List::of;
    private Side side = Side.TOP;

    public ValueChip(String tooltip) {
        getStyleClass().add("value-chip");
        setFocusTraversable(false);
        setGraphic(Icons.of(Icons.CHEVRON_DOWN, 10));
        setContentDisplay(ContentDisplay.RIGHT);
        setGraphicTextGap(3);
        setMinHeight(Ui.CONTROL_HEIGHT);
        setPrefHeight(Ui.CONTROL_HEIGHT);
        setMaxHeight(Ui.CONTROL_HEIGHT);
        setTooltip(new Tooltip(tooltip));
        setOnAction(event -> {
            menu.getItems().setAll(items.get());
            if (!menu.getItems().isEmpty()) menu.show(this, side, 0, side == Side.TOP ? -2 : 2);
        });
    }

    /** Menu entries are built on each click so they reflect the current choices. */
    public final void setItems(Supplier<List<MenuItem>> supplier) {
        items = supplier == null ? List::of : supplier;
    }

    /** What the menu would hold right now, for whoever sets the value without the mouse. */
    public final List<MenuItem> items() {
        return items.get();
    }

    /** Where the menu opens; chips in a top toolbar open downwards. */
    public final void setMenuSide(Side value) {
        side = value == null ? Side.TOP : value;
    }

    public final void setValue(String text) {
        setText(text == null || text.isBlank() ? "–" : text);
    }
}
