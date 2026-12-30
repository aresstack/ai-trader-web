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

    /** The window's whole title as one text, for its bar, the task bar and a window of its own. */
    ObservableValue<String> title();

    /**
     * What stands before the window's name in its title bar, in the centre and in a side window alike; null for a
     * bar that shows {@link #title()} as it is. Every window that shows an instrument has the chain and the
     * instrument's code there; {@link InstrumentPanelFrame} brings them.
     */
    default Node titleLead() {
        return null;
    }

    /**
     * What opens below the window's name in its title bar while the mouse rests there: for what one wants to know now
     * and then and need not see all the time. Asked each time it opens; null for nothing. An advisor reaches the same
     * by other ways, so it holds nothing that cannot be found elsewhere in the window or in its tools.
     */
    default Node titleCard() {
        return null;
    }

    default List<MenuItem> options() {
        return List.of();
    }

    /**
     * The panel's own controls in the title bar, e.g. a compact choice. In a narrow window the last ones leave the
     * bar first; a button, a switch or a choice then stands in the window's menu by itself. One that
     * {@link #options()} offers as well is marked with {@link demo.ui.fx.ui.PanelHeader#alsoInMenu}.
     */
    default List<Node> headerControls() {
        return List.of();
    }

    /**
     * A node for the middle of the window's title bar, or null. It may be higher than the bar and then hangs out
     * below it; the panel keeps that strip at the top of its content free. A panel with such a node names its
     * window through {@link #title()} in a side window too, and its {@link #headerControls()} stand at the
     * right, before the window buttons; they disappear in a narrow window, so the panel offers the same in
     * {@link #options()}.
     */
    default Node headerCentre() {
        return null;
    }

    /**
     * What this window shows beyond its tables and controls, for an advisor to name and point at: patterns of a
     * chart, tiles of a map. Null when everything it shows is found without its help
     * ({@link demo.ui.fx.present.PanelReader}).
     */
    default demo.ui.fx.present.Presentable presentable() {
        return null;
    }

    /**
     * For a panel with a {@link #headerCentre()}: what stands directly after the title and stays there in a
     * narrow window too, e.g. the panel's main action.
     */
    default List<Node> titleControls() {
        return List.of();
    }

    default void refresh() {
    }

    /** The user has just opened this window and it is on screen; not called for one that a start or another tab brings back. */
    default void opened() {
    }

    /**
     * Whether the panel is meaningless without an instrument and stays covered until it has one; news still
     * list general headlines without one.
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
