package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.NewsSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.*;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Executes commands against the active perspective's {@link Workspace} on a worker executor.
 *
 * <p>Pure layout changes are applied immediately. Selections that need provider lookups
 * (instrument by id, listings of an instrument) run on the executor; a lookup that finishes
 * after a newer selection for the same group and perspective is discarded.
 */
public final class WorkspaceCommandBus implements CommandBus {
    private final Perspectives perspectives;
    private final MarketOverview overview;
    private final InstrumentMasterData masterData;
    private final ListingPreference listingPreference;
    private final Watchlists watchlists;
    private final ConnectionActions connection;
    private final Executor executor;
    private com.aresstack.aitrader.application.defaults.Defaults defaults;
    private com.aresstack.aitrader.application.profiles.IndicatorProfiles indicatorProfiles;
    private final Map<String, AtomicLong> selectionSequence = new ConcurrentHashMap<>();
    private final AtomicLong panelIds = new AtomicLong();
    /** Per perspective: the selection key of the instrument the user worked with last (focus instrument). */
    private final Map<String, String> focusGroups = new ConcurrentHashMap<>();
    /** The central area of every perspective that was on screen, by perspective id. */
    private final Map<String, CentralWindows.Area> areas = new ConcurrentHashMap<>();
    private volatile CentralWindows.Area lastArea;
    /** The central window the user worked in last, by perspective id. */
    private final Map<String, String> lastWindow = new ConcurrentHashMap<>();
    private volatile ConnectionState connectionState = ConnectionState.DISCONNECTED;
    private final WayBack wayBack;

    public WorkspaceCommandBus(Perspectives perspectives, MarketOverview overview, ListingPreference listingPreference,
                               Watchlists watchlists, ConnectionActions connection) {
        this(perspectives, overview, listingPreference, watchlists, connection,
                Executors.newCachedThreadPool(runnable -> {
                    Thread thread = new Thread(runnable, "workspace-commands");
                    thread.setDaemon(true);
                    return thread;
                }));
    }

    public WorkspaceCommandBus(Perspectives perspectives, MarketOverview overview, ListingPreference listingPreference,
                               Watchlists watchlists, ConnectionActions connection, Executor executor) {
        this.perspectives = Objects.requireNonNull(perspectives, "perspectives");
        this.overview = Objects.requireNonNull(overview, "overview");
        this.masterData = new InstrumentMasterData(overview);
        this.listingPreference = listingPreference == null ? ListingPreference.first() : listingPreference;
        this.watchlists = watchlists;
        this.connection = connection == null ? ConnectionActions.unavailable() : connection;
        this.executor = Objects.requireNonNull(executor, "executor");
        wayBack = new WayBack(perspectives, watchlists, this::areaOrUsual, this::handle);
        perspectives.observe(event -> {
            if (event instanceof PerspectiveEvent.Opened opened) executor.execute(() -> restoreSelections(opened.perspective().id()));
        });
    }

    /** Rule-based defaults for venues and new charts; also records manual venue choices. */
    public WorkspaceCommandBus withDefaults(com.aresstack.aitrader.application.defaults.Defaults value) {
        this.defaults = value;
        return this;
    }

    /** Reusable indicator profiles; the chosen default profile fills every newly opened chart. */
    public WorkspaceCommandBus withIndicatorProfiles(com.aresstack.aitrader.application.profiles.IndicatorProfiles value) {
        this.indicatorProfiles = value;
        perspectives.setFreshChartSettings(value == null ? null
                : chart -> withDefaultProfile(chart) instanceof ChartSettings adjusted ? adjusted : chart);
        return this;
    }

    public Perspectives perspectives() {
        return perspectives;
    }

    /** Active perspective's workspace. */
    public Workspace workspace() {
        return perspectives.active();
    }

    @Override public CompletableFuture<CommandResult> execute(WorkspaceCommand command) {
        Objects.requireNonNull(command, "command");
        CompletableFuture<CommandResult> result = new CompletableFuture<>();
        executor.execute(() -> {
            try {
                result.complete(handle(command));
            } catch (RuntimeException failure) {
                result.complete(CommandResult.failed(workspace().state(), message(failure)));
            }
        });
        return result;
    }

    /** Report a broker session change from the composition root to every perspective. */
    public void connectionChanged(ConnectionState state) {
        connectionState = state;
        perspectives.setConnection(state);
        // Windows restored before the login get their instruments now.
        if (state == ConnectionState.CONNECTED) restoreAllSelections();
        for (String id : perspectives.ids()) {
            perspectives.workspace(id).ifPresent(workspace -> workspace.update(current -> {
                if (current.connection() == state) return Workspace.Transition.unchanged(current);
                WorkspaceState next = current.withConnection(state);
                return new Workspace.Transition(next, List.of(new ConnectionChanged(next.version(), state)));
            }));
        }
    }

    /** Resolve stored selection references of all perspectives, e.g. after loading. */
    public void restoreAllSelections() {
        for (String id : perspectives.ids()) executor.execute(() -> restoreSelections(id));
    }

    private CommandResult handle(WorkspaceCommand command) {
        var step = wayBack.before(command);
        CommandResult result = dispatch(command);
        if (!result.ok()) return result;
        Optional.ofNullable(step.get()).ifPresent(perspectives.history()::add);
        rememberFocus(command, result);
        rememberWindow(command, result);
        followFocus(workspace());
        return CommandResult.ok(workspace().state(), result.reference());
    }

    private CommandResult dispatch(WorkspaceCommand command) {
        return switch (command) {
            case SelectInstrument select -> selectInstrument(workspace(), select);
            case SelectListing select -> selectListing(workspace(), select);
            case OpenPanel open -> openPanelWithFocus(workspace(), open);
            case ClosePanel close -> closePanel(workspace(), close.panelId());
            case UndockPanel undock -> undockPanel(workspace(), undock);
            case PlaceWindows place -> placeWindows(place);
            case ArrangeWindows arrange -> arrangeWindows(workspace(), arrange);
            case MovePanel move -> updatePanel(workspace(), move.panelId(), panel -> panel.withBounds(measured(move.bounds())),
                    (version, panel) -> new PanelMoved(version, panel));
            case SnapPanel snap -> updatePanel(workspace(), snap.panelId(),
                    panel -> panel.withMaximized(false).withBounds(snap.bounds()), (version, panel) -> new PanelMoved(version, panel));
            case MaximizePanel maximize -> updatePanel(workspace(), maximize.panelId(),
                    panel -> panel.withMaximized(maximize.maximized()), (version, panel) -> new PanelMoved(version, panel));
            case MinimizePanel minimize -> minimizePanel(workspace(), minimize);
            case LinkPanel link -> linkPanel(workspace(), link);
            case AssignInstrument assign -> assignInstrument(workspace(), assign);
            case OpenInstrumentPanel open -> openInstrumentPanel(workspace(), open);
            case FocusPanel focus -> workspace().state().panel(focus.panelId()).isPresent()
                    ? focusWindow(workspace(), focus.panelId())
                    : CommandResult.failed(workspace().state(), "Panel nicht gefunden: " + focus.panelId());
            case ConfigureChart configure -> configureChart(workspace(), configure);
            case KeepChart keep -> updatePanel(workspace(), keep.panelId(),
                    panel -> panel.settings() instanceof ChartSettings current ? panel.withSettings(keep.settings()
                            .withAnalysis(current.analysis()).withContributions(current.contributions())) : panel,
                    (version, panel) -> new PanelConfigured(version, panel));
            case ConfigureNews configure -> configureNews(workspace(), configure);
            case ConfigureTimeAndSales configure -> configureTimeAndSales(workspace(), configure);
            case ConfigureWatchlist configure -> updatePanel(workspace(), configure.panelId(),
                    panel -> panel.kind() == PanelKind.WATCHLIST ? panel.withSettings(configure.settings()) : panel,
                    (version, panel) -> new PanelConfigured(version, panel));
            case ShowTool show -> showTool(workspace(), show);
            case MoveTool move -> moveTool(workspace(), move);
            case ArrangeTools arrange -> tools(workspace(), tools -> arrange.tools());
            case ResizeTools resize -> tools(workspace(), tools -> {
                ToolArrangement updated = tools;
                if (resize.width() != null) updated = updated.withWidth(resize.side(), resize.width());
                if (resize.topShare() != null) updated = updated.withTopShare(resize.side(), resize.topShare());
                return updated;
            });
            case CreatePerspective create -> {
                String id = perspectives.create(create.name(), create.templateId());
                perspectives.activate(id);
                yield CommandResult.ok(workspace().state(), id);
            }
            case RenamePerspective rename -> { perspectives.rename(rename.perspectiveId(), rename.name()); yield CommandResult.ok(workspace().state()); }
            case DuplicatePerspective duplicate -> {
                String id = perspectives.duplicate(duplicate.perspectiveId());
                perspectives.activate(id);
                yield CommandResult.ok(workspace().state(), id);
            }
            case ClosePerspective close -> { perspectives.close(close.perspectiveId()); yield CommandResult.ok(workspace().state()); }
            case ResetPerspective reset -> {
                perspectives.reset(reset.perspectiveId());
                restoreSelections(reset.perspectiveId());
                perspectives.activate(reset.perspectiveId());
                yield CommandResult.ok(workspace().state());
            }
            case ActivatePerspective activate -> { perspectives.activate(activate.perspectiveId()); yield CommandResult.ok(workspace().state()); }
            case ReorderPerspectives reorder -> { perspectives.reorder(reorder.perspectiveIds()); yield CommandResult.ok(workspace().state()); }
            case AddToWatchlist add -> addToWatchlist(workspace(), add);
            case RemoveFromWatchlist remove -> removeFromWatchlist(workspace(), remove);
            case DeleteWatchlist delete -> {
                if (watchlists == null) yield CommandResult.failed(workspace().state(), "Watchlists nicht verfügbar.");
                watchlists.delete(delete.watchlistId());
                yield CommandResult.ok(workspace().state());
            }
            case Undo ignored -> perspectives.history().undo().map(step -> CommandResult.ok(workspace().state()))
                    .orElseGet(() -> CommandResult.failed(workspace().state(), "Es gibt nichts mehr, was sich rückgängig machen lässt."));
            case PrepareOrder prepare -> prepareOrder(workspace(), prepare);
            case OpenNewsArticle open -> emit(workspace(), state -> new NewsArticleOpened(state.version(), open.articleId()));
            case Connect ignored -> { connection.connect(); yield CommandResult.ok(workspace().state()); }
            case Disconnect ignored -> { connection.disconnect(); yield CommandResult.ok(workspace().state()); }
        };
    }

    // ── Selection ──────────────────────────────────────────────

    private CommandResult selectInstrument(Workspace workspace, SelectInstrument command) {
        String key = sequenceKey(workspace, command.group());
        long sequence = nextSequence(key);
        Instrument instrument = command.instrument() != null ? completeMasterData(command.instrument())
                : resolveInstrument(command.instrumentId()).orElse(null);
        if (instrument == null) {
            return failSelection(workspace, command.group(), "Instrument nicht gefunden: " + command.instrumentId());
        }
        Listing listing = command.listing();
        if (listing == null) listing = chooseListing(instrument).orElse(null);
        if (isStale(key, sequence)) return CommandResult.ok(workspace.state());
        Selection selection = new Selection(instrument, listing);
        WorkspaceState next = workspace.update(current -> {
            WorkspaceState updated = current.withSelection(command.group(), selection);
            return new Workspace.Transition(updated, List.of(
                    new InstrumentSelected(updated.version(), command.group(), selection, command.sourcePanelId())));
        });
        if (listing == null) {
            return CommandResult.failed(next, "Kein Handelsplatz für " + instrument.name() + " verfügbar.");
        }
        return CommandResult.ok(next);
    }

    private CommandResult selectListing(Workspace workspace, SelectListing command) {
        WorkspaceState current = workspace.state();
        Selection selection = current.selection(command.group()).orElse(null);
        if (selection == null) return CommandResult.failed(current, "Keine Auswahl in Gruppe " + command.group() + ".");
        String key = sequenceKey(workspace, command.group());
        long sequence = nextSequence(key);
        Listing listing = command.listing();
        if (listing == null) {
            listing = overview.listings(selection.instrument()).stream()
                    .filter(candidate -> candidate.id().value().equals(command.listingId())).findFirst().orElse(null);
        }
        if (listing == null) return failSelection(workspace, command.group(), "Handelsplatz nicht gefunden: " + command.listingId());
        if (!listing.instrumentId().equals(selection.instrument().id())) {
            return CommandResult.failed(current, "Handelsplatz gehört nicht zum ausgewählten Instrument.");
        }
        if (isStale(key, sequence)) return CommandResult.ok(workspace.state());
        // A venue picked by hand is a preference worth remembering for this instrument.
        if (command.sourcePanelId() != null && defaults != null) {
            defaults.rememberManualChoice(selection.instrument().id(), listing.exchangeId());
        }
        Selection updated = selection.withListing(listing);
        return CommandResult.ok(workspace.update(state -> {
            WorkspaceState next = state.withSelection(command.group(), updated);
            return new Workspace.Transition(next, List.of(
                    new ListingSelected(next.version(), command.group(), updated, command.sourcePanelId())));
        }));
    }

    /** A drop or a panel's own search: the panel's own key, or the group it is explicitly linked to. */
    private CommandResult assignInstrument(Workspace workspace, AssignInstrument command) {
        Optional<PanelState> panel = workspace.state().panel(command.panelId());
        if (panel.isEmpty()) return CommandResult.failed(workspace.state(), "Panel nicht gefunden: " + command.panelId());
        // A side window that follows the focus is pinned by a deliberate choice: only it changes.
        boolean pin = panel.get().followsFocus();
        if (pin) linkPanel(workspace, new LinkPanel(command.panelId(), null));
        PanelState target = workspace.state().panel(command.panelId()).orElseThrow();
        CommandResult result = selectInstrument(workspace, new SelectInstrument(target.selectionGroup(),
                command.instrument(), command.listing(), command.instrumentId(), null));
        if (!result.ok() && pin) linkPanel(workspace, new LinkPanel(command.panelId(), WorkspaceState.FOCUS_GROUP));
        return result.ok() ? CommandResult.ok(result.state(), command.panelId()) : result;
    }

    /**
     * Keep the focus group on the instrument of the focused central window, so every side window
     * that follows the focus shows it. Before the user focused a window in this session, the last
     * central window with an instrument stands in, unless the focus group has its own already.
     */
    private void followFocus(Workspace workspace) {
        WorkspaceState state = workspace.state();
        String key = focusGroups.get(state.perspectiveId());
        List<PanelState> central = state.panels().stream()
                .filter(panel -> panel.kind().instrumentBound() && state.inCenter(panel.panelId())).toList();
        Optional<Selection> focused;
        if (key != null && central.stream().anyMatch(panel -> key.equals(panel.selectionGroup()))) {
            focused = state.selection(key);
        } else if (key == null && state.selection(WorkspaceState.FOCUS_GROUP).isEmpty()
                && perspectives.pendingSelection(state.perspectiveId(), WorkspaceState.FOCUS_GROUP).isEmpty()) {
            focused = central.stream().map(panel -> state.selection(panel.selectionGroup()))
                    .flatMap(Optional::stream).reduce((first, last) -> last);
        } else {
            focused = Optional.empty();
        }
        if (focused.isEmpty() || focused.equals(state.selection(WorkspaceState.FOCUS_GROUP))) return;
        selectInstrument(workspace, new SelectInstrument(WorkspaceState.FOCUS_GROUP, focused.get().instrument(),
                focused.get().listing(), null, null));
    }

    /**
     * A window that arrives in a side slot follows the focus; one that leaves for the centre keeps
     * the instrument it shows as its own.
     */
    private void placeFollower(Workspace workspace, String panelId) {
        WorkspaceState state = workspace.state();
        Optional<PanelState> panel = state.panel(panelId);
        if (panel.isEmpty() || !panel.get().kind().instrumentBound()) return;
        boolean side = !state.inCenter(panelId);
        if (side && !panel.get().followsFocus() && (!panel.get().linked() || WorkspaceState.DEFAULT_GROUP.equals(panel.get().group()))) {
            linkPanel(workspace, new LinkPanel(panelId, WorkspaceState.FOCUS_GROUP));
        } else if (!side && panel.get().followsFocus()) {
            linkPanel(workspace, new LinkPanel(panelId, null));
        }
    }

    /**
     * A fresh instrument window (menu, shortcut) starts with the instrument in focus: the one of the
     * window the user worked in last, else the main group's. It stays unlinked and can be changed by
     * search or drop; only without any instrument in focus does it start empty.
     */
    private CommandResult openPanelWithFocus(Workspace workspace, OpenPanel command) {
        CommandResult opened = openPanelWithFocusUnplaced(workspace, command);
        if (opened.ok() && opened.reference() != null) placeFollower(workspace, opened.reference());
        return opened;
    }

    private CommandResult openPanelWithFocusUnplaced(Workspace workspace, OpenPanel command) {
        if (command.group() != null || command.focusExisting() || !command.kind().instrumentBound()) {
            return openPanel(workspace, command);
        }
        Optional<Selection> focus = focusSelection(workspace.state());
        if (focus.isEmpty()) {
            // A chart is opened for an instrument; an empty chart window is not offered.
            if (command.kind() == PanelKind.CHART) {
                return CommandResult.failed(workspace.state(),
                        "Kein Instrument gewählt. Ein Chart öffnet sich per Doppelklick in der Watchlist oder über die Suche.");
            }
            return openPanel(workspace, command);
        }
        return openInstrumentPanel(workspace, new OpenInstrumentPanel(command.kind(), focus.get().instrument(),
                focus.get().listing(), null));
    }

    /** The instrument in focus of a perspective, if any. */
    public Optional<Selection> focusSelection(WorkspaceState state) {
        String group = focusGroups.get(state.perspectiveId());
        return Optional.ofNullable(group).flatMap(state::selection)
                .or(() -> state.selection(WorkspaceState.DEFAULT_GROUP));
    }

    private void rememberFocus(WorkspaceCommand command, CommandResult result) {
        WorkspaceState state = result.state();
        String group = switch (command) {
            case SelectInstrument select -> select.group();
            case SelectListing select -> select.group();
            case AssignInstrument assign -> state.panel(assign.panelId()).map(PanelState::selectionGroup).orElse(null);
            case OpenInstrumentPanel open -> result.reference() == null ? null : PanelState.ownGroup(result.reference());
            case OpenPanel open -> state.panel(String.valueOf(result.reference()))
                    .filter(panel -> panel.kind().instrumentBound()).map(PanelState::selectionGroup).orElse(null);
            case FocusPanel focus -> state.panel(focus.panelId()).filter(panel -> panel.kind().instrumentBound())
                    .map(PanelState::selectionGroup).orElse(null);
            default -> null;
        };
        // Only a window that shows an instrument moves the focus; an empty one keeps the last instrument.
        if (group != null && state.selection(group).isPresent()) focusGroups.put(state.perspectiveId(), group);
    }

    /** A new independent window that starts with the given instrument; no other window changes. */
    private CommandResult openInstrumentPanel(Workspace workspace, OpenInstrumentPanel command) {
        Instrument instrument = command.instrument() != null ? command.instrument()
                : resolveInstrument(command.instrumentId()).orElse(null);
        if (instrument == null) {
            return CommandResult.failed(workspace.state(), "Instrument nicht gefunden: " + command.instrumentId());
        }
        PanelSettings settings = null;
        if (command.kind() == PanelKind.CHART) {
            if (defaults != null) settings = defaults.policy().chartDefaults(instrument);
            settings = withDefaultProfile(settings);
        }
        CommandResult opened = openPanel(workspace, new OpenPanel(command.kind(), null, settings, false));
        String panelId = opened.reference();
        if (!opened.ok() || panelId == null) return opened;
        CommandResult selected = selectInstrument(workspace, new SelectInstrument(PanelState.ownGroup(panelId),
                instrument, command.listing(), null, null));
        return selected.ok() ? CommandResult.ok(selected.state(), panelId) : selected;
    }

    private Optional<Instrument> resolveInstrument(String instrumentId) {
        // A broker instrument id (depot position, order, restored perspective) has its own details.
        Optional<Instrument> direct = masterData.lookup(instrumentId);
        if (direct.isPresent()) return direct.map(this::completeMasterData);
        List<Instrument> found = overview.findInstruments(instrumentId).instruments();
        return found.stream().filter(candidate -> candidate.id().equalsIgnoreCase(instrumentId)).findFirst()
                .or(() -> found.stream().filter(candidate -> candidate.wkn().equalsIgnoreCase(instrumentId)
                        || candidate.isin().equalsIgnoreCase(instrumentId)).findFirst())
                // The broker search may answer an ISIN without echoing it (TBMX carries none): one hit is the one.
                .or(() -> found.size() == 1 ? Optional.of(found.get(0)) : Optional.empty())
                .map(this::completeMasterData);
    }

    /**
     * Complete ISIN, WKN, type and venues of a selected instrument once, centrally, so every
     * panel of the group sees the same master data; older watchlist entries learn the ISIN too.
     */
    private Instrument completeMasterData(Instrument instrument) {
        Instrument completed = masterData.complete(instrument);
        if (watchlists != null && completed != null && !completed.isin().isEmpty()) {
            try {
                watchlists.completeMasterData(completed.id(), completed.isin(), completed.wkn());
            } catch (RuntimeException ignored) {
                // Saving the watchlist is a convenience; the selection must not fail because of it.
            }
        }
        return completed;
    }

    private Optional<Listing> chooseListing(Instrument instrument) {
        if (instrument.exchangeIds().isEmpty()) return Optional.empty();
        return listingPreference.choose(instrument, overview.listings(instrument));
    }

    private static String sequenceKey(Workspace workspace, String group) {
        return workspace.state().perspectiveId() + "/" + group;
    }

    private long nextSequence(String key) {
        return selectionSequence.computeIfAbsent(key, ignored -> new AtomicLong()).incrementAndGet();
    }

    private boolean isStale(String key, long sequence) {
        return selectionSequence.get(key).get() != sequence;
    }

    private CommandResult failSelection(Workspace workspace, String group, String message) {
        WorkspaceState state = workspace.update(current -> new Workspace.Transition(current,
                List.of(new SelectionFailed(current.version(), group, message))));
        return CommandResult.failed(state, message);
    }

    /**
     * Resolve what the perspective still waits for. A reference that cannot be resolved now, e.g.
     * because the start came before the login, stays and is tried again with the next connection.
     */
    private void restoreSelections(String perspectiveId) {
        Workspace workspace = perspectives.workspace(perspectiveId).orElse(null);
        if (workspace == null) return;
        perspectives.pendingSelections(perspectiveId).forEach((group, reference) -> {
            WorkspaceState state = workspace.state();
            boolean windowGone = PanelState.isOwnGroup(group)
                    && state.panels().stream().noneMatch(panel -> group.equals(panel.selectionGroup()));
            // A choice made in the meantime wins over the stored one.
            if (windowGone || state.selection(group).isPresent()) {
                perspectives.settlePendingSelection(perspectiveId, group);
                return;
            }
            // Without a session the lookup can only fail; wait for the login instead of reporting that.
            if (connectionState != ConnectionState.CONNECTED) return;
            try {
                selectInstrument(workspace, SelectInstrument.byId(group, reference.instrumentId()));
                if (workspace.state().selection(group).isEmpty()) return;
                perspectives.settlePendingSelection(perspectiveId, group);
                if (reference.listingId() != null) {
                    selectListing(workspace, new SelectListing(group, null, reference.listingId(), null));
                }
            } catch (RuntimeException failure) {
                failSelection(workspace, group, message(failure));
            }
        });
        followFocus(workspace);
    }

    // ── Panels ─────────────────────────────────────────────────

    /**
     * Open a panel or bring the existing one forward. Single-instance kinds are matched by kind
     * alone; multi-instance kinds by kind and group unless {@code focusExisting} is off, which
     * deliberately opens an additional view. A found slot panel is shown in its slot, a found
     * window is focused. The first panel of a side kind goes to its default slot; additional
     * instances open as windows in the centre.
     */
    /**
     * Whether an open panel is the view a group asks for. Group A stands for the main view, which
     * a side window now shows by following the focus, or a window keeps as its own instrument.
     */
    private static boolean sameView(PanelState panel, String group) {
        if (Objects.equals(panel.group(), group)) return true;
        return WorkspaceState.DEFAULT_GROUP.equals(group) && (panel.followsFocus() || !panel.linked());
    }

    private CommandResult openPanel(Workspace workspace, OpenPanel command) {
        String[] reference = new String[1];
        WorkspaceState next = workspace.update(current -> {
            Optional<PanelState> existing = command.kind().multiInstance()
                    ? (command.focusExisting() ? current.panels().stream()
                            .filter(panel -> panel.kind() == command.kind() && sameView(panel, command.group()))
                            .findFirst() : Optional.empty())
                    : current.panelOfKind(command.kind());
            if (existing.isPresent()) {
                String id = existing.get().panelId();
                reference[0] = id;
                if (current.inCenter(id)) return restoreAndFocus(current, id);
                if (current.tools().isOpen(id)) return Workspace.Transition.unchanged(current);
                WorkspaceState shown = current.withTools(current.tools().withOpen(id, true));
                return new Workspace.Transition(shown, List.of(new ToolsChanged(shown.version(), shown.tools())));
            }
            PanelSettings settings = command.settings();
            if (settings == null && command.kind() == PanelKind.CHART && defaults != null) {
                settings = defaults.policy().chartDefaults(current.selection(command.group())
                        .map(Selection::instrument).orElse(null));
            }
            if (command.settings() == null && command.kind() == PanelKind.CHART) settings = withDefaultProfile(settings);
            PanelState panel = new PanelState(newPanelId(command.kind()), command.kind(), command.group(),
                    settings, nextRow(current), 0, false);
            reference[0] = panel.panelId();
            List<PanelState> panels = new ArrayList<>(current.panels());
            panels.add(panel);
            List<WorkspaceEvent> events = new ArrayList<>();
            WorkspaceState updated = current.withPanels(panels);
            events.add(new PanelOpened(updated.version(), panel));
            Optional<String> slot = current.panelOfKind(command.kind()).isPresent()
                    ? Optional.empty() : PerspectiveTemplates.defaultPlacement(command.kind());
            if (slot.isPresent()) {
                updated = updated.withTools(updated.tools().withTool(panel.panelId(), slot.get()).withOpen(panel.panelId(), true));
                events.add(new ToolsChanged(updated.version(), updated.tools()));
            }
            CentralWindows.Area area = area(current.perspectiveId());
            if (area != null) updated = CentralWindows.placeNew(updated, area, events);
            return new Workspace.Transition(updated, events);
        });
        return CommandResult.ok(next, reference[0]);
    }

    /** Explicit settings win; a failing profile store never blocks opening a chart. */
    private PanelSettings withDefaultProfile(PanelSettings settings) {
        if (indicatorProfiles == null) return settings;
        try {
            return indicatorProfiles.defaultProfile()
                    .<PanelSettings>map(profile -> profile.applyTo(settings instanceof ChartSettings chart ? chart : null))
                    .orElse(settings);
        } catch (RuntimeException failure) {
            return settings;
        }
    }

    private CommandResult closePanel(Workspace workspace, String panelId) {
        WorkspaceState next = workspace.update(current -> {
            if (current.panel(panelId).isEmpty()) return Workspace.Transition.unchanged(current);
            PanelState gone = current.panel(panelId).get();
            List<PanelState> panels = new ArrayList<>(current.panels());
            panels.removeIf(panel -> panel.panelId().equals(panelId));
            List<WorkspaceEvent> events = new ArrayList<>();
            // The panel's own instrument goes with it; shared groups stay for their other panels.
            WorkspaceState updated = current.withoutSelection(PanelState.ownGroup(panelId)).withPanels(panels);
            events.add(new PanelClosed(updated.version(), panelId));
            if (!current.inCenter(panelId)) {
                updated = updated.withTools(updated.tools().without(panelId));
                events.add(new ToolsChanged(updated.version(), updated.tools()));
            } else {
                updated = CentralWindows.closeGap(updated, gone, areaOrUsual(current.perspectiveId()), events);
            }
            return new Workspace.Transition(updated, events);
        });
        return CommandResult.ok(next);
    }

    /** A panel id, or a kind id such as {@code "order"} standing for the first panel of that kind. */
    private static Optional<PanelState> resolvePanel(WorkspaceState state, String reference) {
        Optional<PanelState> byId = state.panel(reference);
        if (byId.isPresent()) return byId;
        return PanelKind.parse(reference).flatMap(state::panelOfKind);
    }

    private CommandResult showTool(Workspace workspace, ShowTool command) {
        Optional<PanelState> panel = resolvePanel(workspace.state(), command.toolId());
        if (panel.isEmpty()) {
            Optional<PanelKind> kind = PanelKind.parse(command.toolId());
            if (kind.isPresent() && command.visible()) {
                return openPanel(workspace, new OpenPanel(kind.get(), WorkspaceState.DEFAULT_GROUP, null, true));
            }
            return CommandResult.failed(workspace.state(), "Panel nicht gefunden: " + command.toolId());
        }
        String id = panel.get().panelId();
        if (workspace.state().inCenter(id)) {
            return command.visible()
                    ? focusWindow(workspace, id)
                    : CommandResult.failed(workspace.state(), "Fenster in der Mitte werden geschlossen, nicht ausgeblendet.");
        }
        return tools(workspace, tools -> tools.withOpen(id, command.visible()));
    }

    private CommandResult moveTool(Workspace workspace, MoveTool command) {
        Optional<PanelState> panel = resolvePanel(workspace.state(), command.toolId());
        if (panel.isEmpty()) return CommandResult.failed(workspace.state(), "Panel nicht gefunden: " + command.toolId());
        boolean wasCentral = workspace.state().inCenter(panel.get().panelId());
        CommandResult moved = moveToolUnplaced(workspace, command, panel.get().panelId());
        // Only a change between centre and side changes what the window follows; slot to slot keeps it.
        if (moved.ok() && wasCentral != workspace.state().inCenter(panel.get().panelId())) {
            placeFollower(workspace, panel.get().panelId());
        }
        return CommandResult.ok(workspace.state(), moved.reference());
    }

    private CommandResult moveToolUnplaced(Workspace workspace, MoveTool command, String id) {
        // A parked window leaves the status bar whichever way it is moved: into a slot or back
        // into the centre, where it reappears in its previous frame.
        return CommandResult.ok(workspace.update(current -> {
            List<WorkspaceEvent> events = new ArrayList<>();
            WorkspaceState updated = current;
            PanelState state = current.panel(id).orElseThrow();
            if (state.minimized()) {
                updated = updated.withPanel(state.withMinimized(false));
                events.add(new PanelMinimized(updated.version(), state.withMinimized(false)));
            }
            ToolArrangement tools = ToolArrangement.CENTER.equals(command.slot()) ? updated.tools().without(id)
                    : updated.tools().placed(id, command.slot(), command.index()).withOpen(id, true);
            if (!tools.equals(updated.tools())) {
                boolean wasCentral = updated.inCenter(id);
                updated = updated.withTools(tools);
                events.add(new ToolsChanged(updated.version(), tools));
                CentralWindows.Area area = areaOrUsual(current.perspectiveId());
                if (wasCentral && !updated.inCenter(id)) updated = CentralWindows.closeGap(updated, state, area, events);
                if (!wasCentral && updated.inCenter(id)) updated = CentralWindows.bringBack(updated, id, area, events);
            }
            if (ToolArrangement.CENTER.equals(command.slot()) && !events.isEmpty()) {
                events.add(new PanelFocused(updated.version(), id));
            }
            return events.isEmpty() ? Workspace.Transition.unchanged(current) : new Workspace.Transition(updated, events);
        }));
    }

    private CommandResult minimizePanel(Workspace workspace, MinimizePanel command) {
        WorkspaceState current = workspace.state();
        if (current.panel(command.panelId()).isEmpty()) {
            return CommandResult.failed(current, "Panel nicht gefunden: " + command.panelId());
        }
        if (command.minimized() && !current.inCenter(command.panelId())) {
            return CommandResult.failed(current, "Nur Fenster in der Mitte können minimiert werden.");
        }
        if (!command.minimized()) return focusWindow(workspace, command.panelId());
        return updatePanel(workspace, command.panelId(), panel -> panel.withMinimized(true),
                (version, panel) -> new PanelMinimized(version, panel));
    }

    /** Bring a window forward; a minimized one first comes back from the status bar. */
    private CommandResult focusWindow(Workspace workspace, String panelId) {
        return CommandResult.ok(workspace.update(current -> current.panel(panelId).isPresent()
                ? restoreAndFocus(current, panelId) : Workspace.Transition.unchanged(current)));
    }

    private static Workspace.Transition restoreAndFocus(WorkspaceState current, String panelId) {
        PanelState panel = current.panel(panelId).orElseThrow();
        if (!panel.minimized()) {
            return new Workspace.Transition(current, List.of(new PanelFocused(current.version(), panelId)));
        }
        PanelState restored = panel.withMinimized(false);
        WorkspaceState updated = current.withPanel(restored);
        return new Workspace.Transition(updated, List.of(new PanelMinimized(updated.version(), restored),
                new PanelFocused(updated.version(), panelId)));
    }

    /**
     * Link a panel to a shared group or make it independent again. Linking to a group without a
     * selection hands the panel's instrument to the group; unlinking keeps the group's instrument
     * as the panel's own, so the window does not go blank either way.
     */
    private CommandResult linkPanel(Workspace workspace, LinkPanel command) {
        String target = command.group() == null || command.group().isBlank() || PanelState.isOwnGroup(command.group())
                ? null : command.group();
        WorkspaceState next = workspace.update(current -> {
            Optional<PanelState> existing = current.panel(command.panelId());
            if (existing.isEmpty() || Objects.equals(existing.get().group(), target)) return Workspace.Transition.unchanged(current);
            PanelState panel = existing.get();
            PanelState changed = panel.withGroup(target);
            Optional<Selection> shown = current.selection(panel.selectionGroup());
            String own = PanelState.ownGroup(panel.panelId());
            WorkspaceState updated = current.withPanel(changed);
            boolean seeded = false;
            if (target == null) {
                if (shown.isPresent()) updated = updated.withSelection(own, shown.get());
            } else {
                updated = updated.withoutSelection(own);
                if (current.selection(target).isEmpty() && shown.isPresent()) {
                    updated = updated.withSelection(target, shown.get());
                    seeded = true;
                }
            }
            List<WorkspaceEvent> events = new ArrayList<>();
            events.add(new PanelConfigured(updated.version(), changed));
            if (seeded) events.add(new InstrumentSelected(updated.version(), target, shown.get(), null));
            return new Workspace.Transition(updated, events);
        });
        return next.panel(command.panelId()).isPresent() ? CommandResult.ok(next)
                : CommandResult.failed(next, "Panel nicht gefunden: " + command.panelId());
    }

    private CommandResult undockPanel(Workspace workspace, UndockPanel command) {
        return updatePanel(workspace, command.panelId(), panel -> panel.withUndocked(command.undocked()),
                (version, panel) -> new PanelDockingChanged(version, panel));
    }

    // ── Places of the central windows ──────────────────────────

    /** The area a perspective was last shown in, else that of any perspective; null before the first one was on screen. */
    private CentralWindows.Area area(String perspectiveId) {
        return areas.getOrDefault(perspectiveId, lastArea);
    }

    private CentralWindows.Area areaOrUsual(String perspectiveId) {
        CentralWindows.Area area = area(perspectiveId);
        return area == null ? CentralWindows.Area.USUAL : area;
    }

    /** A place someone names in pixels is one in the area that is on screen now. */
    private PanelBounds measured(PanelBounds bounds) {
        CentralWindows.Area area = areas.get(workspace().state().perspectiveId());
        return bounds.measured() || area == null ? bounds : bounds.in(area.width(), area.height());
    }

    private CommandResult placeWindows(PlaceWindows command) {
        CentralWindows.Area area = new CentralWindows.Area(command.areaWidth(), command.areaHeight(), command.gap());
        Optional<Workspace> workspace = perspectives.workspace(command.perspectiveId());
        // Closed in the meantime: there is nothing left to place.
        if (workspace.isEmpty()) return CommandResult.ok(workspace().state());
        areas.put(command.perspectiveId(), area);
        lastArea = area;
        return CommandResult.ok(workspace.get().update(current -> {
            List<WorkspaceEvent> events = new ArrayList<>();
            WorkspaceState updated = command.settled() ? CentralWindows.measure(current, area, events) : current;
            updated = CentralWindows.placeNew(updated, area, events);
            return events.isEmpty() ? Workspace.Transition.unchanged(current) : new Workspace.Transition(updated, events);
        }));
    }

    private CommandResult arrangeWindows(Workspace workspace, ArrangeWindows command) {
        return CommandResult.ok(workspace.update(current -> {
            List<WorkspaceEvent> events = new ArrayList<>();
            WorkspaceState updated = CentralWindows.arrange(current, command.arrangement(), lastWindow.get(current.perspectiveId()),
                    areaOrUsual(current.perspectiveId()), events);
            return events.isEmpty() ? Workspace.Transition.unchanged(current) : new Workspace.Transition(updated, events);
        }));
    }

    /** The window the user worked in last is the main one when all windows are put in order. */
    private void rememberWindow(WorkspaceCommand command, CommandResult result) {
        String panelId = switch (command) {
            case FocusPanel focus -> focus.panelId();
            case OpenPanel open -> result.reference();
            case OpenInstrumentPanel open -> result.reference();
            case MovePanel move -> move.panelId();
            case SnapPanel snap -> snap.panelId();
            default -> null;
        };
        WorkspaceState state = workspace().state();
        if (panelId != null && state.panel(panelId).isPresent() && state.inCenter(panelId)) lastWindow.put(state.perspectiveId(), panelId);
    }

    private CommandResult configureChart(Workspace workspace, ConfigureChart command) {
        WorkspaceState next = workspace.update(current -> {
            List<PanelState> panels = new ArrayList<>();
            List<PanelState> changed = new ArrayList<>();
            for (PanelState panel : current.panels()) {
                boolean addressed = panel.kind() == PanelKind.CHART && (panel.panelId().equals(command.panelId())
                        || (command.panelId() == null && Objects.equals(panel.group(), command.group())));
                if (addressed && panel.settings() instanceof ChartSettings settings) {
                    PanelState patched = panel.withSettings(patch(settings, command));
                    panels.add(patched);
                    if (!patched.equals(panel)) changed.add(patched);
                } else {
                    panels.add(panel);
                }
            }
            if (changed.isEmpty()) return Workspace.Transition.unchanged(current);
            WorkspaceState updated = current.withPanels(panels);
            List<WorkspaceEvent> events = new ArrayList<>();
            for (PanelState panel : changed) events.add(new PanelConfigured(updated.version(), panel));
            return new Workspace.Transition(updated, events);
        });
        return CommandResult.ok(next);
    }

    private static ChartSettings patch(ChartSettings settings, ConfigureChart command) {
        ChartSettings updated = settings;
        if (command.range() != null) updated = updated.withRange(command.range());
        if (command.period() != null) updated = updated.withPeriod(command.period());
        if (command.style() != null) updated = updated.withStyle(command.style());
        if (command.showVolume() != null) updated = updated.withShowVolume(command.showVolume());
        if (command.overlays() != null) updated = updated.withOverlays(command.overlays());
        if (command.analysis() != null) updated = updated.withAnalysis(command.analysis());
        if (command.contributions() != null) updated = updated.withContributions(command.contributions());
        return updated;
    }

    private CommandResult configureNews(Workspace workspace, ConfigureNews command) {
        return updatePanel(workspace, command.panelId(), panel -> panel.kind() == PanelKind.NEWS
                        ? panel.withSettings(configured(panel.settings(), command)) : panel,
                (version, panel) -> new PanelConfigured(version, panel));
    }

    private static NewsSettings configured(PanelSettings current, ConfigureNews command) {
        NewsSettings updated = current instanceof NewsSettings news ? news
                : (NewsSettings) PanelSettings.defaultsFor(PanelKind.NEWS);
        if (command.onlySelectedInstrument() != null) {
            updated = updated.withOnlySelectedInstrument(command.onlySelectedInstrument());
        }
        if (command.period() != null) updated = updated.withPeriod(command.period());
        if (command.sources() != null) updated = updated.withSources(command.sources());
        if (command.countries() != null) updated = updated.withCountries(command.countries());
        return updated;
    }

    private CommandResult configureTimeAndSales(Workspace workspace, ConfigureTimeAndSales command) {
        return updatePanel(workspace, command.panelId(), panel -> {
            if (panel.kind() != PanelKind.TIME_AND_SALES) return panel;
            PanelSettings.TimeAndSalesSettings current = panel.settings() instanceof PanelSettings.TimeAndSalesSettings settings
                    ? settings : PanelSettings.TimeAndSalesSettings.defaults();
            return panel.withSettings(new PanelSettings.TimeAndSalesSettings(
                    command.window() != null ? command.window() : current.window(),
                    command.minimumSize() != null ? command.minimumSize() : current.minimumSize()));
        }, (version, panel) -> new PanelConfigured(version, panel));
    }

    private CommandResult updatePanel(Workspace workspace, String panelId,
                                      java.util.function.UnaryOperator<PanelState> change,
                                      java.util.function.BiFunction<Long, PanelState, WorkspaceEvent> event) {
        WorkspaceState next = workspace.update(current -> {
            Optional<PanelState> existing = current.panel(panelId);
            if (existing.isEmpty()) return Workspace.Transition.unchanged(current);
            PanelState changed = change.apply(existing.get());
            if (changed.equals(existing.get())) return Workspace.Transition.unchanged(current);
            WorkspaceState updated = current.withPanel(changed);
            return new Workspace.Transition(updated, List.of(event.apply(updated.version(), changed)));
        });
        return next.panel(panelId).isPresent() ? CommandResult.ok(next)
                : CommandResult.failed(next, "Panel nicht gefunden: " + panelId);
    }

    private String newPanelId(PanelKind kind) {
        return kind.name().toLowerCase() + "-" + panelIds.incrementAndGet();
    }

    private static int nextRow(WorkspaceState state) {
        return state.panels().stream().mapToInt(PanelState::row).max().orElse(-1) + 1;
    }

    // ── Tools ──────────────────────────────────────────────────

    private CommandResult tools(Workspace workspace, java.util.function.UnaryOperator<ToolArrangement> change) {
        return CommandResult.ok(workspace.update(current -> {
            ToolArrangement updated = change.apply(current.tools());
            if (updated.equals(current.tools())) return Workspace.Transition.unchanged(current);
            WorkspaceState next = current.withTools(updated);
            return new Workspace.Transition(next, List.of(new ToolsChanged(next.version(), updated)));
        }));
    }

    // ── Watchlist, order, news ─────────────────────────────────

    private CommandResult addToWatchlist(Workspace workspace, AddToWatchlist command) {
        if (watchlists == null) return CommandResult.failed(workspace.state(), "Watchlists nicht verfügbar.");
        String name = command.instrumentName() == null ? command.listing().instrumentId() : command.instrumentName();
        var updated = watchlists.add(command.watchlistId(), new WatchlistEntry(name, command.listing(), "", command.isin(), command.wkn()));
        return emit(workspace, state -> new WatchlistChanged(state.version(), updated.id()));
    }

    private CommandResult removeFromWatchlist(Workspace workspace, RemoveFromWatchlist command) {
        if (watchlists == null) return CommandResult.failed(workspace.state(), "Watchlists nicht verfügbar.");
        var updated = watchlists.remove(command.watchlistId(), new ListingId(command.listingId()));
        return emit(workspace, state -> new WatchlistChanged(state.version(), updated.id()));
    }

    private CommandResult prepareOrder(Workspace workspace, PrepareOrder command) {
        WorkspaceState next = workspace.update(current -> {
            if (current.selection(command.group()).isEmpty()) return Workspace.Transition.unchanged(current);
            List<WorkspaceEvent> events = new ArrayList<>();
            WorkspaceState updated = current;
            Optional<PanelState> order = current.panelOfKind(PanelKind.ORDER);
            if (order.isPresent() && !current.inCenter(order.get().panelId()) && !current.tools().isOpen(order.get().panelId())) {
                updated = current.withTools(current.tools().withOpen(order.get().panelId(), true));
                events.add(new ToolsChanged(updated.version(), updated.tools()));
            }
            events.add(new OrderDraftPrepared(updated.version(), command.group(), command.side(), command.type(),
                    command.quantity(), command.limit(), command.stop(), command.validUntil()));
            return new Workspace.Transition(updated, events);
        });
        return next.selection(command.group()).isPresent() ? CommandResult.ok(next)
                : CommandResult.failed(next, "Keine Auswahl in Gruppe " + command.group() + ".");
    }

    private CommandResult emit(Workspace workspace, java.util.function.Function<WorkspaceState, WorkspaceEvent> event) {
        return CommandResult.ok(workspace.update(current ->
                new Workspace.Transition(current, List.of(event.apply(current)))));
    }

    private static String message(RuntimeException failure) {
        String message = failure.getMessage();
        String text = message == null || message.isBlank() ? "Vorgang fehlgeschlagen." : message;
        Throwable cause = failure.getCause();
        if (cause != null && cause.getMessage() != null && !cause.getMessage().isBlank()) {
            text += " (" + cause.getClass().getSimpleName() + ": " + cause.getMessage() + ")";
        }
        return text;
    }
}
