package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Persistable perspective: tool arrangement, centre panels, the last selection per group and what the lists of a
 * group are narrowed to.
 *
 * <p>Runtime information such as the connection state, subscriptions or transient errors is
 * deliberately not part of the configuration.
 */
public record WorkspaceConfiguration(String id, String name, ToolArrangement tools,
                                     List<PanelConfiguration> panels,
                                     Map<String, SelectionReference> selections, Map<String, MarketScope> scopes) {
    public static final int SCHEMA_VERSION = 3;

    /**
     * @param placement tool slot the panel sits in; null means the central area
     * @param open      whether a slot panel is the one shown in its slot; ignored for the centre
     * @param minimized whether a central window is parked in the status bar; ignored for slots
     * @param selection the panel's own instrument: the one an unlinked panel shows, or the one a linked
     *                  panel had last and goes back to when it is unlinked; null when it never had one.
     *                  Panel ids are assigned anew on every load, so the reference travels with the panel.
     * @param layer     how far in front the window lies, counted from 1 at the back; 0 for one behind all
     *                  that are counted
     * @param scope     what the list of an unlinked panel is narrowed to; null for nothing
     * @param tabs      the tabs of a window that has some, from left to right; empty for one with the tab it opens with
     * @param tab       id of the tab in front: group and selection of the panel are those of this tab
     * @param undocked  whether the window stands beside the main window; ignored for slots
     * @param outside   where on the screens it stands then, or stood the last time; null when that is not known
     */
    public record PanelConfiguration(PanelKind kind, String group, PanelSettings settings, int row, int column,
                                     PanelBounds bounds, boolean maximized, String placement, boolean open,
                                     boolean minimized, SelectionReference selection, int layer,
                                     MarketScope scope, List<TabConfiguration> tabs, String tab,
                                     boolean undocked, WindowPlacement outside) {
        /**
         * Stored group of a side window whose own instrument the user chose deliberately, and of any window
         * with a list the user unlinked. Older files without the marker let their side windows follow the
         * focus and know no link of lists.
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
            scope = scope == null || scope.everything() ? null : scope;
            // Briefly released private chart groups ("panel:<id>") load as an unlinked window.
            if (group != null && group.startsWith("panel:")) group = null;
            layer = Math.max(0, layer);
            tabs = List.copyOf(tabs == null ? List.of() : tabs);
            undocked = undocked && placement == null;
        }

        /** A window that has always stood in the main window. */
        public PanelConfiguration(PanelKind kind, String group, PanelSettings settings, int row, int column,
                                  PanelBounds bounds, boolean maximized, String placement, boolean open,
                                  boolean minimized, SelectionReference selection, int layer, MarketScope scope,
                                  List<TabConfiguration> tabs, String tab) {
            this(kind, group, settings, row, column, bounds, maximized, placement, open, minimized, selection, layer, scope,
                    tabs, tab, false, null);
        }

        /** A window that has no tabs, or only the one it opens with. */
        public PanelConfiguration(PanelKind kind, String group, PanelSettings settings, int row, int column,
                                  PanelBounds bounds, boolean maximized, String placement, boolean open,
                                  boolean minimized, SelectionReference selection, int layer, MarketScope scope) {
            this(kind, group, settings, row, column, bounds, maximized, placement, open, minimized, selection, layer, scope,
                    List.of(), null);
        }

        public PanelConfiguration(PanelKind kind, String group, PanelSettings settings, int row, int column,
                                  PanelBounds bounds, boolean maximized, String placement, boolean open,
                                  boolean minimized, SelectionReference selection) {
            this(kind, group, settings, row, column, bounds, maximized, placement, open, minimized, selection, 0, null);
        }

        public PanelConfiguration(PanelKind kind, String group, PanelSettings settings, int row, int column,
                                  PanelBounds bounds, boolean maximized, String placement, boolean open,
                                  boolean minimized) {
            this(kind, group, settings, row, column, bounds, maximized, placement, open, minimized, null);
        }

        public PanelConfiguration withSettings(PanelSettings value) {
            return new PanelConfiguration(kind, group, value, row, column, bounds, maximized, placement, open,
                    minimized, selection, layer, scope, tabs, tab, undocked, outside);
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

    /**
     * One tab of a window, see {@link PanelTab}.
     *
     * @param group     its link; null for an unlinked tab, and for the one in front, which has that of the window
     * @param selection what it has kept for itself; null for a tab that shows what its group shows, and for the one in front
     */
    public record TabConfiguration(String id, String group, SelectionReference selection) {
        public TabConfiguration {
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * Enough to restore a selection without storing provider payloads.
     *
     * @param symbol the provider's symbol, so that a window has its title before the login; empty when unknown
     * @param wkn    the German number for the same purpose; empty when unknown
     * @param venueChosen see {@link Selection#venueChosen}
     */
    public record SelectionReference(String instrumentId, String instrumentName, String listingId, String symbol, String wkn,
                                     boolean venueChosen) {
        public SelectionReference {
            Objects.requireNonNull(instrumentId, "instrumentId");
            instrumentName = instrumentName == null ? instrumentId : instrumentName;
            symbol = symbol == null ? "" : symbol.strip();
            wkn = wkn == null ? "" : wkn.strip();
        }

        public SelectionReference(String instrumentId, String instrumentName, String listingId) {
            this(instrumentId, instrumentName, listingId, "", "", false);
        }

        public static SelectionReference of(Selection selection) {
            Instrument instrument = selection.instrument();
            return new SelectionReference(instrument.id(), instrument.name(),
                    selection.listing() == null ? null : selection.listing().id().value(), instrument.symbol(), instrument.wkn(),
                    selection.venueChosen());
        }

        /** The instrument as far as it is known without the provider: enough to name it, not to trade it. */
        public Instrument instrument() {
            return InstrumentMasterData.withIsinFromId(new Instrument(instrumentId, instrumentName, "", "", "", wkn, null,
                    List.of(), symbol, ""));
        }
    }

    public WorkspaceConfiguration {
        Objects.requireNonNull(id, "id");
        name = name == null ? id : name;
        tools = tools == null ? ToolArrangement.empty() : tools;
        panels = List.copyOf(panels == null ? List.of() : panels);
        selections = Map.copyOf(selections == null ? Map.of() : selections);
        scopes = Map.copyOf(scopes == null ? Map.of() : scopes);
    }

    /** A perspective whose lists show everything. */
    public WorkspaceConfiguration(String id, String name, ToolArrangement tools, List<PanelConfiguration> panels,
                                  Map<String, SelectionReference> selections) {
        this(id, name, tools, panels, selections, Map.of());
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
        state.selections().forEach((group, selection) -> known.put(group, SelectionReference.of(selection)));
        List<PanelConfiguration> panels = new ArrayList<>();
        for (PanelState panel : state.panels()) {
            String slot = state.tools().slotOf(panel.panelId()).orElse(null);
            // Also for a linked window: it goes back to this instrument when it is unlinked.
            SelectionReference own = known.get(PanelState.ownGroup(panel.panelId()));
            // An unlinked window needs a mark where older files have such a window without one: at the side it
            // follows the focus, and a window with a list knows no link at all.
            boolean marked = !panel.linked() && (panel.kind().instrumentBound() ? slot != null && own != null : panel.kind().linkable());
            String group = marked ? PanelConfiguration.PINNED : panel.group();
            MarketScope scope = panel.linked() ? null : state.scopes().get(PanelState.ownGroup(panel.panelId()));
            List<TabConfiguration> tabs = panel.tabs().stream().map(tab -> tab.id().equals(panel.tab()) ? new TabConfiguration(tab.id(), null, null)
                    : new TabConfiguration(tab.id(), tab.group(), known.get(PanelState.tabGroup(panel.panelId(), tab.id())))).toList();
            panels.add(new PanelConfiguration(panel.kind(), group, panel.settings(), panel.row(), panel.column(),
                    panel.bounds(), panel.maximized(), slot, state.tools().isOpen(panel.panelId()), panel.minimized(), own,
                    slot == null ? state.stack().indexOf(panel.panelId()) + 1 : 0, scope, tabs, panel.tab(), panel.undocked(), panel.outside()));
        }
        // Shared groups only; what a panel or a tab has for itself is stored with the panel above.
        Map<String, SelectionReference> selections = new LinkedHashMap<>();
        known.forEach((group, reference) -> {
            if (!PanelState.isOwnGroup(group)) selections.put(group, reference);
        });
        Map<String, MarketScope> scopes = new LinkedHashMap<>();
        state.scopes().forEach((group, scope) -> {
            // What a colour was narrowed to that no list wears any more is of no use to the next one that takes it.
            if (WorkspaceState.FOCUS_GROUP.equals(group)
                    || state.panelsInGroup(group).stream().anyMatch(panel -> !panel.kind().narrowedBy().isEmpty())) scopes.put(group, scope);
        });
        return new WorkspaceConfiguration(state.perspectiveId(), state.name(), state.tools(), panels, selections, scopes);
    }

    public WorkspaceConfiguration withIdAndName(String newId, String newName) {
        return new WorkspaceConfiguration(newId, newName, tools, panels, selections, scopes);
    }

    public WorkspaceConfiguration withName(String newName) {
        return new WorkspaceConfiguration(id, newName, tools, panels, selections, scopes);
    }
}
