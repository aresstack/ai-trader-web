package demo.ui.fx.watchlist;

import javafx.scene.Node;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.MouseEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The rows a list or a table has on screen, and where. Both views draw their rows with the same control, so both are asked the same way. */
final class WatchFlow {
    /** One row and its edges, in the coordinates of whoever has asked. */
    record Spot(WatchRow row, double top, double bottom) {
        boolean holds(double y) {
            return y >= top && y < bottom;
        }
    }

    private final Node view;

    /** @param view the list or table */
    WatchFlow(Node view) {
        this.view = view;
    }

    /** The row under the mouse when its button went down. */
    static Optional<WatchRow> pressed(MouseEvent event) {
        for (Node at = event.getTarget() instanceof Node node ? node : null; at != null; at = at.getParent()) {
            if (at instanceof IndexedCell<?> cell && cell.getItem() instanceof WatchRow row) return Optional.of(row);
        }
        return Optional.empty();
    }

    private VirtualFlow<?> flow() {
        return view.lookup(".virtual-flow") instanceof VirtualFlow<?> flow ? flow : null;
    }

    /** From top to bottom, the first and the last one maybe only in part; empty before the first picture. */
    List<Spot> rows(Node asking) {
        VirtualFlow<?> flow = flow();
        IndexedCell<?> first = flow == null ? null : flow.getFirstVisibleCell(), last = flow == null ? null : flow.getLastVisibleCell();
        if (first == null || last == null) return List.of();
        List<Spot> rows = new ArrayList<>();
        for (int i = first.getIndex(); i <= last.getIndex(); i++) {
            IndexedCell<?> cell = flow.getVisibleCell(i);
            if (cell == null || cell.isEmpty() || !(cell.getItem() instanceof WatchRow row)) continue;
            rows.add(new Spot(row, y(cell, 0, asking), y(cell, cell.getHeight(), asking)));
        }
        return rows;
    }

    /** Where the room for the rows begins, below the titles of the columns, and where it ends. */
    double top(Node asking) {
        VirtualFlow<?> flow = flow();
        return flow == null ? 0 : y(flow, 0, asking);
    }

    double bottom(Node asking) {
        VirtualFlow<?> flow = flow();
        return flow == null ? 0 : y(flow, flow.getHeight(), asking);
    }

    /** @return whether the rows have moved at all */
    boolean scroll(double pixels) {
        VirtualFlow<?> flow = flow();
        return flow != null && Math.abs(flow.scrollPixels(pixels)) > 0;
    }

    private static double y(Node node, double y, Node asking) {
        return asking.sceneToLocal(node.localToScene(0, y)).getY();
    }
}
