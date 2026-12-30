package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.domain.MarketScope;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable runtime snapshot of one perspective.
 *
 * <p>Holds references (instruments, listings, panel settings, tool arrangement) but no market
 * data. The {@code version} increases with every change so projections can discard stale updates.
 *
 * @param selections the instruments, by the group or the window they belong to, see {@link PanelState#selectionGroup()}
 * @param scopes     what lists are narrowed to, by the same keys; one that narrows nothing is not kept
 */
public record WorkspaceState(String perspectiveId, String name, ToolArrangement tools,
                             Map<String, Selection> selections, Map<String, MarketScope> scopes, List<PanelState> panels,
                             ConnectionState connection, long version) {
    /** What was picked last in a list: watchlist, search, depot, finders. The order ticket follows it. */
    public static final String DEFAULT_GROUP = "A";
    /**
     * Shared group of the windows that follow the one with the focus, the way every window that shows an
     * instrument is linked by default. It holds the instrument of the leading window; a window leaves it by
     * choosing an instrument of its own or a colour ({@link ColourGroup}).
     */
    public static final String FOCUS_GROUP = "FOKUS";

    public WorkspaceState {
        Objects.requireNonNull(perspectiveId, "perspectiveId");
        name = name == null ? perspectiveId : name;
        tools = tools == null ? ToolArrangement.empty() : tools;
        selections = Map.copyOf(selections == null ? Map.of() : selections);
        scopes = Map.copyOf(scopes == null ? Map.of() : scopes);
        panels = List.copyOf(panels == null ? List.of() : panels);
        connection = connection == null ? ConnectionState.DISCONNECTED : connection;
    }

    /** A perspective in which nothing is narrowed. */
    public WorkspaceState(String perspectiveId, String name, ToolArrangement tools, Map<String, Selection> selections,
                          List<PanelState> panels, ConnectionState connection, long version) {
        this(perspectiveId, name, tools, selections, Map.of(), panels, connection, version);
    }

    public static WorkspaceState empty(String perspectiveId, String name) {
        return new WorkspaceState(perspectiveId, name, ToolArrangement.empty(), Map.of(), List.of(),
                ConnectionState.DISCONNECTED, 0);
    }

    public Optional<Selection> selection(String group) {
        return Optional.ofNullable(selections.get(group));
    }

    /** What the lists of a group, or of one window, are narrowed to; {@link MarketScope#ALL} for nothing. */
    public MarketScope scope(String group) {
        return scopes.getOrDefault(group, MarketScope.ALL);
    }

    /** What the list of this window is narrowed to, as far as a window of its kind can be. */
    public MarketScope scopeOf(PanelState panel) {
        return scope(panel.selectionGroup()).only(panel.kind().narrowedBy());
    }

    public Optional<PanelState> panel(String panelId) {
        return panels.stream().filter(panel -> panel.panelId().equals(panelId)).findFirst();
    }

    /** First panel of a kind; single-instance kinds have at most one. */
    public Optional<PanelState> panelOfKind(PanelKind kind) {
        return panels.stream().filter(panel -> panel.kind() == kind).findFirst();
    }

    /** Slot name or {@link ToolArrangement#CENTER}. */
    public String placement(String panelId) {
        return tools.placement(panelId);
    }

    public boolean inCenter(String panelId) {
        return tools.slotOf(panelId).isEmpty();
    }

    /** Whether the window is there to be seen: not parked in the status bar, not hidden behind another one of its slot. */
    public boolean onScreen(PanelState panel) {
        return inCenter(panel.panelId()) ? !panel.minimized() : tools.isOpen(panel.panelId());
    }

    public boolean isToolOpen(PanelKind kind) {
        return panelOfKind(kind).map(panel -> tools.isOpen(panel.panelId())).orElse(false);
    }

    public List<PanelState> panelsInGroup(String group) {
        return panels.stream().filter(panel -> group != null && group.equals(panel.group())).toList();
    }

    // ── Transitions (each bumps the version) ───────────────────

    WorkspaceState withSelection(String group, Selection selection) {
        Map<String, Selection> updated = new LinkedHashMap<>(selections);
        updated.put(group, selection);
        return new WorkspaceState(perspectiveId, name, tools, updated, scopes, panels, connection, version + 1);
    }

    WorkspaceState withoutSelection(String group) {
        if (!selections.containsKey(group)) return this;
        Map<String, Selection> updated = new LinkedHashMap<>(selections);
        updated.remove(group);
        return new WorkspaceState(perspectiveId, name, tools, updated, scopes, panels, connection, version + 1);
    }

    WorkspaceState withScope(String group, MarketScope scope) {
        Map<String, MarketScope> updated = new LinkedHashMap<>(scopes);
        if (scope == null || scope.everything()) updated.remove(group);
        else updated.put(group, scope);
        return new WorkspaceState(perspectiveId, name, tools, selections, updated, panels, connection, version + 1);
    }

    /** Selection a panel shows: its linked group's or its own. */
    public Optional<Selection> selectionOf(String panelId) {
        return panel(panelId).flatMap(panel -> selection(panel.selectionGroup()));
    }

    WorkspaceState withPanels(List<PanelState> updated) {
        return new WorkspaceState(perspectiveId, name, tools, selections, scopes, updated, connection, version + 1);
    }

    WorkspaceState withPanel(PanelState updated) {
        List<PanelState> list = new ArrayList<>(panels);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).panelId().equals(updated.panelId())) list.set(i, updated);
        }
        return withPanels(list);
    }

    WorkspaceState withTools(ToolArrangement updated) {
        return new WorkspaceState(perspectiveId, name, updated, selections, scopes, panels, connection, version + 1);
    }

    WorkspaceState withName(String updated) {
        return new WorkspaceState(perspectiveId, updated, tools, selections, scopes, panels, connection, version + 1);
    }

    WorkspaceState withConnection(ConnectionState state) {
        return new WorkspaceState(perspectiveId, name, tools, selections, scopes, panels, state, version + 1);
    }

    WorkspaceState withLayout(ToolArrangement newTools, Map<String, Selection> newSelections, List<PanelState> newPanels) {
        return new WorkspaceState(perspectiveId, name, newTools, newSelections, scopes, newPanels, connection, version + 1);
    }
}
