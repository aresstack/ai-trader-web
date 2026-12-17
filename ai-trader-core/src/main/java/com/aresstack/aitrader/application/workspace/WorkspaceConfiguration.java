package com.aresstack.aitrader.application.workspace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Persistable workspace layout: panels, sidebars, groups and the last selection per group.
 *
 * <p>Runtime information such as the connection state, subscriptions or transient errors is
 * deliberately not part of the configuration.
 */
public record WorkspaceConfiguration(String id, String name, ExplorerMode explorerMode,
                                     boolean explorerVisible, double explorerWidth,
                                     boolean assistantVisible, double assistantWidth,
                                     boolean orderPanelVisible, double orderPanelWidth,
                                     List<PanelConfiguration> panels,
                                     Map<String, SelectionReference> selections) {
    public static final int SCHEMA_VERSION = 1;

    public record PanelConfiguration(PanelKind kind, String group, PanelSettings settings, int row, int column) {
        public PanelConfiguration {
            Objects.requireNonNull(kind, "kind");
            group = group == null || group.isBlank() ? null : group;
            settings = settings == null ? PanelSettings.defaultsFor(kind) : settings;
        }
    }

    /** Enough to restore a selection without storing provider payloads. */
    public record SelectionReference(String instrumentId, String instrumentName, String listingId) {
        public SelectionReference {
            Objects.requireNonNull(instrumentId, "instrumentId");
            instrumentName = instrumentName == null ? instrumentId : instrumentName;
        }
    }

    public WorkspaceConfiguration {
        Objects.requireNonNull(id, "id");
        name = name == null ? id : name;
        explorerMode = explorerMode == null ? ExplorerMode.WATCHLIST : explorerMode;
        panels = List.copyOf(panels == null ? List.of() : panels);
        selections = Map.copyOf(selections == null ? Map.of() : selections);
    }

    /** Built-in layouts; users may save their own under new ids. */
    public static List<WorkspaceConfiguration> defaults() {
        String group = WorkspaceState.DEFAULT_GROUP;
        return List.of(
                new WorkspaceConfiguration("analysis", "Analyse", ExplorerMode.WATCHLIST, true, 280, true, 320,
                        false, 360, List.of(
                        new PanelConfiguration(PanelKind.CHART, group, null, 0, 0),
                        new PanelConfiguration(PanelKind.NEWS, group, null, 1, 0)), Map.of()),
                new WorkspaceConfiguration("trading", "Trading", ExplorerMode.WATCHLIST, true, 280, false, 320,
                        true, 360, List.of(
                        new PanelConfiguration(PanelKind.CHART, group, null, 0, 0),
                        new PanelConfiguration(PanelKind.QUOTE, group, null, 1, 0)), Map.of()),
                new WorkspaceConfiguration("portfolio", "Depot", ExplorerMode.PORTFOLIO, true, 280, false, 320,
                        false, 360, List.of(
                        new PanelConfiguration(PanelKind.PORTFOLIO, group, null, 0, 0),
                        new PanelConfiguration(PanelKind.CHART, group, null, 1, 0)), Map.of()));
    }

    /** Capture the persistable part of a runtime state; sidebar widths come from the shell. */
    public static WorkspaceConfiguration capture(WorkspaceState state, double explorerWidth,
                                                 double assistantWidth, double orderPanelWidth) {
        List<PanelConfiguration> panels = new ArrayList<>();
        for (PanelState panel : state.panels()) {
            panels.add(new PanelConfiguration(panel.kind(), panel.group(), panel.settings(), panel.row(), panel.column()));
        }
        Map<String, SelectionReference> selections = new LinkedHashMap<>();
        state.selections().forEach((group, selection) -> selections.put(group, new SelectionReference(
                selection.instrument().id(), selection.instrument().name(),
                selection.listing() == null ? null : selection.listing().id().value())));
        return new WorkspaceConfiguration(state.workspaceId(), state.name(), state.explorerMode(),
                state.explorerVisible(), explorerWidth, state.assistantVisible(), assistantWidth,
                state.orderPanelVisible(), orderPanelWidth, panels, selections);
    }

    public WorkspaceConfiguration withIdAndName(String newId, String newName) {
        return new WorkspaceConfiguration(newId, newName, explorerMode, explorerVisible, explorerWidth,
                assistantVisible, assistantWidth, orderPanelVisible, orderPanelWidth, panels, selections);
    }
}
