package demo.ui.fx.window;

import com.aresstack.aitrader.application.workspace.SnapLayout;
import com.aresstack.aitrader.application.workspace.SnapZone;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;

import java.util.ArrayList;
import java.util.List;

/**
 * The zones of a snap layout drawn over the central area while a window is dragged and the
 * second mouse button has switched them on: dashed boxes, the one under the pointer filled. Mouse
 * transparent, so the drag underneath continues. Every box gets its size from the area alone;
 * nothing here is sized by the layout pass, so highlighting and pointer moves never change the
 * geometry and the grid only follows a real change of the area.
 */
public final class SnapOverlay extends Pane {
    private final List<StackPane> boxes = new ArrayList<>();
    private SnapLayout layout = SnapLayout.defaultLayout();
    private double gap;
    private int highlighted = -1;

    public SnapOverlay() {
        getStyleClass().add("snap-overlay");
        setMouseTransparent(true);
        setVisible(false);
        setManaged(false);
        widthProperty().addListener((observable, oldValue, value) -> place());
        heightProperty().addListener((observable, oldValue, value) -> place());
    }

    public SnapLayout snapLayout() {
        return layout;
    }

    /** Show the given layout; boxes are rebuilt so a different zone count is fine. */
    public void show(SnapLayout value) {
        show(value, gap);
    }

    /** Show the given layout with the gap the snapped windows will keep; the boxes show the same gap. */
    public void show(SnapLayout value, double gapPixels) {
        layout = value == null ? SnapLayout.defaultLayout() : value;
        gap = Math.max(0, gapPixels);
        getChildren().clear();
        boxes.clear();
        int index = 1;
        for (SnapZone zone : layout.zones()) {
            Rectangle box = new Rectangle();
            box.getStyleClass().add("snap-zone");
            Label number = new Label(String.valueOf(index++));
            number.getStyleClass().add("snap-zone-label");
            box.setStrokeType(javafx.scene.shape.StrokeType.INSIDE);
            StackPane cell = new StackPane(box, number);
            cell.setMouseTransparent(true);
            // Unmanaged: a managed child would be re-sized to its preferred size on every layout pass, and
            // that preferred size was the box plus its stroke, so the grid grew with every pulse.
            cell.setManaged(false);
            boxes.add(cell);
            getChildren().add(cell);
        }
        highlighted = -1;
        place();
        setVisible(true);
        toFront();
    }

    public void hide() {
        setVisible(false);
        highlighted = -1;
    }

    /** Highlight the zone under a point in this overlay's coordinates; returns its index or -1. */
    public int highlightAt(double x, double y) {
        if (getWidth() <= 0 || getHeight() <= 0) return -1;
        int index = layout.zoneAt(x / getWidth(), y / getHeight()).map(layout::indexOf).orElse(-1);
        highlight(index);
        return index;
    }

    public int highlighted() {
        return highlighted;
    }

    private void highlight(int index) {
        highlighted = index;
        for (int i = 0; i < boxes.size(); i++) {
            boolean on = i == index;
            if (on && !boxes.get(i).getStyleClass().contains("active")) boxes.get(i).getStyleClass().add("active");
            if (!on) boxes.get(i).getStyleClass().remove("active");
        }
    }

    private void place() {
        for (int i = 0; i < boxes.size() && i < layout.zones().size(); i++) {
            var bounds = layout.zones().get(i).bounds(getWidth(), getHeight(), gap);
            StackPane cell = boxes.get(i);
            Rectangle box = (Rectangle) cell.getChildren().get(0);
            box.setWidth(bounds.width());
            box.setHeight(bounds.height());
            cell.resizeRelocate(bounds.x(), bounds.y(), bounds.width(), bounds.height());
        }
    }
}
