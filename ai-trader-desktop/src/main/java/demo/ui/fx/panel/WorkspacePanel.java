package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;

/** Content hosted in a panel frame; reacts to its group's selection and to its settings. */
public interface WorkspacePanel extends AutoCloseable {
    Node node();

    ObservableValue<String> title();

    default List<MenuItem> options() {
        return List.of();
    }

    /** Controls placed into the frame header, e.g. compact filters. */
    default List<Node> headerControls() {
        return List.of();
    }

    default void refresh() {
    }

    /**
     * Whether the panel is meaningless without an instrument and shows the empty state with the
     * instrument search until it has one; news still list general headlines without one.
     */
    default boolean needsInstrument() {
        return true;
    }

    /**
     * Whether the panel shows what it showed last for an instrument it is still waiting for, e.g.
     * a chart restored before the login; the frame then leaves it visible instead of the empty state.
     */
    default boolean showsLastState() {
        return false;
    }

    /** Apply settings and docking from the workspace state. */
    void apply(PanelState state);

    /** Follow the group's selection; {@code null} clears the panel. */
    void selectionChanged(Selection selection);

    @Override void close();
}
