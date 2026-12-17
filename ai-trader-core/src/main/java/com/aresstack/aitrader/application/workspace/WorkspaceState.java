package com.aresstack.aitrader.application.workspace;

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
 */
public record WorkspaceState(String perspectiveId, String name, ToolArrangement tools,
                             Map<String, Selection> selections, List<PanelState> panels,
                             ConnectionState connection, long version) {
    public static final String DEFAULT_GROUP = "A";

    public WorkspaceState {
        Objects.requireNonNull(perspectiveId, "perspectiveId");
        name = name == null ? perspectiveId : name;
        tools = tools == null ? ToolArrangement.empty() : tools;
        selections = Map.copyOf(selections == null ? Map.of() : selections);
        panels = List.copyOf(panels == null ? List.of() : panels);
        connection = connection == null ? ConnectionState.DISCONNECTED : connection;
    }

    public static WorkspaceState empty(String perspectiveId, String name) {
        return new WorkspaceState(perspectiveId, name, ToolArrangement.empty(), Map.of(), List.of(),
                ConnectionState.DISCONNECTED, 0);
    }

    public Optional<Selection> selection(String group) {
        return Optional.ofNullable(selections.get(group));
    }

    public Optional<PanelState> panel(String panelId) {
        return panels.stream().filter(panel -> panel.panelId().equals(panelId)).findFirst();
    }

    public List<PanelState> panelsInGroup(String group) {
        return panels.stream().filter(panel -> group != null && group.equals(panel.group())).toList();
    }

    // ── Transitions (each bumps the version) ───────────────────

    WorkspaceState withSelection(String group, Selection selection) {
        Map<String, Selection> updated = new LinkedHashMap<>(selections);
        updated.put(group, selection);
        return new WorkspaceState(perspectiveId, name, tools, updated, panels, connection, version + 1);
    }

    WorkspaceState withPanels(List<PanelState> updated) {
        return new WorkspaceState(perspectiveId, name, tools, selections, updated, connection, version + 1);
    }

    WorkspaceState withPanel(PanelState updated) {
        List<PanelState> list = new ArrayList<>(panels);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).panelId().equals(updated.panelId())) list.set(i, updated);
        }
        return withPanels(list);
    }

    WorkspaceState withTools(ToolArrangement updated) {
        return new WorkspaceState(perspectiveId, name, updated, selections, panels, connection, version + 1);
    }

    WorkspaceState withName(String updated) {
        return new WorkspaceState(perspectiveId, updated, tools, selections, panels, connection, version + 1);
    }

    WorkspaceState withConnection(ConnectionState state) {
        return new WorkspaceState(perspectiveId, name, tools, selections, panels, state, version + 1);
    }

    WorkspaceState withLayout(ToolArrangement newTools, Map<String, Selection> newSelections, List<PanelState> newPanels) {
        return new WorkspaceState(perspectiveId, name, newTools, newSelections, newPanels, connection, version + 1);
    }
}
