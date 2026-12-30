package demo.ui.fx.world;

import javafx.scene.control.ListCell;
import javafx.scene.layout.Pane;

/**
 * A line of a list that is as high as its content needs at the list's width. By itself a cell of the program has the
 * height of one line of text, and a list with wrapped texts would scroll sideways.
 */
abstract class WrappingCell<T> extends ListCell<T> {
    private final Pane content;

    WrappingCell(Pane content) {
        this.content = content;
        setText(null);
        // The list's width decides, never the longest text.
        setPrefWidth(0);
    }

    final Pane content() {
        return content;
    }

    /** Puts the item's texts into the content; called for every line shown and whenever its item changed. */
    abstract void fill(T item);

    @Override protected final void updateItem(T item, boolean empty) {
        super.updateItem(item, empty);
        if (empty || item == null) {
            setGraphic(null);
            return;
        }
        fill(item);
        if (getGraphic() != content) setGraphic(content);
        requestLayout();
    }

    @Override protected double computePrefHeight(double width) {
        if (getGraphic() != content) return super.computePrefHeight(width);
        double room = width < 0 ? getWidth() : width;
        double inside = Math.max(0, room - snappedLeftInset() - snappedRightInset());
        return snappedTopInset() + Math.ceil(content.prefHeight(inside)) + snappedBottomInset();
    }
}
