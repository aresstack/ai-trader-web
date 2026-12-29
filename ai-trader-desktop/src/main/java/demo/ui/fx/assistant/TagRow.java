package demo.ui.fx.assistant;

import javafx.scene.Node;
import javafx.scene.layout.Pane;

/**
 * A row of tags in the middle of the space it gets. Only whole tags are shown: one that does not fit is left
 * out, from the end, so nothing is cut or squeezed. Between the tags the row lets the mouse through, so a
 * click there still lands in the field behind it.
 */
public final class TagRow extends Pane {
    private static final double GAP = 6;

    public static TagRow create() {
        return new TagRow();
    }

    private TagRow() {
        setPickOnBounds(false);
        setMinSize(0, 0);
    }

    @Override protected double computePrefWidth(double height) {
        return 0;
    }

    @Override protected double computePrefHeight(double width) {
        double height = 0;
        for (Node tag : getChildren()) height = Math.max(height, tag.prefHeight(-1));
        return height;
    }

    @Override protected void layoutChildren() {
        double room = getWidth();
        double used = 0;
        int shown = 0;
        for (Node tag : getChildren()) {
            double width = tag.prefWidth(-1);
            if (used + (shown > 0 ? GAP : 0) + width > room) break;
            used += (shown > 0 ? GAP : 0) + width;
            shown++;
        }
        double x = Math.floor((room - used) / 2);
        for (int at = 0; at < getChildren().size(); at++) {
            Node tag = getChildren().get(at);
            tag.setVisible(at < shown);
            if (at >= shown) continue;
            double width = tag.prefWidth(-1), height = tag.prefHeight(-1);
            tag.resizeRelocate(x, Math.floor((getHeight() - height) / 2), width, height);
            x += width + GAP;
        }
    }
}
