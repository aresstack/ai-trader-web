package demo.ui.fx.watchlist;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.MouseEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The rows a list or a table has on screen, and where. Both views draw their rows with the same control, so both are asked the same way. */
final class WatchFlow {
    /** Rounding on screens that are enlarged. */
    private static final double ROUNDING = 1;

    /** One row and its edges, in the coordinates of whoever has asked. */
    record Spot(WatchRow row, double top, double bottom) {
        boolean holds(double y) {
            return y >= top && y < bottom;
        }
    }

    private final Parent view;
    private VirtualFlow<?> flow;

    /** @param view the list or table */
    WatchFlow(Parent view) {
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
        if (flow == null || flow.getScene() == null) flow = view.lookup(".virtual-flow") instanceof VirtualFlow<?> found ? found : null;
        return flow;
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

    /** What a row is drawn with, as long as it is on screen. */
    Optional<Node> cell(WatchRow row) {
        VirtualFlow<?> flow = flow();
        IndexedCell<?> first = flow == null ? null : flow.getFirstVisibleCell(), last = flow == null ? null : flow.getLastVisibleCell();
        if (first == null || last == null) return Optional.empty();
        for (int i = first.getIndex(); i <= last.getIndex(); i++) {
            IndexedCell<?> cell = flow.getVisibleCell(i);
            if (cell != null && !cell.isEmpty() && cell.getItem() == row) return Optional.of(cell);
        }
        return Optional.empty();
    }

    /** Where the room for the rows begins, below the titles of the columns, and where it ends; also as long as there are none. */
    double top(Node asking) {
        Node titles = view.lookup(".column-header-background");
        return titles == null ? y(view, 0, asking) : y(titles, titles.getLayoutBounds().getHeight(), asking);
    }

    double bottom(Node asking) {
        return y(view, view.getLayoutBounds().getHeight(), asking);
    }

    /** Where the last row ends, at the lower edge of the room at most; without rows where the room begins. */
    double end(Node asking) {
        VirtualFlow<?> flow = flow();
        IndexedCell<?> last = flow == null || !flow.isVisible() ? null : flow.getLastVisibleCell();
        return last == null || last.isEmpty() ? top(asking) : Math.min(bottom(asking), y(last, last.getHeight(), asking));
    }

    /**
     * Bring a row into view when it is not there in full, together with its neighbours, so that it does not stick to an edge. The
     * rows only know their places once they are laid out, so that is done first: what has just joined the list is found as well.
     */
    void reveal(int index) {
        view.layout();
        VirtualFlow<?> flow = flow();
        if (flow == null || whole(flow, index)) return;
        for (int each : new int[]{index - 1, index + 1, index}) {
            if (each < 0 || each >= flow.getCellCount()) continue;
            flow.scrollTo(each);
            view.layout();
        }
    }

    private boolean whole(VirtualFlow<?> flow, int index) {
        IndexedCell<?> cell = flow.getVisibleCell(index);
        return cell != null && !cell.isEmpty() && y(cell, 0, view) >= y(flow, 0, view) - ROUNDING && y(cell, cell.getHeight(), view) <= y(flow, flow.getHeight(), view) + ROUNDING;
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
