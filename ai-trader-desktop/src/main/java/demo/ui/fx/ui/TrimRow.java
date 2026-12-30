package demo.ui.fx.ui;

import javafx.scene.Node;
import javafx.scene.layout.HBox;

/**
 * A row of equal items, e.g. pills, that shows as many of them as fit: the last ones leave whole
 * when the row gets narrower and come back when it widens. No item is ever squeezed or cut.
 */
public class TrimRow extends HBox {
    public TrimRow(double spacing) {
        super(spacing);
        setMinWidth(0);
    }

    /** The width all items need, also those that are out at the moment. */
    @Override protected double computePrefWidth(double height) {
        double width = snappedLeftInset() + snappedRightInset();
        int count = 0;
        for (Node child : getChildren()) {
            width += snapSizeX(child.prefWidth(-1));
            count++;
        }
        return width + Math.max(0, count - 1) * getSpacing();
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected void layoutChildren() {
        double used = snappedLeftInset() + snappedRightInset();
        boolean full = false;
        boolean first = true;
        for (Node child : getChildren()) {
            double width = snapSizeX(child.prefWidth(-1)) + (first ? 0 : getSpacing());
            boolean show = !full && used + width <= getWidth() + 0.5;
            if (show) {
                used += width;
                first = false;
            } else {
                full = true;
            }
            if (child.isManaged() != show) {
                child.setManaged(show);
                child.setVisible(show);
            }
        }
        super.layoutChildren();
    }
}
