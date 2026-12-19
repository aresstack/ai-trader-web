package com.aresstack.aitrader.application.workspace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Persistable perspective: tool arrangement, centre panels and the last selection per group.
 *
 * <p>Runtime information such as the connection state, subscriptions or transient errors is
 * deliberately not part of the configuration.
 */
public record WorkspaceConfiguration(String id, String name, ToolArrangement tools,
                                     List<PanelConfiguration> panels,
                                     Map<String, SelectionReference> selections) {
    public static final int SCHEMA_VERSION = 3;

    /**
     * @param placement tool slot the panel sits in; null means the central area
     * @param open      whether a slot panel is the one shown in its slot; ignored for the centre
     * @param minimized whether a central window is parked in the status bar; ignored for slots
     */
    public record PanelConfiguration(PanelKind kind, String group, PanelSettings settings, int row, int column,
                                     PanelBounds bounds, boolean maximized, String placement, boolean open,
                                     boolean minimized) {
        public PanelConfiguration {
            Objects.requireNonNull(kind, "kind");
            group = group == null || group.isBlank() ? null : group;
            settings = settings == null ? PanelSettings.defaultsFor(kind) : settings;
            placement = placement == null || ToolArrangement.CENTER.equals(placement) ? null : placement;
            if (placement != null && !ToolArrangement.SLOTS.contains(placement)) {
                throw new IllegalArgumentException("Unknown slot: " + placement);
            }
            minimized = minimized && placement == null;
        }

        public PanelConfiguration(PanelKind kind, String group, PanelSettings settings, int row, int column,
                                  PanelBounds bounds, boolean maximized, String placement, boolean open) {
            this(kind, group, settings, row, column, bounds, maximized, placement, open, false);
        }

        public PanelConfiguration(PanelKind kind, String group, PanelSettings settings, int row, int column,
                                  PanelBounds bounds, boolean maximized) {
            this(kind, group, settings, row, column, bounds, maximized, null, false);
        }

        public PanelConfiguration(PanelKind kind, String group, PanelSettings settings, int row, int column) {
            this(kind, group, settings, row, column, null, false, null, false);
        }

        public boolean inCenter() {
            return placement == null;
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
        tools = tools == null ? ToolArrangement.empty() : tools;
        panels = List.copyOf(panels == null ? List.of() : panels);
        selections = Map.copyOf(selections == null ? Map.of() : selections);
    }

    /** Capture the persistable part of a runtime state. */
    public static WorkspaceConfiguration capture(WorkspaceState state) {
        List<PanelConfiguration> panels = new ArrayList<>();
        for (PanelState panel : state.panels()) {
            panels.add(new PanelConfiguration(panel.kind(), panel.group(), panel.settings(), panel.row(), panel.column(),
                    panel.bounds(), panel.maximized(), state.tools().slotOf(panel.panelId()).orElse(null),
                    state.tools().isOpen(panel.panelId()), panel.minimized()));
        }
        Map<String, SelectionReference> selections = new LinkedHashMap<>();
        state.selections().forEach((group, selection) -> selections.put(group, new SelectionReference(
                selection.instrument().id(), selection.instrument().name(),
                selection.listing() == null ? null : selection.listing().id().value())));
        return new WorkspaceConfiguration(state.perspectiveId(), state.name(), state.tools(), panels, selections);
    }

    public WorkspaceConfiguration withIdAndName(String newId, String newName) {
        return new WorkspaceConfiguration(newId, newName, tools, panels, selections);
    }

    public WorkspaceConfiguration withName(String newName) {
        return new WorkspaceConfiguration(id, newName, tools, panels, selections);
    }
}
