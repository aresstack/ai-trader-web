package demo.ui.fx.shell;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.panel.Luggage;
import demo.ui.fx.panel.PanelFactory;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.ui.TabStrip;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * The panel instances of one perspective, one per panel id, independent of where they are
 * shown. Each panel sees the selection of its {@link PanelState#selectionGroup()}: its own
 * instrument, or that of the group it is explicitly linked to; one with tabs sees that of the tab in front. One that
 * listens to the lists, such as the hit rates, also hears of the security in focus: it is about what the user is at,
 * whichever window that came from. One with a list hears of the place and the line of business its group is narrowed to.
 * Tool slots and the central area only borrow a panel's node; moving a panel re-parents
 * the same instance, so subscriptions, inputs and scroll positions survive the move. The same holds for a tab that goes to
 * another window: what the panel showed in it is handed to the other panel.
 */
public final class PanelRegistry implements AutoCloseable {
    private final FxWorkspace workspace;
    private final PanelFactory factory;
    private final Map<String, WorkspacePanel> panels = new LinkedHashMap<>();
    private final Map<String, PanelState> states = new LinkedHashMap<>();
    /** The selection each panel was told of last. */
    private final Map<String, Selection> told = new HashMap<>();
    /** What tabs have taken along, by the window they go to and their name there, until that window is built. */
    private final Map<String, Map<String, Luggage>> arriving = new HashMap<>();
    /** The windows of the perspective whose turn to be built has not come. */
    private final WindowQueue queue = new WindowQueue();
    private final Subscription events;
    private BiConsumer<String, TabStrip> onTabs = (panelId, row) -> { };

    public PanelRegistry(FxWorkspace workspace, PanelFactory factory) {
        this.workspace = workspace;
        this.factory = factory;
        events = workspace.onEvent(this::onEvent);
    }

    /** Told of the row of tabs of every window that has one, as soon as the window is built. */
    void setOnTabs(BiConsumer<String, TabStrip> listener) {
        onTabs = listener;
    }

    /** The panel for a state, created on first use. */
    public WorkspacePanel panel(PanelState state) {
        WorkspacePanel panel = panels.get(state.panelId());
        if (panel == null) {
            panel = factory.create(state, workspace);
            panels.put(state.panelId(), panel);
            panel.node().getProperties().put(com.aresstack.aitrader.application.workspace.PanelKind.class, state.kind());
            // The advisor's suggestions follow the window the user works in; a press anywhere in it counts.
            String id = state.panelId();
            var kind = state.kind();
            panel.node().addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED,
                    event -> demo.ui.fx.assistant.AdvisorComposer.get().worksIn(id, kind));
            states.put(state.panelId(), state);
            if (panel.tabStrip() != null) onTabs.accept(id, panel.tabStrip());
            WorkspacePanel created = panel;
            arrivingAt(id).forEach(created::enter);
            selection(state).ifPresent(selection -> tell(id, created, selection));
            narrow(panel, state);
        }
        return panel;
    }

    /** What the panel is about right now. */
    private Optional<Selection> selection(PanelState state) {
        Optional<Selection> focus = listensToLists(state) ? workspace.focusSelection() : Optional.empty();
        return focus.or(() -> workspace.selection(state.selectionGroup()));
    }

    private static boolean listensToLists(PanelState state) {
        return WorkspaceState.DEFAULT_GROUP.equals(state.selectionGroup());
    }

    private void tell(String panelId, WorkspacePanel panel, Selection selection) {
        told.put(panelId, selection);
        panel.selectionChanged(selection);
    }

    /** The panel of a window that is open; one that is only waiting for its turn is built for whoever asks. */
    public Optional<WorkspacePanel> existing(String panelId) {
        if (!panels.containsKey(panelId)) queue.now(panelId);
        return Optional.ofNullable(panels.get(panelId));
    }

    WindowQueue queue() {
        return queue;
    }

    /** Last state the registry saw for a panel; the workspace state is authoritative. */
    public PanelState state(String panelId) {
        return workspace.state().panel(panelId).orElse(states.get(panelId));
    }

    /** Detach a node from whichever container shows it, so the next container can take it. */
    public static void detach(Node node) {
        if (node.getParent() instanceof demo.ui.fx.ui.FittedContent fitted) fitted.release();
        else if (node.getParent() instanceof BorderPane border && border.getCenter() == node) border.setCenter(null);
        else if (node.getParent() instanceof Pane pane) pane.getChildren().remove(node);
    }

    private void onEvent(WorkspaceEvent event) {
        switch (event) {
            case WorkspaceEvent.TabMoved moved -> carry(moved);
            case WorkspaceEvent.PanelClosed closed -> {
                demo.ui.fx.assistant.AdvisorComposer.get().closed(closed.panelId());
                release(closed.panelId());
            }
            // Brought to the front by its title bar or the task bar: also the window worked in.
            case WorkspaceEvent.PanelFocused focused -> workspace.state().panel(focused.panelId()).ifPresent(panel ->
                    demo.ui.fx.assistant.AdvisorComposer.get().worksIn(panel.panelId(), panel.kind()));
            case WorkspaceEvent.LayoutReplaced replaced -> sync(replaced.state());
            case WorkspaceEvent.PanelConfigured configured -> {
                apply(configured.panel());
                // Linked with others or set to other news, the window may be about something else now.
                demo.ui.fx.assistant.AdvisorComposer.get().refresh();
            }
            case WorkspaceEvent.PanelMoved moved -> apply(moved.panel());
            case WorkspaceEvent.PanelDockingChanged changed -> apply(changed.panel());
            case WorkspaceEvent.InstrumentSelected selected -> {
                route(selected.group(), selected.selection(), selected.sourcePanelId());
                demo.ui.fx.assistant.AdvisorComposer.get().refresh();
            }
            case WorkspaceEvent.ListingSelected selected -> route(selected.group(), selected.selection(), selected.sourcePanelId());
            case WorkspaceEvent.ScopeChanged changed -> panels.forEach((id, panel) -> {
                // Also the window it was chosen in: a list has one way only to be narrowed.
                PanelState state = states.get(id);
                if (state != null && changed.group().equals(state.selectionGroup())) narrow(panel, state);
            });
            default -> { }
        }
    }

    /** What a tab shows goes along with it, also into a window that is still to be built. */
    private void carry(WorkspaceEvent.TabMoved moved) {
        WorkspacePanel from = panels.get(moved.fromPanelId()), to = panels.get(moved.toPanelId());
        Map<String, Luggage> still = arriving.get(moved.fromPanelId());
        Luggage taken = from != null ? from.leave(moved.tab()) : still == null ? null : still.remove(moved.tab());
        if (taken == null) return;
        if (to != null) to.enter(moved.name(), taken);
        else arriving.computeIfAbsent(moved.toPanelId(), id -> new LinkedHashMap<>()).put(moved.name(), taken);
    }

    private Map<String, Luggage> arrivingAt(String panelId) {
        Map<String, Luggage> brought = arriving.remove(panelId);
        return brought == null ? Map.of() : brought;
    }

    private void sync(WorkspaceState state) {
        for (String id : java.util.stream.Stream.concat(panels.keySet().stream(), arriving.keySet().stream()).distinct().toList()) {
            if (state.panel(id).isEmpty()) release(id);
        }
        state.panels().forEach(this::apply);
    }

    private void apply(PanelState state) {
        PanelState previous = states.put(state.panelId(), state);
        WorkspacePanel panel = panels.get(state.panelId());
        if (panel == null) return;
        panel.apply(state);
        if (previous == null) return;
        boolean relinked = !Objects.equals(previous.selectionGroup(), state.selectionGroup());
        // Another tab in front has an instrument of its own, also where the window's key stays the same.
        if (relinked || !Objects.equals(previous.tab(), state.tab())) tell(state.panelId(), panel, selection(state).orElse(null));
        if (relinked) narrow(panel, state);
    }

    private void narrow(WorkspacePanel panel, PanelState state) {
        if (!state.kind().narrowedBy().isEmpty()) panel.scopeChanged(workspace.state().scopeOf(state));
    }

    private void route(String group, Selection selection, String sourcePanelId) {
        for (Map.Entry<String, WorkspacePanel> entry : panels.entrySet()) {
            String id = entry.getKey();
            PanelState state = states.get(id);
            // A window knows what was chosen in it, except for one with a list that also shows an instrument, such as the news.
            if (state == null || id.equals(sourcePanelId) && !(state.kind().lists() && state.kind().instrumentBound())) continue;
            // An independent panel listens to its own key only; a linked one to its group.
            boolean meant = group.equals(state.selectionGroup());
            // What was picked in a list comes into focus right after it and is not told twice.
            boolean focus = WorkspaceState.FOCUS_GROUP.equals(group) && listensToLists(state) && !Objects.equals(selection, told.get(id));
            if (meant || focus) tell(id, entry.getValue(), selection);
        }
    }

    private void release(String panelId) {
        states.remove(panelId);
        told.remove(panelId);
        arrivingAt(panelId).values().forEach(Luggage::close);
        WorkspacePanel panel = panels.remove(panelId);
        if (panel != null) {
            detach(panel.node());
            panel.close();
        }
    }

    @Override public void close() {
        events.close();
        queue.clear();
        for (String id : new ArrayList<>(panels.keySet())) release(id);
        for (String id : new ArrayList<>(arriving.keySet())) release(id);
    }
}
