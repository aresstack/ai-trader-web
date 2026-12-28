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
     * @param selection the instrument of an independent panel; null for a linked or empty panel.
     *                  Panel ids are assigned anew on every load, so the reference travels with the panel.
     */
    public record PanelConfiguration(PanelKind kind, String group, PanelSettings settings, int row, int column,
                                     PanelBounds bounds, boolean maximized, String placement, boolean open,
                                     boolean minimized, SelectionReference selection) {
        /**
         * Stored group of a side window whose own instrument the user chose deliberately, so it does
         * not follow the focus. Older files without the marker let their side windows follow the focus.
         */
        public static final String PINNED = "FEST";

        public PanelConfiguration {
            Objects.requireNonNull(kind, "kind");
            group = group == null || group.isBlank() ? null : group;
            settings = settings == null ? PanelSettings.defaultsFor(kind) : settings;
            placement = placement == null || ToolArrangement.CENTER.equals(placement) ? null : placement;
            if (placement != null && !ToolArrangement.SLOTS.contains(placement)) {
                throw new IllegalArgumentException("Unknown slot: " + placement);
            }
            minimized = minimized && placement == null;
            group = PanelState.isOwnGroup(group) ? null : group;
            // Briefly released private chart groups ("panel:<id>") load as an unlinked window.
            if (group != null && group.startsWith("panel:")) group = null;
            selection = group == null || PINNED.equals(group) ? selection : null;
        }

        public PanelConfiguration(PanelKind kind, String group, PanelSettings settings, int row, int column,
                                  PanelBounds bounds, boolean maximized, String placement, boolean open,
                                  boolean minimized) {
            this(kind, group, settings, row, column, bounds, maximized, placement, open, minimized, null);
        }

        public PanelConfiguration withSettings(PanelSettings value) {
            return new PanelConfiguration(kind, group, value, row, column, bounds, maximized, placement, open,
                    minimized, selection);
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
        return capture(state, Map.of());
    }

    /**
     * Capture a runtime state; {@code pending} holds references by selection key that are still
     * being resolved after a load and stand in for selections the state does not have yet.
     */
    public static WorkspaceConfiguration capture(WorkspaceState state, Map<String, SelectionReference> pending) {
        Map<String, SelectionReference> known = new LinkedHashMap<>(pending == null ? Map.of() : pending);
        state.selections().forEach((group, selection) -> known.put(group, reference(selection)));
        List<PanelConfiguration> panels = new ArrayList<>();
        for (PanelState panel : state.panels()) {
            String slot = state.tools().slotOf(panel.panelId()).orElse(null);
            SelectionReference own = panel.linked() ? null : known.get(PanelState.ownGroup(panel.panelId()));
            // A side window with its own instrument was pinned by the user; mark it so it stays pinned.
            String group = slot != null && own != null && panel.kind().instrumentBound() ? PanelConfiguration.PINNED : panel.group();
            panels.add(new PanelConfiguration(panel.kind(), group, panel.settings(), panel.row(), panel.column(),
                    panel.bounds(), panel.maximized(), slot, state.tools().isOpen(panel.panelId()), panel.minimized(), own));
        }
        // Shared groups only; a panel's own instrument is stored with the panel above.
        Map<String, SelectionReference> selections = new LinkedHashMap<>();
        known.forEach((group, reference) -> {
            if (!PanelState.isOwnGroup(group)) selections.put(group, reference);
        });
        return new WorkspaceConfiguration(state.perspectiveId(), state.name(), state.tools(), panels, selections);
    }

    private static SelectionReference reference(Selection selection) {
        return new SelectionReference(selection.instrument().id(), selection.instrument().name(),
                selection.listing() == null ? null : selection.listing().id().value());
    }

    public WorkspaceConfiguration withIdAndName(String newId, String newName) {
        return new WorkspaceConfiguration(newId, newName, tools, panels, selections);
    }

    public WorkspaceConfiguration withName(String newName) {
        return new WorkspaceConfiguration(id, newName, tools, panels, selections);
    }
}
