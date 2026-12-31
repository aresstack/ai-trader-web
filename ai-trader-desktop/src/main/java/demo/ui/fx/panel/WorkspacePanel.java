package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.MarketScope;
import demo.ui.fx.ui.TabStrip;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableMap;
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
     * bar that shows {@link #title()} as it is. Every window that can be linked has its chain there, one that
     * shows an instrument also the instrument's code, and a list what it is narrowed to; {@link InstrumentPanelFrame}
     * and {@link ListPanelFrame} bring them.
     */
    default Node titleLead() {
        return null;
    }

    /** The window's name alone, as it stands after the {@link #titleLead()}. */
    default ObservableValue<String> titleName() {
        return title();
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
     * For a panel that does not {@linkplain #needsInstrument() need} an instrument: whether it asks for one while it
     * has none, as the search for warrants does. That would be the wrong question in a window that waits for an
     * instrument it knows already, before the login, so the frame covers the panel until it is there.
     */
    default boolean asksForInstrument() {
        return false;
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

    /**
     * Narrow the list to a place and a line of business: what the user chose in this window or in one linked with
     * it. It comes once when the window opens and then with every choice, also with the window's own, which it
     * makes with {@link demo.ui.fx.workspace.FxWorkspace#showPlace} and {@code showBranch}; so the list is best
     * narrowed here only. Kinds of windows that are not {@linkplain com.aresstack.aitrader.application.workspace.PanelKind#narrowedBy()
     * declared to be narrowed} never hear of it, the others only of the parts they are declared for.
     */
    default void scopeChanged(MarketScope scope) {
    }

    /**
     * What of the chosen place and line of business the window cannot use as things stand, each with the reason in
     * one sentence, e.g. "Für Japan gibt es hier keinen Markt." The title then shows it in grey, and the reason in
     * its tooltip; with an empty reason it leaves it out. The window changes the map whenever that changes.
     * Null for one that can always use all of it.
     */
    default ObservableMap<MarketScope.Part, String> outOfScope() {
        return null;
    }

    /**
     * The row of the tabs that {@link PanelState#tabNames()} names, where the window shows it: by it they are taken by the
     * hand and moved, along the row and from window to window. Null for a window without such tabs.
     */
    default TabStrip tabStrip() {
        return null;
    }

    /**
     * A tab leaves for another window of this kind. What it shows goes along as it is instead of being built and read there
     * once more; the other window gets it with {@link #enter}. That the tab is gone the window is told right after it, with
     * {@link #apply}.
     *
     * @param tab its name, see {@link PanelState#tabNames()}
     * @return null when there is nothing to take along
     */
    default Luggage leave(String tab) {
        return null;
    }

    /**
     * A tab comes from another window of this kind and brings what it showed there. Told before the window hears of the tab
     * itself: in a new window before its first {@link #selectionChanged}, otherwise before {@link #apply}.
     *
     * @param tab its name in this window
     */
    default void enter(String tab, Luggage brought) {
        brought.close();
    }

    /**
     * Whether what the window shows right now is about its instrument. One that can also show something else, such as the
     * news that matter to everybody, says so here, and its title then does not name the instrument. Null for a window that
     * is always about it.
     */
    default ObservableValue<Boolean> aboutInstrument() {
        return null;
    }

    @Override void close();
}
