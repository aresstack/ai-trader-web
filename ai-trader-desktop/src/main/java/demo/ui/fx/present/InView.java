package demo.ui.fx.present;

import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ScrollPane;

import java.util.List;

/** Scrolls the panes around something as far as it takes to see it: nobody finds a frame below the edge of a window. */
final class InView {
    /** So far down an area comes to stand that was out of sight, as a share of the height: what belongs to it stands below it. */
    private static final double DOWN = 0.25;
    /** Above an area that is higher than the pane, in pixels. */
    private static final double MARGIN = 8;

    private InView() {
    }

    /**
     * Brings an area of a node into sight. What can be seen whole already stays where it is.
     *
     * @param area in the node's own coordinates
     * @return whether something moved
     */
    static boolean bring(Node node, Bounds area) {
        boolean moved = false;
        for (Parent parent = node.getParent(); parent != null; parent = parent.getParent()) {
            // From the inside out: where the area stands in the outer pane depends on the inner one.
            if (parent instanceof ScrollPane pane && pane.getContent() != null) moved |= bring(pane, node.localToScene(area));
        }
        return moved;
    }

    private static boolean bring(ScrollPane pane, Bounds inScene) {
        Bounds whole = pane.getContent().getLayoutBounds(), seen = pane.getViewportBounds();
        Bounds wanted = pane.getContent().sceneToLocal(inScene);
        if (wanted == null || seen == null) return false;
        double y = place(wanted.getMinY() - whole.getMinY(), wanted.getHeight(), whole.getHeight(), seen.getHeight(), covered(pane),
                (pane.getVvalue() - pane.getVmin()) / (pane.getVmax() - pane.getVmin()));
        double x = place(wanted.getMinX() - whole.getMinX(), wanted.getWidth(), whole.getWidth(), seen.getWidth(), 0,
                (pane.getHvalue() - pane.getHmin()) / (pane.getHmax() - pane.getHmin()));
        if (y >= 0) pane.setVvalue(pane.getVmin() + y * (pane.getVmax() - pane.getVmin()));
        if (x >= 0) pane.setHvalue(pane.getHmin() + x * (pane.getHmax() - pane.getHmin()));
        return x >= 0 || y >= 0;
    }

    /**
     * Where a pane has to stand, along one of its sides, for something to be seen.
     *
     * @param from    where that begins in the content
     * @param covered how much of the pane's end something else lies over
     * @param now     where the pane stands, from 0 to 1
     * @return the same from 0 to 1; negative when it may stay
     */
    static double place(double from, double length, double whole, double pane, double covered, double now) {
        double hidden = whole - pane, room = pane - covered;
        if (hidden <= 0 || room <= 0) return -1;
        double start = now * hidden;
        boolean fits = length <= room;
        if (from >= start - 1 && (fits ? from + length <= start + room + 1 : from <= start + room / 2)) return -1;
        double before = fits ? Math.min(room * DOWN, room - length) : MARGIN;
        double to = Math.clamp((from - before) / hidden, 0, 1);
        return Math.abs(to - now) * hidden < 1 ? -1 : to;
    }

    /** How much of a pane's lower part something lies over that stays in sight there, such as the order button in a low window. */
    static double covered(ScrollPane pane) {
        Parent parent = pane.getParent();
        if (parent == null) return 0;
        List<Node> stacked = parent.getChildrenUnmodifiable();
        Bounds view = pane.getBoundsInParent();
        double covered = 0;
        for (Node above : stacked.subList(stacked.indexOf(pane) + 1, stacked.size())) {
            Bounds box = above.getBoundsInParent();
            if (!above.isVisible() || above.isMouseTransparent() || box.getWidth() < view.getWidth() * 0.8) continue;
            if (box.getMinY() > view.getCenterY() && box.getMinY() < view.getMaxY() && box.getMaxY() >= view.getMaxY() - 2) covered = Math.max(covered, view.getMaxY() - box.getMinY());
        }
        return covered;
    }
}
