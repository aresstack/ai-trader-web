package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.InstrumentSelected;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.PanelClosed;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.PanelConfigured;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.PanelOpened;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.TabMoved;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.ToolsChanged;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Takes tabs out of their window, puts them into another one or to another place in their row. It knows them by their names
 * only ({@link PanelState#tabNames()}), so it holds for every window that has tabs of either kind:
 *
 * <ul>
 * <li>One of the {@link FixedViews} of a window shows the instrument of the window it stands in. A window that is made for it
 *     begins with the instrument and the link of the old one. A closed window hands its views to those that lack them, so
 *     every view stands somewhere as long as there is a window of the kind.</li>
 * <li>A {@link PanelTab} takes its instrument and its chain along. Closing its window closes it.</li>
 * </ul>
 *
 * <p>No tab changes what it shows because another one has gone. Windows with a plain chain all show the same, though. So such
 * a chain is crossed out where the tab taken out and the one left in front show different instruments: whoever takes a tab
 * out wants to see both.
 */
final class TabMoves {
    private static final int REMEMBERED = 20;

    /**
     * A window that was made for a tab.
     *
     * @param from   the window the tab came from
     * @param before all windows just before
     * @param after  all windows as soon as they had made room for it
     */
    private record Made(String from, WorkspaceState before, WorkspaceState after) { }

    private final Perspectives perspectives;
    private final ActiveWindows activeWindows;
    private final Function<String, CentralWindows.Area> area;
    private final BiConsumer<String, String> claim;
    private final BiConsumer<String, Predicate<String>> restore;
    /** The last windows that were made for a tab, by their ids. */
    private final Map<String, Made> made = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Made> eldest) {
            return size() > REMEMBERED;
        }
    });

    /**
     * @param area    the central area of a perspective, by its id
     * @param claim   whoever is still looking something up for this selection key of a perspective comes too late
     * @param restore looks up what a perspective waits for under these selection keys
     */
    TabMoves(Perspectives perspectives, ActiveWindows activeWindows, Function<String, CentralWindows.Area> area,
             BiConsumer<String, String> claim, BiConsumer<String, Predicate<String>> restore) {
        this.perspectives = perspectives;
        this.activeWindows = activeWindows;
        this.area = area;
        this.claim = claim;
        this.restore = restore;
    }

    /**
     * Why a tab cannot leave its place; null when it can.
     *
     * @param toPanelId the window it is to go to; null for one of its own
     */
    static String refusal(WorkspaceState state, String panelId, String tab, String toPanelId) {
        PanelState from = state.panel(panelId).orElse(null), to = toPanelId == null ? null : state.panel(toPanelId).orElse(null);
        if (from == null) return "Fenster nicht gefunden: " + panelId;
        if (from.tabNames().isEmpty()) return "Dieses Fenster hat keine Reiter.";
        if (!from.tabNames().contains(tab)) return "Reiter nicht gefunden: " + tab;
        if (toPanelId == null) return from.tabNames().size() > 1 ? null : "Der einzige Reiter hat schon ein eigenes Fenster.";
        if (to == null) return "Fenster nicht gefunden: " + toPanelId;
        return to == from || to.takes(from, tab) ? null : "Der Reiter passt nicht in dieses Fenster.";
    }

    // ── From one window to another ─────────────────────────────

    /**
     * A tab on its way.
     *
     * @param from    the window it leaves
     * @param left    the same afterwards; null when it has no other tab
     * @param to      the window it goes to; null for one that is made for it
     * @param filled  the same afterwards, with the tab in front
     * @param keys    where what the windows and their tabs have for themselves is kept afterwards, and where it was
     * @param brought where that is kept which the tab brings to all plainly linked windows; null when it goes by them
     */
    private record Move(PanelState from, String tab, PanelState left, PanelState to, PanelState filled, Map<String, String> keys, String brought) {
        /** @see TabKeys */
        <T> Map<String, T> carried(Map<String, T> kept, List<PanelState> panels) {
            Map<String, T> result = TabKeys.without(TabKeys.without(kept, from.panelId()), filled.panelId());
            keys.forEach((there, here) -> Optional.ofNullable(kept.get(here)).ifPresent(value -> result.put(there, value)));
            T value = brought == null ? null : kept.get(brought);
            if (value == null || value.equals(result.get(WorkspaceState.FOCUS_GROUP))) return result;
            T usual = result.put(WorkspaceState.FOCUS_GROUP, value);
            return TabKeys.followed(result, panels, usual, filled.panelId());
        }
    }

    /** What is kept under the selection keys of a perspective at one moment: instruments, and stored ones it still waits for. */
    record Kept(WorkspaceState state, Map<String, SelectionReference> waiting) {
        boolean has(String key) {
            return state.selection(key).isPresent() || waiting.containsKey(key);
        }

        /** The id of the instrument; null for none. */
        String instrument(String key) {
            return state.selection(key).map(selection -> selection.instrument().id())
                    .or(() -> Optional.ofNullable(waiting.get(key)).map(SelectionReference::instrumentId)).orElse(null);
        }

        /** Where a tab has the instrument from that it shows. */
        Optional<String> key(PanelState window, String tab) {
            return window.selectionGroups(tab).stream().filter(this::has).findFirst();
        }

        String shown(PanelState window, String tab) {
            return key(window, tab).map(this::instrument).orElse(null);
        }
    }

    /**
     * @param toPanelId the window the tab goes to; the id of a new one is not taken yet
     * @param place     where a new window goes
     */
    WorkspaceState move(Workspace workspace, String panelId, String tab, String toPanelId, int index, WindowPlace place) {
        WorkspaceState state = workspace.state();
        String perspective = state.perspectiveId();
        Map<String, SelectionReference> waiting = perspectives.pendingSelections(perspective);
        // Told first, so that no other command takes the window behind these for the one that leads now.
        plan(state, waiting, panelId, tab, toPanelId, index).ifPresent(move -> tell(perspective, move));
        Move[] done = new Move[1];
        WorkspaceState[] before = new WorkspaceState[1];
        WorkspaceState next = workspace.update(current -> {
            Move move = plan(current, waiting, panelId, tab, toPanelId, index).orElse(null);
            if (move == null) return Workspace.Transition.unchanged(current);
            done[0] = move;
            before[0] = current;
            if (!move.from().tabs().isEmpty()) {
                claim.accept(perspective, PanelState.tabGroup(panelId, tab));
                for (String window : List.of(panelId, toPanelId)) claim.accept(perspective, PanelState.ownGroup(window));
                if (move.brought() != null) claim.accept(perspective, WorkspaceState.FOCUS_GROUP);
            }
            return moved(current, waiting, move, place, area.apply(perspective));
        });
        if (done[0] != null && done[0].to() == null) made.put(toPanelId, new Made(panelId, before[0], next));
        if (done[0] == null || !perspectives.changePendingSelections(perspective, pending -> done[0].carried(pending, next.panels()))) return next;
        // The name of what is waited for is known already; whoever writes it asks again.
        workspace.update(current -> new Workspace.Transition(current, Stream.of(panelId, toPanelId).flatMap(id -> current.panel(id).stream())
                .<WorkspaceEvent>map(window -> new PanelConfigured(current.version(), window)).toList()));
        restore.accept(perspective, key -> key.equals(WorkspaceState.FOCUS_GROUP) || PanelState.belongsTo(panelId, key) || PanelState.belongsTo(toPanelId, key));
        return next;
    }

    /** Where the new window would stand in the middle; empty when it goes elsewhere or the tab has to stay. */
    Optional<PanelBounds> preview(WorkspaceState state, String panelId, String tab, WindowPlace place) {
        Map<String, SelectionReference> waiting = perspectives.pendingSelections(state.perspectiveId());
        String id = "";
        return plan(state, waiting, panelId, tab, id, -1)
                .flatMap(move -> moved(state, waiting, move, place, area.apply(state.perspectiveId())).next().panel(id)).flatMap(PanelState::boundsIfPlaced);
    }

    /** No window takes the lead because of this but the one of the tab. */
    private void tell(String perspective, Move move) {
        if (move.brought() != null) activeWindows.brought(perspective);
        for (PanelState window : new PanelState[]{move.filled(), move.left()}) {
            if (window != null && window.followsFocus()) activeWindows.follows(perspective, window.panelId());
        }
    }

    private static Optional<Move> plan(WorkspaceState state, Map<String, SelectionReference> waiting, String panelId, String tab, String toPanelId, int index) {
        PanelState to = state.panel(toPanelId).orElse(null);
        if (toPanelId.equals(panelId) || refusal(state, panelId, tab, to == null ? null : toPanelId) != null) return Optional.empty();
        PanelState from = state.panel(panelId).orElseThrow();
        PanelState opened = new PanelState(toPanelId, from.kind(), from.group(), from.settings(), state.panels().stream().mapToInt(PanelState::row).max().orElse(-1) + 1, 0, false);
        return Optional.of(from.settings() instanceof FixedViews views ? ofView(from, views, tab, to, opened, index) : ofTab(new Kept(state, waiting), from, tab, to, opened, index));
    }

    private static Move ofView(PanelState from, FixedViews views, String view, PanelState to, PanelState opened, int index) {
        PanelState left = views.views().size() == 1 ? null : from.withSettings(without(views, view));
        PanelState filled = to == null ? opened.withSettings(views.withViews(List.of(view), view))
                : to.settings() instanceof FixedViews there ? to.withSettings(there.withViews(there.viewsWith(view, index), view)) : to;
        String own = PanelState.ownGroup(from.panelId()), its = PanelState.ownGroup(filled.panelId());
        Map<String, String> keys = new HashMap<>(Map.of(its, to == null ? own : its));
        if (left != null) keys.put(own, own);
        return new Move(from, view, left, to, filled, keys, null);
    }

    private static Move ofTab(Kept kept, PanelState from, String id, PanelState to, PanelState opened, int index) {
        PanelTab tab = from.tab(id).orElseThrow();
        List<PanelTab> rest = new ArrayList<>(from.tabs());
        int at = rest.indexOf(tab);
        rest.remove(at);
        String front = rest.isEmpty() ? null : id.equals(from.tab()) ? rest.get(Math.min(at, rest.size() - 1)).id() : from.tab();
        // The plainly linked windows show from now on what the tab shows: it goes by them, or its window leads them.
        String shown = kept.shown(from, id), linked = shown == null ? kept.instrument(WorkspaceState.FOCUS_GROUP) : shown;
        rest.replaceAll(each -> each.followsFocus() && (each.id().equals(front) || kept.has(from.ownGroupOf(each.id())))
                && differ(kept.shown(from, each.id()), linked) ? each.withGroup(null) : each);
        boolean apart = tab.followsFocus() && front != null && differ(shown, kept.shown(from, front));
        String name = to != null && to.tab(id).isPresent() ? unused(to) : id;
        PanelTab moved = new PanelTab(name, apart ? null : tab.group());
        List<PanelTab> tabs = new ArrayList<>(to == null ? List.of() : to.tabs());
        tabs.add(index < 0 ? tabs.size() : Math.min(index, tabs.size()), moved);
        PanelState left = rest.isEmpty() ? null : from.withTabs(rest, front), filled = (to == null ? opened : to).withTabs(tabs, name);
        Map<String, String> keys = new HashMap<>();
        rest.forEach(each -> carry(keys, kept, from, each.id(), left, each.id()));
        if (to != null) to.tabs().forEach(each -> carry(keys, kept, to, each.id(), filled, each.id()));
        carry(keys, kept, from, id, filled, name);
        String own = from.ownGroupOf(id);
        return new Move(from, id, left, to, filled, keys, moved.followsFocus() && kept.has(own) ? own : null);
    }

    /** What a tab has for itself goes along; one that is unlinked has what it shows, also when it has only just been crossed out. */
    private static void carry(Map<String, String> keys, Kept kept, PanelState before, String tab, PanelState after, String name) {
        boolean linked = after.tab(name).orElseThrow().linked();
        // In front of its window a linked tab has nothing beside what its group shows.
        if (linked && name.equals(after.tab())) return;
        (linked ? Optional.of(before.ownGroupOf(tab)) : kept.key(before, tab)).ifPresent(key -> keys.put(after.ownGroupOf(name), key));
    }

    private static boolean differ(String instrument, String other) {
        return instrument != null && other != null && !instrument.equals(other);
    }

    /** A name for a tab whose own is taken in this window. */
    private static String unused(PanelState window) {
        int number = window.tabs().size() + 1;
        while (window.tab(Integer.toString(number)).isPresent()) number++;
        return Integer.toString(number);
    }

    private Workspace.Transition moved(WorkspaceState current, Map<String, SelectionReference> waiting, Move move, WindowPlace place, CentralWindows.Area area) {
        // One that comes out of a window beside the main window stays with it, unless it is told where to go.
        boolean outside = move.to() == null && (place instanceof WindowPlace.Outside || place instanceof WindowPlace.Free && move.from().undocked());
        PanelState from = move.from(), left = move.left(), filled = !outside ? move.filled()
                : move.filled().withUndocked(true).withOutside(place instanceof WindowPlace.Outside there ? there.place() : null);
        String id = filled.panelId(), shared = WorkspaceState.FOCUS_GROUP;
        List<PanelState> panels = new ArrayList<>(current.panels());
        if (left == null) panels.remove(from);
        else panels.set(panels.indexOf(from), left);
        if (move.to() == null) panels.add(filled);
        else panels.set(panels.indexOf(move.to()), filled);
        Map<String, Selection> selections = new HashMap<>(move.carried(current.selections(), panels));
        SelectionReference awaited = move.brought() == null || current.selection(move.brought()).isPresent() ? null : waiting.get(move.brought());
        // It brings something that is not looked up yet: from now on the linked windows wait for it too.
        if (awaited != null && current.selection(shared).filter(plain -> !plain.instrument().id().equals(awaited.instrumentId())).isPresent()) selections.remove(shared);
        WorkspaceState next = current.withSelections(selections).withPanels(panels);
        List<WorkspaceEvent> events = new ArrayList<>();
        events.add(new TabMoved(next.version(), from.panelId(), move.tab(), id, filled.frontTab()));
        events.add(move.to() == null ? new PanelOpened(next.version(), filled) : new PanelConfigured(next.version(), filled));
        events.add(left == null ? new PanelClosed(next.version(), from.panelId()) : new PanelConfigured(next.version(), left));
        Selection plain = selections.get(shared);
        if (plain != null && !plain.equals(current.selection(shared).orElse(null))) events.add(new InstrumentSelected(next.version(), shared, plain, id));
        if (left == null) next = leave(next, current, from, id, area, events);
        if (move.to() == null) next = placed(next, id, from.panelId(), place, area, events);
        return new Workspace.Transition(next, events);
    }

    /**
     * A window goes. If it was made for a tab and nobody has moved a window since, all stand as they did before: whoever puts
     * back what he took out finds everything as it was. Otherwise the neighbours take over its room.
     *
     * @param next    without the window
     * @param current with it
     * @param to      the window its last tab goes to; null when it is closed
     */
    WorkspaceState leave(WorkspaceState next, WorkspaceState current, PanelState gone, String to, CentralWindows.Area area, List<WorkspaceEvent> events) {
        Made its = made.get(gone.panelId());
        if (its == null || to != null && !to.equals(its.from()) || !CentralWindows.places(current).equals(CentralWindows.places(its.after()))) {
            return CentralWindows.leave(next, gone, area, events);
        }
        WorkspaceState back = CentralWindows.asBefore(next, its.before(), its.after(), events);
        if (back.inCenter(gone.panelId())) return back;
        back = back.withTools(current.tools().equals(its.after().tools()) ? its.before().tools() : back.tools().without(gone.panelId()));
        events.add(new ToolsChanged(back.version(), back.tools()));
        return back;
    }

    private static WorkspaceState placed(WorkspaceState state, String id, String from, WindowPlace place, CentralWindows.Area area, List<WorkspaceEvent> events) {
        if (place instanceof WindowPlace.Slot at) {
            WorkspaceState next = state.withTools(state.tools().placed(id, at.slot(), at.index()).withOpen(id, true));
            events.add(new ToolsChanged(next.version(), next.tools()));
            return next;
        }
        Optional<WorkspaceState> beside = place instanceof WindowPlace.Beside at ? CentralWindows.placeBeside(state, id, at.panelId(), at.side(), area, events) : Optional.empty();
        return beside.orElseGet(() -> CentralWindows.placeNew(state, from, area, events));
    }

    // ── The way back ───────────────────────────────────────────

    /**
     * A tab on its way back to the window it came from.
     *
     * @param home   that window with the tab again
     * @param holder the window it stands in now
     * @param rest   the same without it; null when it has no other tab
     * @param now    where what the windows and their tabs have for themselves is kept afterwards, and where it is now
     * @param then   the same for what they have again from before the tab was moved
     */
    record Return(PanelState home, PanelState holder, PanelState rest, Map<String, String> now, Map<String, String> then) {
        <T> Map<String, T> carried(Map<String, T> current, Map<String, T> before) {
            Map<String, T> result = TabKeys.without(TabKeys.without(current, home.panelId()), holder.panelId());
            now.forEach((there, here) -> put(result, there, current.get(here)));
            then.forEach((there, here) -> put(result, there, before.get(here)));
            return result;
        }

        private static <T> void put(Map<String, T> values, String key, T value) {
            if (value == null) values.remove(key);
            else values.put(key, value);
        }
    }

    /**
     * What the user has done to the tab and to the windows since stays. A chain that was crossed out only because of the move
     * is plain again.
     *
     * @param before   just before the tab was moved
     * @param after    just after it, when the linked windows had turned to the window with the focus
     * @param holderId the window it was put into
     * @param name     what it is called there
     * @return empty when it cannot go back, because it was closed or moved on
     */
    static Optional<Return> back(Kept before, Kept after, Kept now, String panelId, String tab, String holderId, String name) {
        PanelState from = before.state().panel(panelId).orElseThrow(), there = now.state().panel(panelId).orElse(null), holder = now.state().panel(holderId).orElse(null);
        boolean closed = after.state().panel(panelId).isEmpty();
        if (holder == null || !holder.tabNames().contains(name) || closed != (there == null) || there != null && there.tabNames().contains(tab)) return Optional.empty();
        int index = from.tabNames().indexOf(tab);
        String front = closed || tab.equals(from.frontTab()) ? tab : there.frontTab();
        String former = before.state().panel(holderId).map(PanelState::frontTab).filter(holder.tabNames()::contains).filter(ignored -> name.equals(holder.frontTab())).orElse(null);
        Map<String, String> kept = new HashMap<>(), restored = new HashMap<>();
        if (holder.settings() instanceof FixedViews its) {
            PanelState home = closed ? from
                    : there.settings() instanceof FixedViews views ? there.withSettings(views.withViews(views.viewsWith(tab, index), front)) : there;
            PanelState rest = its.views().size() == 1 ? null : holder.withSettings(without(its, name));
            if (rest != null && former != null) rest = rest.withSettings(((FixedViews) rest.settings()).withViews(rest.tabNames(), former));
            String own = PanelState.ownGroup(panelId), other = PanelState.ownGroup(holderId);
            (closed ? restored : kept).put(own, own);
            if (rest != null) kept.put(other, other);
            Return back = new Return(home, holder, rest, kept, restored);
            showAgain(back, before, after, now);
            return Optional.of(back);
        }
        List<PanelTab> tabs = new ArrayList<>(closed ? List.of() : there.tabs()), others = new ArrayList<>(holder.tabs());
        PanelTab moved = holder.tab(name).orElseThrow();
        int at = others.indexOf(moved);
        others.remove(at);
        tabs.add(Math.min(index, tabs.size()), new PanelTab(tab, moved.group()));
        List<String> relinked = tabs.stream().filter(each -> {
            boolean own = each.id().equals(tab);
            String window = own ? holderId : panelId, called = own ? name : each.id();
            PanelState then = after.state().panel(window).orElse(null);
            return each.group() == null && from.tab(each.id()).filter(PanelTab::followsFocus).isPresent() && then != null
                    && then.tab(called).filter(crossed -> !crossed.linked()).isPresent()
                    && Objects.equals(after.shown(then, called), now.shown(own ? holder : there, called));
        }).map(PanelTab::id).toList();
        tabs.replaceAll(each -> relinked.contains(each.id()) ? each.withGroup(WorkspaceState.FOCUS_GROUP) : each);
        PanelState home = (closed ? from : there).withTabs(tabs, front);
        for (PanelTab each : tabs) {
            if (!relinked.contains(each.id())) carry(kept, now, each.id().equals(tab) ? holder : there, each.id().equals(tab) ? name : each.id(), home, each.id());
            else if (!each.id().equals(front)) restored.put(home.ownGroupOf(each.id()), from.ownGroupOf(each.id()));
        }
        PanelState rest = others.isEmpty() ? null : holder.withTabs(others, former != null ? former
                : name.equals(holder.tab()) ? others.get(Math.min(at, others.size() - 1)).id() : holder.tab());
        others.forEach(each -> carry(kept, now, holder, each.id(), rest, each.id()));
        Return back = new Return(home, holder, rest, kept, restored);
        showAgain(back, before, after, now);
        return Optional.of(back);
    }

    /**
     * The plainly linked windows go back to what they showed, unless something else was chosen for them since. So do linked
     * tabs behind the front of a window that had kept something and went along with them.
     */
    private static void showAgain(Return back, Kept before, Kept after, Kept now) {
        String shared = WorkspaceState.FOCUS_GROUP, shown = after.instrument(shared);
        if (!Objects.equals(shown, now.instrument(shared))) return;
        if (differ(before.instrument(shared), shown)) back.then().put(shared, shared);
        Stream<PanelState> others = now.state().panels().stream().filter(panel -> !List.of(back.home().panelId(), back.holder().panelId()).contains(panel.panelId()));
        Stream.concat(Stream.of(back.home(), back.rest()).filter(Objects::nonNull), others).forEach(window -> window.tabs().stream()
                .filter(tab -> tab.followsFocus() && !tab.id().equals(window.tab())).map(tab -> window.ownGroupOf(tab.id()))
                .filter(key -> before.has(key) && !after.has(key) && !now.has(back.now().getOrDefault(key, key))).forEach(key -> back.then().putIfAbsent(key, key)));
    }

    // ── Within one window, or without one ──────────────────────

    /** The window with one of its tabs at another place, see {@link WorkspaceCommand.MoveTab}; the one in front stays in front. */
    static PanelState ordered(PanelState window, String tab, int index) {
        if (window.settings() instanceof FixedViews views) return window.withSettings(views.withViews(views.viewsWith(tab, index), views.view()));
        PanelTab moved = window.tab(tab).orElse(null);
        if (moved == null) return window;
        List<PanelTab> tabs = new ArrayList<>(window.tabs());
        tabs.remove(moved);
        tabs.add(index < 0 ? tabs.size() : Math.min(index, tabs.size()), moved);
        return window.withTabs(tabs, window.tab());
    }

    /**
     * A window that was closed takes the views back that went to others because of it.
     *
     * @param before just before it was closed
     * @param after  just after it
     */
    static WorkspaceState takenBack(WorkspaceState current, WorkspaceState before, WorkspaceState after, PanelState gone, List<WorkspaceEvent> events) {
        WorkspaceState next = current;
        for (PanelState then : before.panels()) {
            List<String> given = after.panel(then.panelId()).map(PanelState::tabNames).orElse(List.of()).stream()
                    .filter(view -> gone.tabNames().contains(view) && !then.tabNames().contains(view)).toList();
            for (String view : given) {
                PanelState now = next.panel(then.panelId()).filter(panel -> panel.tabNames().size() > 1 && panel.tabNames().contains(view)).orElse(null);
                if (now == null || !(now.settings() instanceof FixedViews views)) continue;
                PanelState smaller = now.withSettings(without(views, view));
                next = next.withPanel(smaller);
                events.add(new TabMoved(next.version(), now.panelId(), view, gone.panelId(), view));
                events.add(new PanelConfigured(next.version(), smaller));
            }
        }
        return next;
    }

    /** The settings of a window one view has left; if it was in front, its neighbour comes there. */
    static PanelSettings without(FixedViews views, String view) {
        List<String> left = new ArrayList<>(views.views());
        int at = left.indexOf(view);
        left.remove(view);
        return views.withViews(left, view.equals(views.view()) ? left.get(Math.min(at, left.size() - 1)) : views.view());
    }

    /**
     * A window is closed whose other views stand elsewhere. Each of its own goes to the likeliest window that lacks it, see
     * {@link WorkspaceState#homes}. A window with all its views takes them along: nothing was taken out of it.
     *
     * @param shown what the closed window showed; null for nothing
     */
    static WorkspaceState handedOver(WorkspaceState state, PanelState gone, Selection shown, List<WorkspaceEvent> events) {
        if (!(gone.settings() instanceof FixedViews views) || views.whole()) return state;
        WorkspaceState next = state;
        for (String view : views.views()) {
            PanelState heir = next.homes(gone, view, shown).stream().findFirst().orElse(null);
            if (heir == null || !(heir.settings() instanceof FixedViews its)) continue;
            PanelState larger = heir.withSettings(its.withViews(its.viewsWith(view, -1), its.view()));
            next = next.withPanel(larger);
            events.add(new TabMoved(next.version(), gone.panelId(), view, heir.panelId(), view));
            events.add(new PanelConfigured(next.version(), larger));
        }
        return next;
    }
}
