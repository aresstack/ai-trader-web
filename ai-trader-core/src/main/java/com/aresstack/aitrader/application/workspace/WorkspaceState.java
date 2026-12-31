package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.domain.MarketScope;

import java.util.ArrayList;
import java.util.Comparator;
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
 * @param panels     the windows in the order they were opened, which the task bar shows
 * @param stack      the windows the user has turned to, by id, the last one at the end: it lies in front.
 *                   One that is not in here lies behind them
 */
public record WorkspaceState(String perspectiveId, String name, ToolArrangement tools,
                             Map<String, Selection> selections, Map<String, MarketScope> scopes,
                             List<PanelState> panels, List<String> stack,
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
        List<String> open = panels.stream().map(PanelState::panelId).toList();
        stack = stack == null ? List.of() : stack.stream().filter(open::contains).toList();
        connection = connection == null ? ConnectionState.DISCONNECTED : connection;
    }

    public static WorkspaceState empty(String perspectiveId, String name) {
        return new WorkspaceState(perspectiveId, name, ToolArrangement.empty(), Map.of(), Map.of(), List.of(), List.of(),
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

    /** The window with this id, also for one of the views it hosts as a tab: those add their name after a colon. */
    public Optional<PanelState> window(String panelId) {
        if (panelId == null) return Optional.empty();
        int view = panelId.indexOf(':');
        return panel(panelId).or(() -> view < 0 ? Optional.empty() : panel(panelId.substring(0, view)));
    }

    /**
     * First panel of a kind; single-instance kinds have at most one. For an entry that leads to a tab the window on
     * that tab, else the first in which it stands. Where views were taken out of a window, the one with the most of them
     * goes by the name of its kind.
     */
    public Optional<PanelState> panelOfKind(PanelKind kind) {
        return panels.stream().filter(panel -> panel.offers(kind))
                .min(Comparator.comparing((PanelState panel) -> !panel.shows(kind)).thenComparing(PanelState::lacking));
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

    /** The windows on screen beside the main window. They stay there when the user turns to another perspective. */
    public List<PanelState> outside() {
        return panels.stream().filter(panel -> panel.undocked() && !panel.minimized() && inCenter(panel.panelId())).toList();
    }

    public boolean isToolOpen(PanelKind kind) {
        return panelOfKind(kind).map(panel -> tools.isOpen(panel.panelId())).orElse(false);
    }

    public List<PanelState> panelsInGroup(String group) {
        return panels.stream().filter(panel -> group != null && group.equals(panel.group())).toList();
    }

    /** Whether any window belongs to this group, or a tab, be it in front or not; see {@link PanelState#wears}. */
    boolean wears(String group, String except) {
        return panels.stream().anyMatch(panel -> panel.wears(group, except));
    }

    /** The windows as they lie over each other, the one in front last. */
    public List<PanelState> fromBackToFront() {
        return panels.stream().sorted(Comparator.comparingInt(panel -> stack.indexOf(panel.panelId()))).toList();
    }

    /** The window of the centre the user turned to last and that is on screen; empty while they have not turned to any. */
    public Optional<PanelState> frontWindow() {
        return stack.stream().flatMap(id -> panel(id).stream()).filter(panel -> inCenter(panel.panelId()) && !panel.minimized())
                .reduce((back, front) -> front);
    }

    /** The window on screen the user turned to last, wherever it stands; empty while they have not turned to any. */
    public Optional<PanelState> turnedTo() {
        return stack.reversed().stream().flatMap(id -> panel(id).stream()).filter(this::onScreen).findFirst();
    }

    /**
     * The windows a tab can be put into, the likeliest first: one of the {@link FixedViews} shows the instrument of its
     * window, so for it those that are linked alike or show the same. Then the one with the most tabs, then the one in front.
     */
    public List<PanelState> homes(PanelState from, String tab) {
        return homes(from, tab, selection(from.selectionGroup()).orElse(null));
    }

    /** @param shown what the window shows that has the tab now, or had it; null for nothing */
    List<PanelState> homes(PanelState from, String tab, Selection shown) {
        return fromBackToFront().reversed().stream().filter(panel -> panel.takes(from, tab))
                .sorted(Comparator.comparingInt((PanelState panel) -> strange(panel, from, shown)).thenComparingInt(panel -> -panel.tabNames().size())).toList();
    }

    private int strange(PanelState panel, PanelState from, Selection shown) {
        if (!(panel.settings() instanceof FixedViews) || panel.group() != null && panel.group().equals(from.group())) return 0;
        return shown != null && selection(panel.selectionGroup()).filter(other -> other.instrument().id().equals(shown.instrument().id())).isPresent() ? 1 : 2;
    }

    /**
     * The window lies in front from now on. No change of what any window shows, so the version stays: the event
     * that brings the window forward says it.
     */
    WorkspaceState withInFront(String panelId) {
        if (!stack.isEmpty() && stack.getLast().equals(panelId)) return this;
        List<String> updated = new ArrayList<>(stack);
        updated.remove(panelId);
        updated.add(panelId);
        return new WorkspaceState(perspectiveId, name, tools, selections, scopes, panels, updated, connection, version);
    }

    // ── Transitions (each bumps the version) ───────────────────

    WorkspaceState withSelection(String group, Selection selection) {
        Map<String, Selection> updated = new LinkedHashMap<>(selections);
        updated.put(group, selection);
        return new WorkspaceState(perspectiveId, name, tools, updated, scopes, panels, stack, connection, version + 1);
    }

    WorkspaceState withoutSelection(String group) {
        if (!selections.containsKey(group)) return this;
        Map<String, Selection> updated = new LinkedHashMap<>(selections);
        updated.remove(group);
        return new WorkspaceState(perspectiveId, name, tools, updated, scopes, panels, stack, connection, version + 1);
    }

    WorkspaceState withSelections(Map<String, Selection> updated) {
        return new WorkspaceState(perspectiveId, name, tools, updated, scopes, panels, stack, connection, version + 1);
    }

    WorkspaceState withScope(String group, MarketScope scope) {
        Map<String, MarketScope> updated = new LinkedHashMap<>(scopes);
        if (scope == null || scope.everything()) updated.remove(group);
        else updated.put(group, scope);
        return new WorkspaceState(perspectiveId, name, tools, selections, updated, panels, stack, connection, version + 1);
    }

    /** Selection a panel shows: its linked group's or its own. */
    public Optional<Selection> selectionOf(String panelId) {
        return panel(panelId).flatMap(panel -> selection(panel.selectionGroup()));
    }

    /** Selection a panel is about: the one it shows, but none while it is set to something else, see {@link PanelState#aboutInstrument}. */
    public Optional<Selection> subjectOf(String panelId) {
        return panel(panelId).filter(PanelState::aboutInstrument).flatMap(panel -> selection(panel.selectionGroup()));
    }

    /**
     * Selection a tab shows, also one that is not in front: its own, else what its group shows. For a tab that goes by the
     * other windows its own is what they showed before its window took the lead; without one it shows what they show.
     */
    public Optional<Selection> selectionOf(String panelId, String tabId) {
        return panel(panelId).flatMap(panel -> panel.selectionGroups(tabId).stream().flatMap(key -> selection(key).stream()).findFirst());
    }

    WorkspaceState withPanels(List<PanelState> updated) {
        return new WorkspaceState(perspectiveId, name, tools, selections, scopes, updated, stack, connection, version + 1);
    }

    WorkspaceState withPanel(PanelState updated) {
        List<PanelState> list = new ArrayList<>(panels);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).panelId().equals(updated.panelId())) list.set(i, updated);
        }
        return withPanels(list);
    }

    WorkspaceState withTools(ToolArrangement updated) {
        return new WorkspaceState(perspectiveId, name, updated, selections, scopes, panels, stack, connection, version + 1);
    }

    WorkspaceState withName(String updated) {
        return new WorkspaceState(perspectiveId, updated, tools, selections, scopes, panels, stack, connection, version + 1);
    }

    WorkspaceState withConnection(ConnectionState state) {
        return new WorkspaceState(perspectiveId, name, tools, selections, scopes, panels, stack, state, version + 1);
    }

    WorkspaceState withLayout(ToolArrangement newTools, Map<String, Selection> newSelections, List<PanelState> newPanels) {
        return new WorkspaceState(perspectiveId, name, newTools, newSelections, scopes, newPanels, stack, connection, version + 1);
    }
}
