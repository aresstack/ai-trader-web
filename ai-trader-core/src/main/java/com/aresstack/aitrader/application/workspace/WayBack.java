package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.workspace.UndoHistory.Step;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.*;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Looks at a command that takes something away before it runs, and afterwards says how to bring that back.
 * What the user did since then stays: a window whose old place is taken gets a new one, a changed setting
 * is kept.
 */
final class WayBack {
    /** Values that leave a list within a moment, e.g. five marked rows, are one step. */
    private static final long TOGETHER_MILLIS = 1500;

    private final Perspectives perspectives;
    private final Supplier<Workspace> about;
    private final Watchlists watchlists;
    private final Function<String, CentralWindows.Area> area;
    private final Consumer<WorkspaceCommand> run;
    private final Consumer<String> restore;
    private final Consumer<String> held;
    private Removal lastRemoval;

    /**
     * @param about   the workspace the command is about that is carried out now
     * @param area    the central area of a perspective, by its id
     * @param run     carries out a command at once
     * @param restore looks up what a perspective waits for, by its id
     * @param held    told that the plainly linked windows of a perspective show what they are given now, whichever window led them
     */
    WayBack(Perspectives perspectives, Supplier<Workspace> about, Watchlists watchlists, Function<String, CentralWindows.Area> area,
            Consumer<WorkspaceCommand> run, Consumer<String> restore, Consumer<String> held) {
        this.perspectives = perspectives;
        this.about = about;
        this.watchlists = watchlists;
        this.area = area;
        this.run = run;
        this.restore = restore;
        this.held = held;
    }

    /** @return to be asked for the step once the command has succeeded; it gives null when nothing was taken away */
    Supplier<Step> before(WorkspaceCommand command) {
        return switch (command) {
            case ClosePanel close when close.forgotten() -> () -> null;
            case ClosePanel close -> closing(about.get(), close.panelId());
            case CloseTab close -> closing(about.get(), close.panelId(), close.tabId());
            case TakeOutTab take -> moving(about.get(), take.panelId(), take.tab());
            case MoveTab move when move.panelId().equals(move.toPanelId()) -> reordering(about.get(), move.panelId(), move.tab());
            case MoveTab move -> moving(about.get(), move.panelId(), move.tab());
            case ArrangeWindows ignored -> rearranging(about.get(), "Fenster neu angeordnet");
            case ResetPerspective reset -> perspectives.workspace(reset.perspectiveId())
                    .map(workspace -> rearranging(workspace, "Anordnung von „" + workspace.state().name() + "“ zurückgesetzt")).orElse(() -> null);
            case ClosePerspective close -> closing(close.perspectiveId());
            case RemoveFromWatchlist remove -> removing(remove);
            case MoveWatchlistEntries move -> moving(move);
            case AddManyToWatchlist add -> adding(add);
            case DeleteWatchlist delete -> deleting(delete.watchlistId());
            default -> () -> null;
        };
    }

    // ── Windows ────────────────────────────────────────────────

    private Supplier<Step> closing(Workspace workspace, String panelId) {
        WorkspaceState before = workspace.state();
        PanelState gone = before.panel(panelId).orElse(null);
        if (gone == null) return () -> null;
        String shown = named(before.subjectOf(panelId));
        Map<String, SelectionReference> awaited = new LinkedHashMap<>(perspectives.pendingSelections(before.perspectiveId()));
        awaited.keySet().removeIf(key -> !PanelState.belongsTo(panelId, key));
        return () -> {
            WorkspaceState after = workspace.state();
            return new Step(gone.label() + shown + " geschlossen", () -> {
                if (!change(workspace, current -> current.panel(panelId).isPresent() ? Workspace.Transition.unchanged(current)
                        : reopened(current, before, after, gone))) return false;
                awaitAgain(before.perspectiveId(), awaited);
                if (before.inCenter(panelId) && !gone.minimized()) run.accept(new FocusPanel(panelId));
                return true;
            });
        };
    }

    /** What was still waited for when it was closed, e.g. before the login. */
    private void awaitAgain(String perspectiveId, Map<String, SelectionReference> references) {
        if (references.isEmpty()) return;
        references.forEach((key, reference) -> perspectives.awaitSelection(perspectiveId, key, reference));
        restore.accept(perspectiveId);
    }

    private static String named(Optional<Selection> shown) {
        return shown.map(selection -> " „" + selection.instrument().name() + "“").orElse("");
    }

    /** A tab comes back to its place with what it showed, and to the front if it was there. */
    private Supplier<Step> closing(Workspace workspace, String panelId, String tabId) {
        WorkspaceState before = workspace.state();
        PanelState window = before.panel(panelId).orElse(null);
        PanelTab gone = window == null ? null : window.tab(tabId).orElse(null);
        if (gone == null) return () -> null;
        String key = PanelState.tabGroup(panelId, tabId);
        boolean own = gone.colour().isEmpty(), front = tabId.equals(window.tab());
        Optional<SelectionReference> awaited = perspectives.awaited(before, window, tabId);
        Optional<Selection> shown = awaited.isPresent() ? Optional.empty() : before.selectionOf(panelId, tabId);
        String name = named(before, window, tabId);
        return () -> new Step("Reiter" + name + " geschlossen", () -> {
            if (!change(workspace, current -> {
                PanelState now = current.panel(panelId).orElse(null);
                if (now == null || now.tab(tabId).isPresent()) return Workspace.Transition.unchanged(current);
                List<PanelTab> tabs = new ArrayList<>(now.tabs());
                tabs.add(Math.min(window.tabs().indexOf(gone), tabs.size()), gone);
                PanelState back = now.withTabs(tabs, now.tab());
                WorkspaceState next = (own && shown.isPresent() ? current.withSelection(key, shown.get()) : current).withPanel(back);
                return new Workspace.Transition(next, List.of(new PanelConfigured(next.version(), back)));
            })) return false;
            awaitAgain(before.perspectiveId(), own ? awaited.map(reference -> Map.of(key, reference)).orElse(Map.of()) : Map.of());
            if (front) run.accept(new ShowTab(panelId, tabId));
            return true;
        });
    }

    /** A tab as the user knows it: a view by its name, any other one by what it shows. */
    private String named(WorkspaceState state, PanelState window, String tab) {
        if (window.settings() instanceof FixedViews views) return " „" + views.label(tab) + "“";
        return perspectives.awaited(state, window, tab).map(reference -> " „" + reference.instrumentName() + "“").orElseGet(() -> named(state.selectionOf(window.panelId(), tab)));
    }

    /** A tab that went past its neighbours returns to its place among them. */
    private Supplier<Step> reordering(Workspace workspace, String panelId, String tab) {
        WorkspaceState before = workspace.state();
        PanelState then = before.panel(panelId).filter(window -> window.tabNames().contains(tab)).orElse(null);
        if (then == null) return () -> null;
        String what = "Reiter" + named(before, then, tab) + " verschoben";
        return () -> workspace.state().panel(panelId).filter(put -> !put.tabNames().equals(then.tabNames())).map(put -> new Step(what, () -> change(workspace, current -> {
            PanelState now = current.panel(panelId).filter(window -> window.tabNames().contains(tab)).orElse(null);
            PanelState back = now == null ? null : TabMoves.ordered(now, tab, then.tabNames().indexOf(tab));
            if (now == null || back.equals(now)) return Workspace.Transition.unchanged(current);
            WorkspaceState next = current.withPanel(back);
            return new Workspace.Transition(next, List.of(new PanelConfigured(next.version(), back)));
        }))).orElse(null);
    }

    /** A tab that left its window goes back into it. A window that was made for it closes, one that it left empty opens again. */
    private Supplier<Step> moving(Workspace workspace, String panelId, String tab) {
        WorkspaceState state = workspace.state();
        PanelState from = state.panel(panelId).filter(window -> window.tabNames().contains(tab)).orElse(null);
        if (from == null) return () -> null;
        String perspective = state.perspectiveId(), name = named(state, from, tab);
        TabMoves.Kept before = new TabMoves.Kept(state, perspectives.pendingSelections(perspective));
        return () -> {
            TabMoves.Kept after = new TabMoves.Kept(workspace.state(), perspectives.pendingSelections(perspective));
            // The window with a tab in front that it did not have.
            PanelState holder = after.state().panels().stream().filter(panel -> panel.kind() == from.kind() && !panel.panelId().equals(panelId)
                    && !state.panel(panel.panelId()).map(PanelState::tabNames).orElse(List.of()).contains(panel.frontTab())).reduce((first, last) -> last).orElse(null);
            if (holder == null) return null;
            String what = "Reiter" + name + (state.panel(holder.panelId()).isEmpty() ? " herausgelöst" : " in ein anderes Fenster gelegt");
            return new Step(what, () -> putBack(workspace, before, after, panelId, tab, holder.panelId(), holder.frontTab()));
        };
    }

    private boolean putBack(Workspace workspace, TabMoves.Kept before, TabMoves.Kept after, String panelId, String tab, String holder, String name) {
        String perspective = before.state().perspectiveId();
        Map<String, SelectionReference> waiting = perspectives.pendingSelections(perspective);
        Function<WorkspaceState, Optional<TabMoves.Return>> way = current -> TabMoves.back(before, after, new TabMoves.Kept(current, waiting), panelId, tab, holder, name);
        if (way.apply(workspace.state()).isEmpty()) return false;
        // The window that led may go, and none takes its place because of that. Told first, so that no other command believes it.
        held.accept(perspective);
        List<TabMoves.Return> done = new ArrayList<>();
        if (!change(workspace, current -> way.apply(current).map(back -> {
            done.add(back);
            return returned(current, before.state(), after.state(), back, tab, name);
        }).orElseGet(() -> Workspace.Transition.unchanged(current)))) return false;
        if (perspectives.changePendingSelections(perspective, pending -> done.getFirst().carried(pending, before.waiting()))) restore.accept(perspective);
        workspace.state().panel(panelId).filter(workspace.state()::onScreen).ifPresent(home -> run.accept(new FocusPanel(panelId)));
        return true;
    }

    private Workspace.Transition returned(WorkspaceState current, WorkspaceState before, WorkspaceState after, TabMoves.Return back, String tab, String name) {
        PanelState home = back.home(), holder = back.holder(), rest = back.rest();
        String shared = WorkspaceState.FOCUS_GROUP;
        boolean opens = current.panel(home.panelId()).isEmpty(), closes = rest == null;
        // Nothing moved since: only the window goes that was made for the tab.
        boolean still = CentralWindows.places(current).equals(CentralWindows.places(after)) && current.tools().equals(after.tools())
                && !(closes && before.panel(holder.panelId()).isPresent());
        WorkspaceState next = current.withSelections(back.carried(current.selections(), before.selections()));
        List<WorkspaceEvent> events = new ArrayList<>(List.of(new TabMoved(next.version(), holder.panelId(), name, home.panelId(), tab)));
        if (!opens) {
            next = next.withPanel(home);
            events.add(new PanelConfigured(next.version(), home));
        }
        if (!closes) {
            next = next.withPanel(rest);
            events.add(new PanelConfigured(next.version(), rest));
        } else {
            next = next.withPanels(next.panels().stream().filter(panel -> !panel.panelId().equals(holder.panelId())).toList());
            events.add(new PanelClosed(next.version(), holder.panelId()));
        }
        Selection plain = next.selection(shared).orElse(null);
        if (plain != null && !plain.equals(current.selection(shared).orElse(null))) events.add(new InstrumentSelected(next.version(), shared, plain, home.panelId()));
        if (closes && !still) next = CentralWindows.leave(next, holder, area.apply(current.perspectiveId()), events);
        if (opens) next = opened(next, before, home, still, events);
        return new Workspace.Transition(still ? standing(next, before, after, events) : next, events);
    }

    /**
     * Every window stands where it stood, in the middle and at the sides, where the same ones are open. One that came out of
     * the status bar for the tab goes back there.
     */
    private static WorkspaceState standing(WorkspaceState current, WorkspaceState before, WorkspaceState after, List<WorkspaceEvent> events) {
        WorkspaceState next = CentralWindows.asBefore(current, before, after, events);
        for (PanelState then : before.panels()) {
            PanelState now = next.panel(then.panelId()).orElse(null);
            if (now == null || !then.minimized() || now.minimized() || after.panel(then.panelId()).filter(PanelState::minimized).isPresent()) continue;
            next = next.withPanel(now.withMinimized(true));
            events.add(new PanelMinimized(next.version(), now.withMinimized(true)));
        }
        if (next.tools().equals(before.tools())) return next;
        next = next.withTools(before.tools());
        events.add(new ToolsChanged(next.version(), next.tools()));
        return next;
    }

    private Workspace.Transition reopened(WorkspaceState current, WorkspaceState before, WorkspaceState after, PanelState gone) {
        List<WorkspaceEvent> events = new ArrayList<>();
        Map<String, Selection> selections = new LinkedHashMap<>(current.selections());
        keptBy(before, gone.panelId()).forEach(selections::put);
        WorkspaceState next = TabMoves.takenBack(current.withSelections(selections), before, after, gone, events);
        return new Workspace.Transition(opened(next, before, gone, CentralWindows.places(current).equals(CentralWindows.places(after)), events), events);
    }

    /**
     * A window that was there before opens again, at its former place among the others.
     *
     * @param still whether nothing moved since it was closed, so that its place is there for it
     */
    private WorkspaceState opened(WorkspaceState current, WorkspaceState before, PanelState back, boolean still, List<WorkspaceEvent> events) {
        String id = back.panelId();
        List<PanelState> panels = new ArrayList<>(current.panels());
        panels.add(Math.min(before.panels().stream().map(PanelState::panelId).toList().indexOf(id), panels.size()), back);
        WorkspaceState next = current.withPanels(panels);
        if (!before.inCenter(id)) {
            String slot = before.placement(id);
            next = next.withTools(next.tools().placed(id, slot, before.tools().order().get(slot).indexOf(id)));
            if (before.tools().isOpen(id)) next = next.withTools(next.tools().withOpen(id, true));
            events.add(new PanelOpened(next.version(), back));
            events.add(new ToolsChanged(next.version(), next.tools()));
            return next;
        }
        events.add(new PanelOpened(next.version(), back));
        if (!still) return CentralWindows.bringBack(next, id, area.apply(current.perspectiveId()), events);
        // One that fills the area since then would cover it. In front of one that did so before, it stands as it did.
        Predicate<String> filled = panelId -> before.panel(panelId).filter(PanelState::maximized).isPresent();
        if (!back.minimized() && !back.undocked()) next = CentralWindows.withoutMaximized(next, filled, events);
        // The neighbours hand back the room they had taken over.
        for (PanelState then : before.panels()) {
            PanelState now = next.panel(then.panelId()).orElse(null);
            if (now == null || Objects.equals(now.bounds(), then.bounds())) continue;
            next = next.withPanel(now.withBounds(then.bounds()));
            events.add(new PanelMoved(next.version(), now.withBounds(then.bounds())));
        }
        return next;
    }

    /** What a window and its tabs had for themselves. */
    private static Map<String, Selection> keptBy(WorkspaceState state, String panelId) {
        Map<String, Selection> kept = new LinkedHashMap<>(state.selections());
        kept.keySet().removeIf(key -> !PanelState.belongsTo(panelId, key));
        return kept;
    }

    /** For a command that gives many windows another place at once, or exchanges them. */
    private Supplier<Step> rearranging(Workspace workspace, String what) {
        WorkspaceState before = workspace.state();
        return () -> {
            WorkspaceState after = workspace.state();
            boolean nothing = after.panels().equals(before.panels()) && after.tools().equals(before.tools());
            return nothing ? null : new Step(what, () -> change(workspace, current -> arrangedAs(before, after, current)));
        };
    }

    /** Every window where it stood before. One closed since then stays closed, one opened since then finds a new place. */
    private Workspace.Transition arrangedAs(WorkspaceState before, WorkspaceState after, WorkspaceState current) {
        ToolArrangement tools = before.tools();
        Map<String, Selection> selections = new LinkedHashMap<>(current.selections());
        List<PanelState> panels = new ArrayList<>();
        for (PanelState then : before.panels()) {
            String id = then.panelId();
            Optional<PanelState> now = current.panel(id), put = after.panel(id);
            if (now.isEmpty() && put.isPresent()) {
                tools = tools.without(id);
                continue;
            }
            // Tabs the user opened, closed, linked or turned over since stay as they are now.
            boolean turned = now.isPresent() && put.isPresent()
                    && !(now.get().tabs().equals(put.get().tabs()) && Objects.equals(now.get().tab(), put.get().tab()));
            if (!turned) keptBy(before, id).forEach(selections::putIfAbsent);
            panels.add(now.map(panel -> {
                boolean relinked = put.isPresent() && !Objects.equals(put.get().group(), panel.group());
                PanelState back = then.withSettings(settings(then, put.orElse(null), panel)).withUndocked(panel.undocked());
                return (turned ? back.withTabsOf(panel) : back).withGroup(relinked || turned ? panel.group() : then.group());
            }).orElse(then));
        }
        for (PanelState panel : current.panels()) {
            String id = panel.panelId();
            if (before.panel(id).isPresent()) continue;
            if (after.panel(id).isPresent()) {
                selections.keySet().removeIf(key -> PanelState.belongsTo(id, key));
            } else if (current.inCenter(id)) {
                panels.add(panel.withBounds(null));
            } else {
                panels.add(panel);
                tools = tools.withTool(id, current.placement(id));
            }
        }
        WorkspaceState next = current.withLayout(tools, selections, panels);
        List<WorkspaceEvent> events = new ArrayList<>();
        events.add(new LayoutReplaced(next.version(), next));
        return new Workspace.Transition(CentralWindows.placeNew(next, area.apply(current.perspectiveId()), events), events);
    }

    /** The settings a window has now, with the views it had then; if the user took some out or put some in since, those stay. */
    private static PanelSettings settings(PanelState then, PanelState put, PanelState now) {
        return put != null && put.tabNames().equals(now.tabNames()) && now.settings() instanceof FixedViews views ? views.withViews(then.tabNames(), views.view()) : now.settings();
    }

    /** Changes a perspective that is still open, and shows it; false when there was nothing left to change. */
    private boolean change(Workspace workspace, Function<WorkspaceState, Workspace.Transition> transition) {
        WorkspaceState now = workspace.state();
        if (perspectives.workspace(now.perspectiveId()).orElse(null) != workspace) return false;
        if (workspace.update(transition).version() == now.version()) return false;
        perspectives.activate(now.perspectiveId());
        return true;
    }

    // ── Perspectives ───────────────────────────────────────────

    private Supplier<Step> closing(String perspectiveId) {
        Workspace workspace = perspectives.workspace(perspectiveId).orElse(null);
        if (workspace == null) return () -> null;
        int index = perspectives.ids().indexOf(perspectiveId);
        return () -> new Step("Perspektive „" + workspace.state().name() + "“ geschlossen", () -> {
            perspectives.reopen(workspace, index);
            return true;
        });
    }

    // ── Watchlists ─────────────────────────────────────────────

    /** A value that left a list, with all entries the list had before. */
    private record Gone(WatchlistEntry entry, List<WatchlistEntry> before) { }

    /** Values that left one list together. */
    private static final class Removal {
        final String listId;
        final List<Gone> gone = new ArrayList<>();
        long at;

        Removal(String listId) {
            this.listId = listId;
        }
    }

    private Supplier<Step> removing(RemoveFromWatchlist command) {
        if (watchlists == null) return () -> null;
        Watchlist list = watchlists.target(command.watchlistId());
        int index = position(list.entries(), new ListingId(command.listingId()));
        if (index < 0) return () -> null;
        Gone gone = new Gone(list.entries().get(index), list.entries());
        return () -> {
            synchronized (this) {
                long now = System.currentTimeMillis();
                if (lastRemoval == null || !lastRemoval.listId.equals(list.id()) || now - lastRemoval.at > TOGETHER_MILLIS) {
                    lastRemoval = new Removal(list.id());
                }
                Removal removal = lastRemoval;
                removal.gone.add(gone);
                removal.at = now;
                String what = removal.gone.size() == 1 ? "„" + gone.entry().instrumentName() + "“" : removal.gone.size() + " Werte";
                return new Step(what + " aus „" + list.name() + "“ entfernt", () -> putBack(removal), removal);
            }
        };
    }

    private boolean putBack(Removal removal) {
        List<Gone> gone;
        synchronized (this) {
            gone = List.copyOf(removal.gone);
            if (lastRemoval == removal) lastRemoval = null;
        }
        if (watchlists.find(removal.listId).isEmpty()) return false;
        watchlists.update(removal.listId, list -> withBack(list, gone));
        return true;
    }

    private static Watchlist withBack(Watchlist list, List<Gone> gone) {
        List<WatchlistEntry> entries = new ArrayList<>(list.entries());
        for (int i = gone.size() - 1; i >= 0; i--) insert(entries, gone.get(i));
        return list.withEntries(entries);
    }

    /** Many values at once are as much work to take off as to put on; a list that was made for them goes with them. */
    private Supplier<Step> adding(AddManyToWatchlist command) {
        if (watchlists == null) return () -> null;
        String id = command.watchlistId();
        Set<ListingId> before = watchlists.find(id).map(list -> list.entries().stream().map(entry -> entry.listing().id()).collect(Collectors.toSet())).orElse(null);
        return () -> {
            Watchlist list = watchlists.find(id).orElse(null);
            if (list == null) return null;
            List<WatchlistEntry> added = list.entries().stream().filter(entry -> before == null || !before.contains(entry.listing().id())).toList();
            if (before != null && added.isEmpty()) return null;
            int count = added.size();
            String what = before == null ? "„" + list.name() + "“" + (count == 0 ? "" : count == 1 ? " mit einem Wert" : " mit " + count + " Werten") + " angelegt"
                    : (count == 1 ? "„" + added.getFirst().instrumentName() + "“" : count + " Werte") + " zu „" + list.name() + "“ hinzugefügt";
            Set<ListingId> ids = added.stream().map(entry -> entry.listing().id()).collect(Collectors.toSet());
            return new Step(what, () -> {
                Watchlist now = watchlists.find(id).orElse(null);
                if (now == null) return false;
                if (before == null && now.entries().stream().allMatch(entry -> ids.contains(entry.listing().id()))) watchlists.delete(id);
                else watchlists.update(id, current -> current.withEntries(current.entries().stream().filter(entry -> !ids.contains(entry.listing().id())).toList()));
                return true;
            });
        };
    }

    /** Values that went to another list, into another group or only past their neighbours. */
    private Supplier<Step> moving(MoveWatchlistEntries command) {
        if (watchlists == null) return () -> null;
        Watchlist from = watchlists.target(command.fromId()), to = watchlists.target(command.toId());
        List<Gone> gone = from.entries().stream().filter(entry -> command.listingIds().contains(entry.listing().id().value()))
                .map(entry -> new Gone(entry, from.entries())).toList();
        if (gone.isEmpty()) return () -> null;
        Set<ListingId> ids = new HashSet<>(gone.stream().map(each -> each.entry().listing().id()).toList());
        String what = gone.size() == 1 ? "„" + gone.getFirst().entry().instrumentName() + "“" : gone.size() + " Werte";
        if (from.id().equals(to.id())) {
            return () -> {
                List<WatchlistEntry> now = watchlists.target(from.id()).entries();
                if (now.equals(from.entries())) return null;
                String group = command.place() == null ? "" : command.place().group();
                boolean regrouped = gone.stream().anyMatch(each -> !each.entry().group().equals(group));
                String where = !regrouped ? " in der Reihenfolge verschoben" : group.isEmpty() ? " aus der Gruppe genommen" : " in die Gruppe „" + group + "“ verschoben";
                return new Step(what + where, () -> {
                    if (watchlists.find(from.id()).isEmpty()) return false;
                    watchlists.update(from.id(), list -> withBack(list.withEntries(list.entries().stream().filter(entry -> !ids.contains(entry.listing().id())).toList()),
                            gone.stream().filter(each -> position(list.entries(), each.entry().listing().id()) >= 0).toList()));
                    return true;
                });
            };
        }
        // What had been on the other list before stays there, and returns to where it stood.
        List<Gone> there = gone.stream().flatMap(each -> to.entriesOf(each.entry().listing().instrumentId(), each.entry().isin()).stream()).distinct()
                .map(entry -> new Gone(entry, to.entries())).toList();
        return () -> new Step(what + " nach „" + to.name() + "“ verschoben", () -> {
            if (watchlists.find(from.id()).isEmpty()) return false;
            if (watchlists.find(to.id()).isPresent()) watchlists.update(to.id(), list -> {
                Set<ListingId> leaving = new HashSet<>(ids);
                there.forEach(each -> leaving.add(each.entry().listing().id()));
                return withBack(list.withEntries(list.entries().stream().filter(entry -> !leaving.contains(entry.listing().id())).toList()),
                        there.stream().filter(each -> position(list.entries(), each.entry().listing().id()) >= 0).toList());
            });
            watchlists.update(from.id(), list -> withBack(list, gone));
            return true;
        });
    }

    /** Behind the nearest of its former neighbours that is still there. */
    private static void insert(List<WatchlistEntry> entries, Gone gone) {
        ListingId id = gone.entry().listing().id();
        if (position(entries, id) >= 0) return;
        int place = 0;
        for (int i = position(gone.before(), id) - 1; i >= 0 && place == 0; i--) {
            place = position(entries, gone.before().get(i).listing().id()) + 1;
        }
        entries.add(place, gone.entry());
    }

    private static int position(List<WatchlistEntry> entries, ListingId id) {
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).listing().id().equals(id)) return i;
        return -1;
    }

    private Supplier<Step> deleting(String watchlistId) {
        if (watchlists == null) return () -> null;
        List<Watchlist> before = watchlists.all();
        List<String> ids = before.stream().map(Watchlist::id).toList();
        int index = ids.indexOf(watchlistId);
        if (index < 0) return () -> null;
        return () -> new Step("Watchlist „" + before.get(index).name() + "“ gelöscht", () -> {
            if (watchlists.find(watchlistId).isPresent()) return false;
            watchlists.insert(before.get(index), index);
            // In place of the only list a new empty one had been made; nobody asked for that.
            if (before.size() == 1) watchlists.all().stream().filter(list -> !ids.contains(list.id()) && list.entries().isEmpty()
                    && list.name().equals(Watchlists.DEFAULT_NAME)).findFirst().ifPresent(list -> watchlists.delete(list.id()));
            return true;
        });
    }
}
