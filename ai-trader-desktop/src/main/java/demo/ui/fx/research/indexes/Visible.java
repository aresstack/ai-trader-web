package demo.ui.fx.research.indexes;

import javafx.scene.control.TableView;
import javafx.scene.control.skin.VirtualFlow;

import java.util.List;

/** The part of a table somebody can see. */
final class Visible {
    private Visible() {
    }

    /** The rows on screen, those half in view included; none before the table was drawn. */
    static <T> List<T> items(TableView<T> table) {
        if (table.getScene() == null || !(table.lookup(".virtual-flow") instanceof VirtualFlow<?> flow)
                || flow.getFirstVisibleCell() == null || flow.getLastVisibleCell() == null) return List.of();
        int first = Math.max(0, flow.getFirstVisibleCell().getIndex()), last = Math.min(table.getItems().size() - 1, flow.getLastVisibleCell().getIndex());
        return last < first ? List.of() : List.copyOf(table.getItems().subList(first, last + 1));
    }
}
