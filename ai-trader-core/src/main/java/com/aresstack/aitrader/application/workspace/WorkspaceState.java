package com.aresstack.aitrader.application.workspace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable runtime snapshot of one workspace session.
 *
 * <p>Holds references (instruments, listings, panel settings) but no market data. The
 * {@code version} increases with every change so projections can discard stale updates.
 */
public record WorkspaceState(String workspaceId, String name, ExplorerMode explorerMode,
                             boolean explorerVisible, boolean assistantVisible, boolean orderPanelVisible,
                             Map<String, Selection> selections, List<PanelState> panels,
                             ConnectionState connection, long version) {
    public static final String DEFAULT_GROUP = "A";

    public WorkspaceState {
        Objects.requireNonNull(workspaceId, "workspaceId");
        name = name == null ? workspaceId : name;
        explorerMode = explorerMode == null ? ExplorerMode.WATCHLIST : explorerMode;
        selections = Map.copyOf(selections == null ? Map.of() : selections);
        panels = List.copyOf(panels == null ? List.of() : panels);
        connection = connection == null ? ConnectionState.DISCONNECTED : connection;
    }

    public static WorkspaceState empty(String workspaceId, String name) {
        return new WorkspaceState(workspaceId, name, ExplorerMode.WATCHLIST, true, true, false,
                Map.of(), List.of(), ConnectionState.DISCONNECTED, 0);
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
        return new WorkspaceState(workspaceId, name, explorerMode, explorerVisible, assistantVisible,
                orderPanelVisible, updated, panels, connection, version + 1);
    }

    WorkspaceState withPanels(List<PanelState> updated) {
        return new WorkspaceState(workspaceId, name, explorerMode, explorerVisible, assistantVisible,
                orderPanelVisible, selections, updated, connection, version + 1);
    }

    WorkspaceState withPanel(PanelState updated) {
        List<PanelState> list = new ArrayList<>(panels);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).panelId().equals(updated.panelId())) list.set(i, updated);
        }
        return withPanels(list);
    }

    WorkspaceState withExplorerMode(ExplorerMode mode) {
        return new WorkspaceState(workspaceId, name, mode, explorerVisible, assistantVisible,
                orderPanelVisible, selections, panels, connection, version + 1);
    }

    WorkspaceState withSidebars(boolean explorer, boolean assistant, boolean orderPanel) {
        return new WorkspaceState(workspaceId, name, explorerMode, explorer, assistant,
                orderPanel, selections, panels, connection, version + 1);
    }

    WorkspaceState withConnection(ConnectionState state) {
        return new WorkspaceState(workspaceId, name, explorerMode, explorerVisible, assistantVisible,
                orderPanelVisible, selections, panels, state, version + 1);
    }

    WorkspaceState withLayout(String id, String newName, ExplorerMode mode, boolean explorer, boolean assistant,
                              boolean orderPanel, Map<String, Selection> newSelections, List<PanelState> newPanels) {
        return new WorkspaceState(id, newName, mode, explorer, assistant, orderPanel, newSelections, newPanels,
                connection, version + 1);
    }
}
