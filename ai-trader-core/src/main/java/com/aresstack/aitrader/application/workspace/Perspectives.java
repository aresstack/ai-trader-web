package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.domain.MarketScope;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Open perspectives in tab order, each backed by its own {@link Workspace}; one is active.
 *
 * <p>Every workspace keeps living while inactive so a perspective switch does not rebuild
 * subscriptions. Changes are persisted automatically, debounced, through the store.
 */
public final class Perspectives implements AutoCloseable {
    private final WorkspaceStore store;
    private final Map<String, Workspace> workspaces = new LinkedHashMap<>();
    private final List<Consumer<PerspectiveEvent>> listeners = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService saver = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "perspective-saver");
        thread.setDaemon(true);
        return thread;
    });
    private final List<Subscription> workspaceSubscriptions = new ArrayList<>();
    private final Map<String, Map<String, WorkspaceConfiguration.SelectionReference>> pendingSelections = new LinkedHashMap<>();
    private final java.util.concurrent.atomic.AtomicLong panelIds = new java.util.concurrent.atomic.AtomicLong(100_000);
    private ConnectionState connection = ConnectionState.DISCONNECTED;
    private String activeId;
    /** Templates this user already got; a new one is opened once and then listed here. */
    private final java.util.Set<String> introduced = new java.util.LinkedHashSet<>();
    /** What a perspective shows in which no instrument was chosen yet; null while none is known. */
    private WorkspaceConfiguration.SelectionReference start;
    private volatile java.util.function.UnaryOperator<PanelSettings.ChartSettings> freshChart = java.util.function.UnaryOperator.identity();
    private final UndoHistory history = new UndoHistory();
    private ScheduledFuture<?> pendingSave;
    private boolean closed;

    public Perspectives(WorkspaceStore store) {
        this.store = Objects.requireNonNull(store, "store");
    }

    /** Load the stored set as it is; charts without any instrument are left out. */
    public synchronized void load() {
        load(null);
    }

    /**
     * Load the stored set, falling back to the templates; restore the last active perspective. A
     * built-in template this user has not met yet is opened once, at its place among the others,
     * and is the one to look at in this start.
     *
     * @param first what a perspective shows in which no instrument was chosen yet and none was in use
     *              before, e.g. the first entry of the watchlist; null leaves such a perspective empty
     */
    public synchronized void load(WorkspaceConfiguration.SelectionReference first) {
        PerspectiveSet stored;
        try {
            stored = store.load();
        } catch (RuntimeException failure) {
            stored = PerspectiveSet.empty();
        }
        List<WorkspaceConfiguration> templates = PerspectiveTemplates.all();
        boolean fresh = stored.perspectives().isEmpty();
        List<WorkspaceConfiguration> configurations = fresh ? templates : stored.perspectives();
        String lastActive = stored.activeId();
        // What the user looked at last goes along into perspectives that have nothing to show yet.
        start = first == null ? null : configurations.stream().filter(configuration -> configuration.id().equals(lastActive))
                .flatMap(configuration -> StartInstrument.of(configuration).stream()).findFirst().orElse(first);
        boolean renew = !fresh && !stored.introduced().contains(FormerLayouts.DONE);
        boolean goAlong = !fresh && !stored.introduced().contains(FormerLayouts.NEWS_GO_ALONG);
        for (WorkspaceConfiguration configuration : configurations) {
            WorkspaceConfiguration kept = goAlong ? FormerLayouts.goingAlong(configuration) : configuration;
            add(FormerLayouts.joined(renew ? FormerLayouts.renewed(kept) : kept), workspaces.size(), false);
        }
        activeId = lastActive != null && workspaces.containsKey(lastActive) ? lastActive : configurations.get(0).id();
        introduced.addAll(stored.introduced());
        introduced.addAll(List.of(FormerLayouts.DONE, FormerLayouts.NEWS_GO_ALONG));
        if (!fresh) introduce(templates);
        for (WorkspaceConfiguration template : templates) introduced.add(template.id());
        // Recorded right away: a start that changes nothing else must not renew a layout a second time.
        if (renew || goAlong) scheduleSave();
    }

    /** Opens the templates that came with an update, each right behind the nearest one that comes before it in the work. */
    private void introduce(List<WorkspaceConfiguration> templates) {
        String first = null;
        for (int i = 0; i < templates.size(); i++) {
            WorkspaceConfiguration template = templates.get(i);
            // An open perspective of that id is this template already, or one the user named so: neither gets a twin.
            if (introduced.contains(template.id()) || workspaces.containsKey(template.id())) continue;
            List<String> open = new ArrayList<>(workspaces.keySet());
            int place = 0;
            for (int before = i - 1; before >= 0 && place == 0; before--) place = open.indexOf(templates.get(before).id()) + 1;
            add(template, place, false);
            if (first == null) first = template.id();
        }
        if (first == null) return;
        activeId = first;
        // Recorded right away: a start that changes nothing else must not introduce it a second time.
        scheduleSave();
    }

    /** New perspectives start with the current session state. */
    public synchronized void setConnection(ConnectionState state) {
        connection = state;
    }

    public synchronized List<WorkspaceConfiguration> perspectives() {
        List<WorkspaceConfiguration> result = new ArrayList<>();
        for (Workspace workspace : workspaces.values()) result.add(capture(workspace.state()));
        return result;
    }

    /** What is stored of a perspective; references still being resolved after a load are part of it. */
    private WorkspaceConfiguration capture(WorkspaceState state) {
        return WorkspaceConfiguration.capture(state, pendingSelections(state.perspectiveId()));
    }

    public synchronized List<String> ids() {
        return List.copyOf(workspaces.keySet());
    }

    public synchronized String activeId() {
        return activeId;
    }

    public synchronized Workspace active() {
        return workspaces.get(activeId);
    }

    public synchronized Optional<Workspace> workspace(String perspectiveId) {
        return Optional.ofNullable(workspaces.get(perspectiveId));
    }

    /** What was closed, removed or put in order last and can be brought back. */
    public UndoHistory history() {
        return history;
    }

    public Subscription observe(Consumer<PerspectiveEvent> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Open a new perspective from a template or blank; returns its id. */
    public synchronized String create(String name, String templateId) {
        boolean builtIn = templateId == null || PerspectiveTemplates.byId(templateId).isPresent();
        // Its id says which template it came from, so that it can go back to that arrangement.
        String id = uniqueId(builtIn && templateId != null ? templateId : name);
        WorkspaceConfiguration template = templateId == null ? null
                : PerspectiveTemplates.byId(templateId).or(() -> stored(templateId)).orElse(null);
        WorkspaceConfiguration configuration = template == null ? PerspectiveTemplates.blank(id, name)
                : template.withIdAndName(id, name == null || name.isBlank() ? template.name() : name);
        if (builtIn) configuration = withFreshCharts(configuration);
        // A new perspective opens with what the user is looking at.
        if (start != null) StartInstrument.of(capture(active().state())).ifPresent(shown -> start = shown);
        add(configuration, workspaces.size(), true);
        scheduleSave();
        return id;
    }

    /**
     * Adjust the charts of perspectives created from a built-in template or blank, e.g. with the
     * chart template for shares. Copies of stored perspectives keep their charts unchanged.
     */
    public void setFreshChartSettings(java.util.function.UnaryOperator<PanelSettings.ChartSettings> adjust) {
        freshChart = adjust == null ? java.util.function.UnaryOperator.identity() : adjust;
    }

    private WorkspaceConfiguration withFreshCharts(WorkspaceConfiguration configuration) {
        List<WorkspaceConfiguration.PanelConfiguration> panels = new ArrayList<>();
        for (WorkspaceConfiguration.PanelConfiguration panel : configuration.panels()) {
            if (panel.kind() == PanelKind.CHART && panel.settings() instanceof PanelSettings.ChartSettings chart
                    && chart.overlays().isEmpty()) {
                PanelSettings.ChartSettings adjusted;
                try {
                    adjusted = freshChart.apply(chart);
                } catch (RuntimeException failure) {
                    adjusted = chart;
                }
                panel = panel.withSettings(adjusted);
            }
            panels.add(panel);
        }
        return new WorkspaceConfiguration(configuration.id(), configuration.name(), configuration.tools(), panels,
                configuration.selections(), configuration.scopes());
    }

    public synchronized String duplicate(String perspectiveId) {
        Workspace source = workspaces.get(perspectiveId);
        if (source == null) throw new IllegalArgumentException("Perspektive nicht gefunden: " + perspectiveId);
        WorkspaceConfiguration copy = capture(source.state());
        String id = uniqueId(copy.name() + " Kopie");
        int index = new ArrayList<>(workspaces.keySet()).indexOf(perspectiveId) + 1;
        add(copy.withIdAndName(id, copy.name() + " (Kopie)"), index, true);
        scheduleSave();
        return id;
    }

    public synchronized void rename(String perspectiveId, String name) {
        Workspace workspace = require(perspectiveId);
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Name der Perspektive fehlt.");
        workspace.update(state -> new Workspace.Transition(state.withName(name.strip()), List.of()));
        emit(new PerspectiveEvent.Renamed(perspectiveId, name.strip()));
        scheduleSave();
    }

    /** Close a perspective; the last remaining one cannot be closed. */
    public synchronized void close(String perspectiveId) {
        require(perspectiveId);
        if (workspaces.size() == 1) throw new IllegalStateException("Die letzte Perspektive kann nicht geschlossen werden.");
        List<String> order = new ArrayList<>(workspaces.keySet());
        int index = order.indexOf(perspectiveId);
        workspaces.remove(perspectiveId);
        emit(new PerspectiveEvent.Closed(perspectiveId));
        if (perspectiveId.equals(activeId)) {
            order.remove(perspectiveId);
            activate(order.get(Math.max(0, Math.min(index, order.size() - 1))));
        }
        scheduleSave();
    }

    /** Opens a perspective again that was closed, at its former place among the others, and shows it. */
    void reopen(Workspace workspace, int index) {
        ConnectionState now;
        synchronized (this) {
            now = connection;
        }
        // Outside the lock, because whoever changes a workspace holds it and then asks for a save.
        WorkspaceState state = workspace.update(current -> {
            if (current.connection() == now) return Workspace.Transition.unchanged(current);
            WorkspaceState next = current.withConnection(now);
            return new Workspace.Transition(next, List.of(new WorkspaceEvent.ConnectionChanged(next.version(), now)));
        });
        synchronized (this) {
            WorkspaceConfiguration configuration = capture(state);
            String id = configuration.id();
            if (workspaces.containsKey(id)) {
                // Another one took its id meanwhile, e.g. the same template opened again.
                id = uniqueId(id);
                add(configuration.withIdAndName(id, configuration.name()), index, true);
            } else {
                insert(id, workspace, index);
                emit(new PerspectiveEvent.Opened(configuration, index));
            }
            activate(id);
            scheduleSave();
        }
    }

    /**
     * Gives a perspective the arrangement of its template again. A window that belongs to it and is open
     * stays the same window with its settings and its tabs, and the perspective keeps showing its instrument.
     */
    void reset(String perspectiveId) {
        Workspace workspace;
        WorkspaceState current, fresh;
        Map<String, Selection> selections = new LinkedHashMap<>();
        synchronized (this) {
            workspace = require(perspectiveId);
            current = workspace.state();
            WorkspaceConfiguration template = PerspectiveTemplates.origin(perspectiveId).orElseThrow(() ->
                    new IllegalArgumentException("Nur eine mitgelieferte Perspektive hat eine Anordnung, zu der sie zurückkehren kann."));
            WorkspaceConfiguration.SelectionReference shown = StartInstrument.of(capture(current)).orElse(start);
            Map<String, WorkspaceConfiguration.SelectionReference> awaited = pendingSelections(perspectiveId);
            pendingSelections.remove(perspectiveId);
            List<PanelState> open = new ArrayList<>(current.panels());
            fresh = built(new WorkspaceConfiguration(perspectiveId, current.name(), template.tools(), withFreshCharts(template).panels(),
                    shown == null ? Map.of() : Map.of(WorkspaceState.DEFAULT_GROUP, shown, WorkspaceState.FOCUS_GROUP, shown)),
                    panel -> taken(open, panel));
            // What is on screen already need not be looked up again.
            pendingSelections(perspectiveId).forEach((group, reference) -> current.selections().values().stream()
                    .filter(selection -> selection.instrument().id().equals(reference.instrumentId())).findFirst().ifPresent(selection -> {
                        selections.put(group, selection);
                        settlePendingSelection(perspectiveId, group);
                    }));
            // The tabs of a window that stays are the user's: those behind the front keep what they show.
            for (PanelState panel : fresh.panels()) {
                PanelState kept = current.panel(panel.panelId()).orElse(panel);
                for (PanelTab tab : kept.tabs()) {
                    String key = PanelState.tabGroup(kept.panelId(), tab.id());
                    current.selection(key).ifPresentOrElse(selection -> selections.put(key, selection), () -> {
                        if (awaited.containsKey(key)) awaitSelection(perspectiveId, key, awaited.get(key));
                    });
                }
            }
        }
        List<PanelState> panels = fresh.panels().stream().map(panel -> current.panel(panel.panelId())
                .map(open -> panel.withSettings(whole(open.settings())).withTabsOf(open)).orElse(panel)).toList();
        workspace.update(state -> {
            WorkspaceState next = state.withLayout(fresh.tools(), selections, panels);
            List<WorkspaceEvent> events = new ArrayList<>();
            events.add(new WorkspaceEvent.LayoutReplaced(next.version(), next));
            selections.forEach((group, selection) -> events.add(new WorkspaceEvent.InstrumentSelected(next.version(), group, selection, null)));
            return new Workspace.Transition(next, events);
        });
    }

    /** With the views that were taken out, whose windows do not belong to the template; the user's order stays. */
    private static PanelSettings whole(PanelSettings settings) {
        PanelSettings result = settings;
        while (result instanceof FixedViews views && !views.whole()) {
            String missing = views.allViews().stream().filter(view -> !views.views().contains(view)).findFirst().orElseThrow();
            result = views.withViews(views.viewsWith(missing, -1), views.view());
        }
        return result;
    }

    /** The open window that serves as this one of the template: of the same kind, a chart also in the same mode. */
    private static Optional<String> taken(List<PanelState> open, WorkspaceConfiguration.PanelConfiguration panel) {
        Optional<PanelState> same = open.stream()
                .filter(candidate -> candidate.kind() == panel.kind() && analysis(candidate.settings()) == analysis(panel.settings())).findFirst();
        same.ifPresent(open::remove);
        return same.map(PanelState::panelId);
    }

    private static boolean analysis(PanelSettings settings) {
        return settings instanceof PanelSettings.ChartSettings chart && chart.analysis();
    }

    public synchronized void activate(String perspectiveId) {
        require(perspectiveId);
        if (perspectiveId.equals(activeId)) return;
        String previous = activeId;
        activeId = perspectiveId;
        emit(new PerspectiveEvent.Activated(perspectiveId, previous));
        scheduleSave();
    }

    public synchronized void reorder(List<String> perspectiveIds) {
        if (perspectiveIds.size() != workspaces.size() || !workspaces.keySet().containsAll(perspectiveIds)) {
            throw new IllegalArgumentException("Reihenfolge muss alle Perspektiven enthalten.");
        }
        Map<String, Workspace> reordered = new LinkedHashMap<>();
        for (String id : perspectiveIds) reordered.put(id, workspaces.get(id));
        workspaces.clear();
        workspaces.putAll(reordered);
        emit(new PerspectiveEvent.Reordered(List.copyOf(perspectiveIds)));
        scheduleSave();
    }

    /** Persist after a short quiet period so bursts of changes write once. */
    public synchronized void scheduleSave() {
        if (closed) return;
        if (pendingSave != null) pendingSave.cancel(false);
        pendingSave = saver.schedule(this::saveNow, 800, TimeUnit.MILLISECONDS);
    }

    public void saveNow() {
        PerspectiveSet snapshot;
        synchronized (this) {
            snapshot = new PerspectiveSet(perspectives(), activeId, List.copyOf(introduced));
        }
        store.save(snapshot);
    }

    /**
     * Selection references of a perspective that still need resolving, by selection key. They stay
     * until {@link #settlePendingSelection} takes them out: a start without a connection cannot
     * resolve them, and losing them there would leave the windows empty for good.
     */
    public synchronized Map<String, WorkspaceConfiguration.SelectionReference> pendingSelections(String perspectiveId) {
        Map<String, WorkspaceConfiguration.SelectionReference> pending = pendingSelections.get(perspectiveId);
        return pending == null ? Map.of() : Map.copyOf(pending);
    }

    /** The stored instrument a window or group is still waiting for, if any. */
    public synchronized Optional<WorkspaceConfiguration.SelectionReference> pendingSelection(String perspectiveId, String group) {
        Map<String, WorkspaceConfiguration.SelectionReference> pending = pendingSelections.get(perspectiveId);
        return pending == null ? Optional.empty() : Optional.ofNullable(pending.get(group));
    }

    /**
     * The stored instrument a window, or a tab of it, is still waiting for; empty once it shows one.
     *
     * @param tabId null for a window without tabs
     */
    Optional<WorkspaceConfiguration.SelectionReference> awaited(WorkspaceState state, PanelState panel, String tabId) {
        for (String key : panel.selectionGroups(tabId)) {
            if (state.selection(key).isPresent()) return Optional.empty();
            Optional<WorkspaceConfiguration.SelectionReference> reference = pendingSelection(state.perspectiveId(), key);
            if (reference.isPresent()) return reference;
        }
        return Optional.empty();
    }

    /** A window or group waits for this instrument from now on, e.g. because it was linked before the login. */
    public synchronized void awaitSelection(String perspectiveId, String group, WorkspaceConfiguration.SelectionReference reference) {
        Map<String, WorkspaceConfiguration.SelectionReference> pending = new LinkedHashMap<>(pendingSelections(perspectiveId));
        pending.put(group, reference);
        pendingSelections.put(perspectiveId, pending);
    }

    /** The reference is resolved, replaced by another choice, or its window is gone. */
    public synchronized void settlePendingSelection(String perspectiveId, String group) {
        Map<String, WorkspaceConfiguration.SelectionReference> pending = pendingSelections.get(perspectiveId);
        if (pending == null || !pending.containsKey(group)) return;
        Map<String, WorkspaceConfiguration.SelectionReference> remaining = new LinkedHashMap<>(pending);
        remaining.remove(group);
        if (remaining.isEmpty()) pendingSelections.remove(perspectiveId);
        else pendingSelections.put(perspectiveId, remaining);
    }

    /**
     * What a perspective waits for moves with its windows and their tabs, in one step.
     *
     * @param change gives back a changed copy; it must not ask for anything here or in a workspace
     * @return whether it changed anything
     */
    synchronized boolean changePendingSelections(String perspectiveId, UnaryOperator<Map<String, WorkspaceConfiguration.SelectionReference>> change) {
        Map<String, WorkspaceConfiguration.SelectionReference> pending = pendingSelections(perspectiveId), changed = change.apply(pending);
        if (changed.equals(pending)) return false;
        if (changed.isEmpty()) pendingSelections.remove(perspectiveId);
        else pendingSelections.put(perspectiveId, changed);
        return true;
    }

    /**
     * A chart window in the central area that has no instrument and none to wait for. Such a window
     * is not opened: an empty centre stays empty until the user opens an instrument.
     */
    private static boolean emptyChart(WorkspaceConfiguration.PanelConfiguration panel, String group, boolean own, java.util.Set<String> filled) {
        if (panel.kind() != PanelKind.CHART || !panel.inCenter()) return false;
        if (group == null) return !own;
        // While nothing leads, the followers show what was picked last in a list.
        return !filled.contains(group)
                && !(WorkspaceState.FOCUS_GROUP.equals(group) && filled.contains(WorkspaceState.DEFAULT_GROUP));
    }

    /**
     * The link of a stored window. Templates and files from before the colours need a translation: their
     * windows of group A follow the focus now, and so does a side window without a mark and one that never
     * got an instrument. A window with a list is linked with the others unless it carries the mark.
     */
    static String loadedGroup(WorkspaceConfiguration.PanelConfiguration panel) {
        String group = ColourGroup.current(panel.group());
        if (WorkspaceConfiguration.PanelConfiguration.PINNED.equals(group)) return null;
        if (!panel.kind().linkable()) return group;
        if (!panel.kind().instrumentBound()) return ColourGroup.of(group).isPresent() ? group : WorkspaceState.FOCUS_GROUP;
        if (group == null) return panel.inCenter() && panel.selection() != null ? null : WorkspaceState.FOCUS_GROUP;
        return WorkspaceState.DEFAULT_GROUP.equals(group) ? WorkspaceState.FOCUS_GROUP : group;
    }

    /** A chart in the middle that belonged to group A, in a template or a file from before the colours. */
    private static boolean mainChart(WorkspaceConfiguration.PanelConfiguration panel) {
        return (panel.kind() == PanelKind.CHART || panel.kind() == PanelKind.TIMEFRAMES) && panel.inCenter()
                && WorkspaceState.DEFAULT_GROUP.equals(panel.group());
    }

    /** A window of the middle with an instrument of its own or a colour: the linked ones follow it. */
    private static boolean leads(WorkspaceConfiguration.PanelConfiguration panel, java.util.Set<String> filled) {
        if (!panel.inCenter() || !panel.kind().instrumentBound()) return false;
        String group = loadedGroup(panel);
        return group == null ? panel.selection() != null : ColourGroup.of(group).isPresent() && filled.contains(group);
    }

    private void add(WorkspaceConfiguration stored, int index, boolean announce) {
        WorkspaceConfiguration configuration = StartInstrument.in(stored, start);
        insert(configuration.id(), new Workspace(built(configuration, panel -> Optional.empty())), index);
        if (announce) emit(new PerspectiveEvent.Opened(configuration, index));
    }

    /**
     * The windows of a stored perspective. What they show is fetched later, see {@link #pendingSelections}.
     *
     * @param known the id of the open window that stands for a stored one, if any; the others get new ids
     */
    private WorkspaceState built(WorkspaceConfiguration configuration,
                                 java.util.function.Function<WorkspaceConfiguration.PanelConfiguration, Optional<String>> known) {
        List<PanelState> panels = new ArrayList<>();
        ToolArrangement tools = new ToolArrangement(Map.of(), Map.of(), configuration.tools().widths(),
                configuration.tools().topShares());
        // A file from before the layers were stored: a maximized window covers the others, as it did.
        boolean layered = configuration.panels().stream().anyMatch(panel -> panel.layer() > 0);
        Map<String, Integer> layers = new LinkedHashMap<>();
        Map<String, WorkspaceConfiguration.SelectionReference> pending = new LinkedHashMap<>();
        Map<String, MarketScope> scopes = new LinkedHashMap<>(configuration.scopes());
        configuration.selections().forEach((group, reference) -> pending.put(ColourGroup.current(group), reference));
        java.util.Set<String> filled = java.util.Set.copyOf(pending.keySet());
        boolean led = configuration.panels().stream().anyMatch(panel -> leads(panel, filled));
        for (WorkspaceConfiguration.PanelConfiguration panel : configuration.panels()) {
            String group = loadedGroup(panel);
            WorkspaceConfiguration.SelectionReference own = panel.selection();
            if (mainChart(panel) && filled.contains(WorkspaceState.DEFAULT_GROUP)) {
                // It goes on showing what it showed: with all the linked windows, or beside a window they follow as its own.
                WorkspaceConfiguration.SelectionReference shown = pending.get(WorkspaceState.DEFAULT_GROUP);
                if (led) {
                    group = null;
                    own = shown;
                } else pending.put(WorkspaceState.FOCUS_GROUP, shown);
            }
            if (emptyChart(panel, group, own != null, filled)) continue;
            String id = known.apply(panel).orElseGet(() -> panel.kind().id() + "-" + panelIds.incrementAndGet());
            // A stored window has no id: its own instrument moves to the key of the one it got. Where a tab is in front
            // there is none beside the one it shows.
            if (own != null && !(panel.kind().tabbed() && group != null)) pending.put(PanelState.ownGroup(id), own);
            if (panel.scope() != null) scopes.put(PanelState.ownGroup(id), panel.scope());
            List<PanelTab> tabs = new ArrayList<>();
            for (WorkspaceConfiguration.TabConfiguration tab : panel.tabs()) {
                boolean front = tab.id().equals(panel.tab());
                if (tab.selection() != null && !front) pending.put(PanelState.tabGroup(id, tab.id()), tab.selection());
                // One that is neither linked nor has anything to show goes by the other windows, like a window.
                boolean follows = tab.group() == null ? tab.selection() == null : ColourGroup.of(tab.group()).isEmpty();
                tabs.add(new PanelTab(tab.id(), follows ? WorkspaceState.FOCUS_GROUP : tab.group()));
            }
            panels.add(new PanelState(id, panel.kind(), group, panel.settings(), panel.row(), panel.column(),
                    panel.undocked(), panel.bounds(), panel.maximized(), panel.minimized(), tabs, panel.tab(), panel.outside()));
            if (layered ? panel.layer() > 0 : panel.maximized()) layers.put(id, panel.layer());
            if (!panel.inCenter()) {
                tools = tools.withTool(id, panel.placement());
                // The first open panel per slot wins; a slot shows one panel at a time.
                if (panel.open() && tools.open().get(panel.placement()) == null) tools = tools.withOpen(id, true);
            }
        }
        if (!pending.isEmpty()) pendingSelections.put(configuration.id(), pending);
        List<String> stack = layers.entrySet().stream().sorted(Map.Entry.comparingByValue()).map(Map.Entry::getKey).toList();
        return new WorkspaceState(configuration.id(), configuration.name(), tools, Map.of(), scopes, panels, stack, connection, 0);
    }

    private void insert(String id, Workspace workspace, int index) {
        List<Map.Entry<String, Workspace>> entries = new ArrayList<>(workspaces.entrySet());
        workspaces.clear();
        for (int i = 0; i < entries.size(); i++) {
            if (i == index) workspaces.put(id, workspace);
            workspaces.put(entries.get(i).getKey(), entries.get(i).getValue());
        }
        if (!workspaces.containsKey(id)) workspaces.put(id, workspace);
        workspaceSubscriptions.add(workspace.observe(event -> scheduleSave()));
    }

    private Optional<WorkspaceConfiguration> stored(String id) {
        return workspace(id).map(workspace -> capture(workspace.state()));
    }

    private Workspace require(String perspectiveId) {
        Workspace workspace = workspaces.get(perspectiveId);
        if (workspace == null) throw new IllegalArgumentException("Perspektive nicht gefunden: " + perspectiveId);
        return workspace;
    }

    private String uniqueId(String name) {
        String base = (name == null ? "" : name).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        if (base.isBlank()) base = "perspective";
        String id = base;
        int counter = 2;
        while (workspaces.containsKey(id)) id = base + "-" + counter++;
        return id.equals(base) && PerspectiveTemplates.byId(id).isPresent() && !workspaces.containsKey(id)
                ? id : id.isBlank() ? UUID.randomUUID().toString() : id;
    }

    private void emit(PerspectiveEvent event) {
        for (Consumer<PerspectiveEvent> listener : listeners) listener.accept(event);
    }

    /**
     * Ends the automatic saving. A save that has not started is dropped; one that is being written is
     * finished before this returns, so the caller may remove or replace the file afterwards.
     */
    @Override public void close() {
        synchronized (this) {
            closed = true;
            if (pendingSave != null) pendingSave.cancel(false);
            // Not shutdownNow: an interrupt in the middle of a write would leave a half-written file behind.
            saver.shutdown();
        }
        try {
            // Outside the lock, because the running save takes it for its snapshot.
            saver.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        workspaceSubscriptions.forEach(Subscription::close);
    }
}
