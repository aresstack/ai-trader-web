package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.*;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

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
    private com.aresstack.aitrader.application.chart.template.ChartTemplates chartTemplates;
    private final Map<String, AtomicLong> selectionSequence = new ConcurrentHashMap<>();
    private final AtomicLong panelIds = new AtomicLong();
    private final AtomicLong tabIds = new AtomicLong();
    /** Which window has the focus and therefore leads the linked ones. */
    private final ActiveWindows activeWindows = new ActiveWindows();
    /** The central area of every perspective that was on screen, by perspective id. */
    private final Map<String, CentralWindows.Area> areas = new ConcurrentHashMap<>();
    private volatile CentralWindows.Area lastArea;
    /** The ids of the perspectives that keep their instruments to themselves, see {@link CreatePerspective}. */
    private final Set<String> apart = ConcurrentHashMap.newKeySet();
    /** The perspective used last that is not apart: what its groups are narrowed to holds in all the others. */
    private volatile Workspace common;
    /** Held while lists are narrowed, so that of two choices at a time none gets lost. */
    private final Object scopeLock = new Object();
    /** The perspective a command is about, while it is carried out and another one is on screen; see {@link #aside}. */
    private final ThreadLocal<Workspace> acting = new ThreadLocal<>();
    /** Held while the chart for a pick is looked for, so that two picks at a time open one chart. */
    private final Object chartLock = new Object();
    private volatile ConnectionState connectionState = ConnectionState.DISCONNECTED;
    private final WayBack wayBack;
    private final TabMoves tabMoves;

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
        wayBack = new WayBack(perspectives, this::workspace, watchlists, this::areaOrUsual, this::handle, this::restoreSelections, activeWindows::brought);
        tabMoves = new TabMoves(perspectives, activeWindows, this::areaOrUsual, this::claim, this::restoreSelections);
        perspectives.observe(event -> {
            if (event instanceof PerspectiveEvent.Opened opened) executor.execute(() -> restoreSelections(opened.perspective().id()));
        });
    }

    /** Rule-based defaults for venues and new charts; also records manual venue choices. */
    public WorkspaceCommandBus withDefaults(com.aresstack.aitrader.application.defaults.Defaults value) {
        this.defaults = value;
        return this;
    }

    /** The chart templates; the one chosen for a kind of security is what new charts of it start with. */
    public WorkspaceCommandBus withChartTemplates(com.aresstack.aitrader.application.chart.template.ChartTemplates value) {
        this.chartTemplates = value;
        // A perspective brings its own periods, e.g. today beside the month: only the rest comes from the template.
        perspectives.setFreshChartSettings(value == null ? null
                : chart -> fresh(null, chart).withRange(chart.range()).withPeriod(chart.period()));
        return this;
    }

    public Perspectives perspectives() {
        return perspectives;
    }

    /** The workspace a command is about: that of the active perspective, or of the window it comes from. */
    public Workspace workspace() {
        Workspace aside = acting.get();
        return aside == null ? perspectives.active() : aside;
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

    private CommandResult handle(WorkspaceCommand issued) {
        Workspace aside = aside(issued).orElse(null), outer = acting.get();
        if (aside == null) return carryOut(issued);
        acting.set(aside);
        CommandResult result;
        try {
            result = carryOut(issued);
        } finally {
            acting.set(outer);
        }
        // It goes into the main window, and the user sees where: its own perspective comes with it.
        boolean comesIn = issued instanceof UndockPanel dock && !dock.undocked() || issued instanceof MoveTool;
        return comesIn && result.ok() ? handle(new ActivatePerspective(aside.state().perspectiveId())) : result;
    }

    /** The perspective of the window a command is about, when another one is on screen. */
    private Optional<Workspace> aside(WorkspaceCommand command) {
        Predicate<PanelState> meant = switch (command) {
            case OfWindow about -> panel -> panel.panelId().equals(about.panelId());
            case SelectInstrument select -> panel -> panel.panelId().equals(select.sourcePanelId()) || PanelState.belongsTo(panel.panelId(), select.group());
            case SelectListing select -> panel -> panel.panelId().equals(select.sourcePanelId()) || PanelState.belongsTo(panel.panelId(), select.group());
            case MoveTool move -> panel -> panel.panelId().equals(move.toolId());
            default -> panel -> false;
        };
        if (perspectives.active().state().panels().stream().anyMatch(meant)) return Optional.empty();
        return perspectives.ids().stream().flatMap(id -> perspectives.workspace(id).stream())
                .filter(workspace -> workspace.state().panels().stream().anyMatch(meant)).findFirst();
    }

    private CommandResult carryOut(WorkspaceCommand issued) {
        Workspace before = workspace();
        if (before == perspectives.active() && !apart.contains(before.state().perspectiveId())) common = before;
        WorkspaceCommand command = addressed(before.state(), issued);
        Map<String, Selection> colours = colours(before.state());
        var step = wayBack.before(command);
        CommandResult result = dispatch(command);
        if (!result.ok()) return result;
        rememberFocus(command, result);
        Workspace shown = workspace();
        if (command instanceof ActivatePerspective || command instanceof CreatePerspective || command instanceof ClosePerspective) {
            if (shown != before) takeAlong(before, shown);
            if (command instanceof ClosePerspective close) activeWindows.forget(close.perspectiveId());
        }
        if (command instanceof Undo) joinColours(shown);
        if (shown != before && common != null) takeScopes(common, shown);
        // Another venue for the picked one, e.g. in the order ticket, reaches the followers only while they show it.
        boolean picked = command instanceof SelectInstrument select && WorkspaceState.DEFAULT_GROUP.equals(select.group())
                || command instanceof SelectListing choice && WorkspaceState.DEFAULT_GROUP.equals(choice.group())
                && leadingWindow(shown.state()).isEmpty();
        followFocus(shown, picked);
        // Windows that were not the user's own, such as those of a lesson, do not come back.
        boolean lent = command instanceof ClosePerspective close && apart.contains(close.perspectiveId());
        if (!lent) Optional.ofNullable(step.get()).ifPresent(perspectives.history()::add);
        // The chart comes last: one that opens for the pick starts with it and loads nothing else before.
        String reference = issued instanceof PickInstrument pick ? showChart(shown.state(), pick) : result.reference();
        if (shown == before) spreadColours(shown, colours);
        spreadFocus(shown);
        return CommandResult.ok(shown.state(), reference);
    }

    private CommandResult dispatch(WorkspaceCommand command) {
        return switch (command) {
            case SelectInstrument select -> selectInstrument(workspace(), select);
            case SelectListing select -> selectListing(workspace(), select);
            // Only one that changes no window gets here; its chart is all there is to it, see showChart.
            case PickInstrument ignored -> CommandResult.ok(workspace().state());
            case TurnToInstrument turn -> dispatch(addressed(workspace().state(), turn));
            case ShowPlace show -> narrow(workspace(), show.panelId(), scope -> scope.withPlace(show.place()));
            case ShowBranch show -> narrow(workspace(), show.panelId(), scope -> scope.withBranch(show.branch()));
            case OpenPanel open -> openFresh(workspace(), open);
            case ClosePanel close -> closePanel(workspace(), close.panelId());
            case UndockPanel undock -> undockPanel(workspace(), undock);
            case PlaceOutside stands -> updatePanel(workspace(), stands.panelId(), panel -> panel.withOutside(stands.place()),
                    (version, panel) -> new PanelMoved(version, panel));
            case PlaceWindows place -> placeWindows(place);
            case ArrangeWindows arrange -> arrangeWindows(workspace(), arrange);
            case MovePanel move -> updatePanel(workspace(), move.panelId(), panel -> panel.withBounds(measured(move.bounds())),
                    (version, panel) -> new PanelMoved(version, panel));
            case SnapPanel snap -> updatePanel(workspace(), snap.panelId(),
                    panel -> panel.withMaximized(false).withBounds(snap.bounds()), (version, panel) -> new PanelMoved(version, panel));
            case MaximizePanel maximize -> maximizePanel(workspace(), maximize);
            case MinimizePanel minimize -> minimizePanel(workspace(), minimize);
            case LinkPanel link -> linkPanel(workspace(), link);
            case OpenTab open -> openTab(workspace(), open);
            case ShowTab show -> showTab(workspace(), show);
            case CloseTab close -> closeTab(workspace(), close);
            case LinkTab link -> linkTab(workspace(), link);
            case TakeOutTab take -> takeOutTab(workspace(), take);
            case MoveTab move -> moveTab(workspace(), move);
            case AssignInstrument assign -> assignInstrument(workspace(), assign);
            case OpenInstrumentPanel open -> openInstrumentPanel(workspace(), open);
            case FocusPanel focus -> workspace().state().panel(focus.panelId()).isPresent()
                    ? focusWindow(workspace(), focus.panelId())
                    : CommandResult.failed(workspace().state(), "Fenster nicht gefunden: " + focus.panelId());
            case ConfigureChart configure -> configureChart(workspace(), configure);
            case KeepChart keep -> updatePanel(workspace(), keep.panelId(),
                    panel -> panel.settings() instanceof ChartSettings current ? panel.withSettings(keep.settings()
                            .withAnalysis(current.analysis()).withContributions(current.contributions())
                            .withProductPrices(current.productPrices())) : panel,
                    (version, panel) -> new PanelConfigured(version, panel));
            case DressChart dress -> updatePanel(workspace(), dress.panelId(),
                    panel -> panel.settings() instanceof ChartSettings current ? panel.withSettings(dress.settings()
                            .withAnalysis(current.analysis()).withProductPrices(current.productPrices())) : panel,
                    (version, panel) -> new PanelConfigured(version, panel));
            case ConfigureNews configure -> configureNews(workspace(), configure);
            case ConfigureTimeAndSales configure -> configureTimeAndSales(workspace(), configure);
            case ConfigureWatchlist configure -> updatePanel(workspace(), configure.panelId(),
                    panel -> panel.kind() == PanelKind.WATCHLIST ? panel.withSettings(configure.settings()) : panel,
                    (version, panel) -> new PanelConfigured(version, panel));
            case ConfigureCompany configure -> workspace().state().panel(configure.panelId()).filter(panel -> panel.kind() == PanelKind.COMPANY
                            && !panel.tabNames().contains(configure.tab().name())).isPresent()
                    ? CommandResult.failed(workspace().state(), "Der Reiter „" + configure.tab().label() + "“ steht in einem anderen Fenster.")
                    : turnTo(workspace(), configure.panelId(), new PanelSettings.CompanySettings(configure.tab()));
            case ShowQuarters show -> updatePanel(workspace(), show.panelId(), panel -> panel.settings() instanceof PanelSettings.CompanySettings company
                    ? panel.withSettings(company.withQuarters(show.quarters())) : panel, (version, panel) -> new PanelConfigured(version, panel));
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
                if (create.apart()) apart.add(id);
                else apart.remove(id);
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
            case AddManyToWatchlist add -> addToWatchlist(workspace(), add);
            case RemoveFromWatchlist remove -> removeFromWatchlist(workspace(), remove);
            case MoveWatchlistEntries move -> moveWatchlistEntries(workspace(), move);
            case DeleteWatchlist delete -> {
                if (watchlists == null) yield CommandResult.failed(workspace().state(), "Watchlists nicht verfügbar.");
                watchlists.delete(delete.watchlistId());
                yield CommandResult.ok(workspace().state());
            }
            case Undo ignored -> perspectives.history().undo().map(step -> CommandResult.ok(workspace().state()))
                    .orElseGet(() -> CommandResult.failed(workspace().state(), "Es gibt nichts mehr, was sich rückgängig machen lässt."));
            case PrepareOrder prepare -> prepareOrder(prepare);
            case ShowNews show -> {
                CommandResult window = openPanel(workspace(), OpenPanel.of(PanelKind.NEWS));
                if (!window.ok()) yield window;
                yield CommandResult.ok(configureNews(workspace(), new ConfigureNews(window.reference(), show.settings())).state(), window.reference());
            }
            case OpenNewsArticle open -> {
                // An article needs the window it is read in: one that is put away comes back, and without any there is a new one.
                CommandResult window = openPanel(workspace(), OpenPanel.of(PanelKind.NEWS));
                emit(workspace(), state -> new NewsArticleOpened(state.version(), open.articleId()));
                yield window;
            }
            case Connect ignored -> { connection.connect(); yield CommandResult.ok(workspace().state()); }
            case Disconnect ignored -> { connection.disconnect(); yield CommandResult.ok(workspace().state()); }
        };
    }

    // ── Selection ──────────────────────────────────────────────

    private CommandResult selectInstrument(Workspace workspace, SelectInstrument command) {
        long sequence = nextSequence(sequenceKey(workspace, command.group()));
        Instrument instrument = command.instrument() != null ? completeMasterData(command.instrument())
                : resolveInstrument(command.instrumentId()).orElse(null);
        if (instrument == null) {
            return failSelection(workspace, command.group(), "Wertpapier nicht gefunden: " + command.instrumentId());
        }
        Selection selection = command.listing() != null ? new Selection(instrument, command.listing()) : usualSelection(instrument);
        return show(workspace, command.group(), selection, command.sourcePanelId(), sequence);
    }

    private CommandResult show(Workspace workspace, String group, Selection selection) {
        return show(workspace, group, selection, null, nextSequence(sequenceKey(workspace, group)));
    }

    /** @param sequence the claim on the group taken when the choice was made; a newer one wins */
    private CommandResult show(Workspace workspace, String group, Selection selection, String sourcePanelId, long sequence) {
        return show(workspace, group, selection, sourcePanelId, sequence, WorkspaceState::selections);
    }

    /** @param kept what stays of all the instruments of the perspective; the new one comes on top */
    private CommandResult show(Workspace workspace, String group, Selection selection, String sourcePanelId, long sequence,
                               Function<WorkspaceState, Map<String, Selection>> kept) {
        String key = sequenceKey(workspace, group);
        WorkspaceState next = workspace.update(current -> {
            // Checked together with the change, so an older choice never overwrites a newer one.
            if (isStale(key, sequence)) return Workspace.Transition.unchanged(current);
            Map<String, Selection> selections = new LinkedHashMap<>(kept.apply(current));
            selections.put(group, selection);
            WorkspaceState updated = current.withSelections(selections);
            return new Workspace.Transition(updated, List.of(
                    new InstrumentSelected(updated.version(), group, selection, sourcePanelId)));
        });
        if (selection.listing() == null && !isStale(key, sequence)) return CommandResult.failed(next, noVenue(selection.instrument()));
        return CommandResult.ok(next);
    }

    /**
     * The windows linked with each other show something else from now on, and the linked tabs behind the front of a
     * window go along. Only in the window it comes from each of them keeps what it showed.
     *
     * @param leaderId that window; null when it was picked in a list or comes from another perspective
     */
    private void showToFollowers(Workspace workspace, Selection selection, String leaderId, long sequence) {
        String shared = WorkspaceState.FOCUS_GROUP, perspective = workspace.state().perspectiveId();
        boolean known = workspace.state().selection(shared).isPresent();
        WorkspaceState next = show(workspace, shared, selection, null, sequence,
                current -> TabKeys.followed(current.selections(), current.panels(), current.selection(shared).orElse(null), leaderId)).state();
        perspectives.changePendingSelections(perspective, pending ->
                TabKeys.followed(pending, next.panels(), known ? null : pending.get(shared), leaderId));
    }

    /** The linked windows go by another one that shows the same as the last: only tabs that had kept something change. */
    private void gather(Workspace workspace, String leaderId) {
        WorkspaceState state = workspace.state();
        boolean waited = perspectives.changePendingSelections(state.perspectiveId(), pending -> TabKeys.followed(pending, state.panels(), null, leaderId));
        workspace.update(current -> {
            WorkspaceState updated = current.withSelections(TabKeys.followed(current.selections(), current.panels(), null, leaderId));
            if (!waited && updated.selections().equals(current.selections())) return Workspace.Transition.unchanged(current);
            return new Workspace.Transition(updated, updated.panels().stream().filter(panel -> panel.tabs().size() > 1)
                    .<WorkspaceEvent>map(panel -> new PanelConfigured(updated.version(), panel)).toList());
        });
    }

    /**
     * What a window shows once the user named an instrument in it. A chart takes the venue that suits charts,
     * unless the user asked for a particular one.
     *
     * @param listing the venue the instrument came with; null for none
     */
    private Selection selectionFor(PanelKind kind, Instrument instrument, Listing listing, boolean venueChosen) {
        if (listing != null && venueChosen) return new Selection(instrument, listing, true);
        if (kind == PanelKind.CHART && defaults != null) {
            Optional<Listing> suited = Optional.empty();
            try {
                suited = defaults.preselectChartListing(instrument, overview.listings(instrument));
            } catch (RuntimeException unavailable) {
                // The venue it came with will do; without one the usual choice below reports the failure.
            }
            if (suited.isPresent()) return new Selection(instrument, suited.get(), true);
        }
        return listing != null ? new Selection(instrument, listing) : usualSelection(instrument);
    }

    private static String noVenue(Instrument instrument) {
        return "Kein Handelsplatz für " + instrument.name() + " verfügbar.";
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
            return CommandResult.failed(current, "Handelsplatz gehört nicht zum ausgewählten Wertpapier.");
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

    /**
     * A drop or a choice in the window's title. In an unlinked window it replaces the window's own instrument, in
     * a window with a colour that of the whole colour. A window that follows another one is unlinked by it. One that
     * was set to something else, such as the news that matter to everybody, turns to the instrument.
     */
    private CommandResult assignInstrument(Workspace workspace, AssignInstrument command) {
        PanelState panel = workspace.state().panel(command.panelId()).orElse(null);
        if (panel == null) return CommandResult.failed(workspace.state(), "Fenster nicht gefunden: " + command.panelId());
        // A tab has a claim of its own, because the user may turn to another one before the instrument is found.
        String tab = panel.tab(), own = PanelState.ownGroup(panel.panelId()), claimed = tab == null ? own : PanelState.tabGroup(panel.panelId(), tab);
        boolean keeps = panel.followsFocus() || tab != null && !panel.linked();
        String key = sequenceKey(workspace, keeps ? claimed : panel.selectionGroup());
        long sequence = nextSequence(key);
        Instrument instrument = command.instrument() != null ? completeMasterData(command.instrument())
                : resolveInstrument(command.instrumentId()).orElse(null);
        if (instrument == null) {
            return failSelection(workspace, panel.selectionGroup(), "Wertpapier nicht gefunden: " + command.instrumentId());
        }
        Selection selection = selectionFor(panel.kind(), instrument, command.listing(), false);
        if (!keeps) {
            CommandResult result = show(workspace, panel.selectionGroup(), selection, null, sequence);
            if (!result.ok()) return result;
            CommandResult turned = updatePanel(workspace, command.panelId(), WorkspaceCommandBus::turnedToInstrument, PanelConfigured::new);
            return CommandResult.ok(turned.state(), command.panelId());
        }
        // What the window shows and what it remembers stay as they are when the choice cannot be shown.
        if (selection.listing() == null) return CommandResult.failed(workspace.state(), noVenue(instrument));
        WorkspaceState next = workspace.update(current -> {
            PanelState existing = current.panel(panel.panelId()).orElse(null);
            boolean gone = existing == null || tab != null && existing.tab(tab).isEmpty();
            if (gone || isStale(key, sequence)) return Workspace.Transition.unchanged(current);
            PanelState changed = turnedToInstrument(existing.linkedTo(tab, null));
            String place = existing.ownGroupOf(tab);
            WorkspaceState updated = current.withSelection(place, selection).withPanel(changed);
            return new Workspace.Transition(updated, List.of(
                    new InstrumentSelected(updated.version(), place, selection, null),
                    new PanelConfigured(updated.version(), changed)));
        });
        for (String place : List.of(own, claimed)) {
            if (next.selection(place).isPresent()) perspectives.settlePendingSelection(next.perspectiveId(), place);
        }
        return CommandResult.ok(next, command.panelId());
    }

    private static PanelState turnedToInstrument(PanelState panel) {
        return panel.withSettings(panel.settings().turnedToInstrument());
    }

    /**
     * Show the instrument of the leading window in the ones that follow it.
     *
     * @param picked the user just picked an instrument in a list: the followers show it, whichever window led
     */
    private void followFocus(Workspace workspace, boolean picked) {
        Set<String> waiting = perspectives.pendingSelections(workspace.state().perspectiveId()).keySet();
        ActiveWindows.HandOver handed;
        long sequence = 0;
        // One step: of two commands at a time the one that saw the newer state also has the newer claim.
        synchronized (activeWindows) {
            handed = activeWindows.handOver(workspace.state(), picked, waiting).orElse(null);
            if (handed == null) return;
            if (handed.selection() != null) sequence = nextSequence(sequenceKey(workspace, WorkspaceState.FOCUS_GROUP));
        }
        if (handed.selection() == null) gather(workspace, handed.panelId());
        else showToFollowers(workspace, handed.selection(), handed.panelId(), sequence);
    }

    /**
     * The user changes the perspective: a colour goes on showing what it showed, and where no window leads,
     * the instrument in focus comes along. Nothing comes along from a perspective that is apart.
     */
    private void takeAlong(Workspace from, Workspace to) {
        WorkspaceState left = from.state();
        String id = to.state().perspectiveId();
        boolean stays = apart.contains(left.perspectiveId());
        if (!stays && !apart.contains(id)) {
            for (ColourGroup colour : ColourGroup.values()) {
                if (!left.wears(colour.id(), null) || !to.state().wears(colour.id(), null)) continue;
                left.selection(colour.id()).ifPresent(selection -> showInColour(to, colour, selection));
            }
        }
        // First what the perspective shows by itself, so that the instrument brought along is the newer one.
        followFocus(to, false);
        WorkspaceState entered = to.state();
        if (stays || activeWindows.leader(entered, perspectives.pendingSelections(id).keySet()).isPresent()) return;
        Selection brought = activeWindows.inFocus(left).orElse(null);
        if (brought == null) return;
        if (!brought.equals(entered.selection(WorkspaceState.FOCUS_GROUP).orElse(null))) {
            showToFollowers(to, brought, null, nextSequence(sequenceKey(to, WorkspaceState.FOCUS_GROUP)));
        }
        activeWindows.arrived(id);
    }

    private static Map<String, Selection> colours(WorkspaceState state) {
        Map<String, Selection> result = new java.util.HashMap<>();
        for (ColourGroup colour : ColourGroup.values()) {
            state.selection(colour.id()).ifPresent(selection -> result.put(colour.id(), selection));
        }
        return result;
    }

    /** A colour means the same instrument everywhere: a change also reaches its windows in other perspectives. */
    private void spreadColours(Workspace changed, Map<String, Selection> before) {
        WorkspaceState state = changed.state();
        for (ColourGroup colour : ColourGroup.values()) {
            Selection selection = state.selection(colour.id()).orElse(null);
            if (selection == null || selection.equals(before.get(colour.id()))) continue;
            for (Workspace other : others(changed)) {
                if (other.state().wears(colour.id(), null)) showInColour(other, colour, selection);
            }
        }
    }

    /**
     * What stands beside the main window is on screen whichever perspective is shown in it. So all plainly linked windows
     * the user sees show the same, and their lists are narrowed to the same, also over two perspectives.
     */
    private void spreadFocus(Workspace changed) {
        if (changed != perspectives.active() && changed.state().outside().isEmpty()) return;
        Selection plain = changed.state().selection(WorkspaceState.FOCUS_GROUP).orElse(null);
        for (Workspace other : others(changed)) {
            if (other != perspectives.active() && other.state().outside().isEmpty()) continue;
            takeScopes(changed, other);
            if (plain == null || plain.equals(other.state().selection(WorkspaceState.FOCUS_GROUP).orElse(null))) continue;
            // As after a pick in a list: none of its own windows leads until the user turns to one.
            activeWindows.brought(other.state().perspectiveId());
            showToFollowers(other, plain, null, nextSequence(sequenceKey(other, WorkspaceState.FOCUS_GROUP)));
            followFocus(other, false);
        }
    }

    /**
     * The other perspectives with windows on screen, beside the main window. None while the one in front is apart, and none
     * that is apart itself.
     */
    public List<WorkspaceState> alsoOnScreen() {
        return others(perspectives.active()).stream().map(Workspace::state).filter(state -> !state.outside().isEmpty()).toList();
    }

    /** The other perspectives in which a colour means the same as in the given one. */
    private List<Workspace> others(Workspace shown) {
        if (apart.contains(shown.state().perspectiveId())) return List.of();
        return perspectives.ids().stream().filter(id -> !apart.contains(id)).flatMap(id -> perspectives.workspace(id).stream())
                .filter(other -> other != shown).toList();
    }

    /** A window or a perspective that comes back shows what its colour shows in the other perspectives by now. */
    private void joinColours(Workspace back) {
        for (ColourGroup colour : ColourGroup.values()) {
            if (!back.state().wears(colour.id(), null)) continue;
            wearing(colour, null).stream().filter(other -> other != back).flatMap(other -> other.state().selection(colour.id()).stream())
                    .findFirst().ifPresent(selection -> showInColour(back, colour, selection));
        }
    }

    private void showInColour(Workspace workspace, ColourGroup colour, Selection selection) {
        if (selection.equals(workspace.state().selection(colour.id()).orElse(null))) return;
        show(workspace, colour.id(), selection);
    }

    // ── Picks in lists ─────────────────────────────────────────

    /**
     * Where a pick in a list is meant for: a list with a plain chain speaks to everybody, one with a colour to the
     * windows of that colour, and an unlinked one keeps the pick to itself. If that one shows an instrument of its own,
     * such as the news of one share, it goes on showing it: a company named there is no reason to leave the share.
     * A window that turns to an instrument by itself speaks to the same ones, and an unlinked one turns alone.
     */
    private static WorkspaceCommand addressed(WorkspaceState state, WorkspaceCommand command) {
        return switch (command) {
            case PickInstrument pick when list(state, pick.panelId()).filter(list -> !list.linked() && list.kind().instrumentBound()).isPresent() -> pick;
            case PickInstrument pick -> new SelectInstrument(list(state, pick.panelId()).map(PanelState::pickGroup).orElse(WorkspaceState.DEFAULT_GROUP),
                    pick.instrument(), pick.listing(), pick.instrumentId(), pick.panelId());
            case TurnToInstrument turn -> turn.panelId() == null || state.panel(turn.panelId()).filter(PanelState::followsFocus).isPresent()
                    ? SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, turn.instrument(), turn.listing())
                    : AssignInstrument.of(turn.panelId(), turn.instrument(), turn.listing());
            case SelectInstrument pick when WorkspaceState.DEFAULT_GROUP.equals(pick.group()) -> list(state, pick.sourcePanelId())
                    .map(list -> new SelectInstrument(list.pickGroup(), pick.instrument(), pick.listing(), pick.instrumentId(), pick.sourcePanelId()))
                    .orElse(pick);
            default -> command;
        };
    }

    private static Optional<PanelState> list(WorkspaceState state, String panelId) {
        return state.window(panelId).filter(panel -> panel.kind().lists());
    }

    private Optional<Instrument> instrument(PickInstrument pick) {
        return pick.instrument() != null ? Optional.of(completeMasterData(pick.instrument())) : resolveInstrument(pick.instrumentId());
    }

    /**
     * What was picked is there to be seen: a chart opens where none goes by the list, and it comes forward where no
     * window of the centre that goes by the list is in sight. That is in the perspective on screen, also for a list of
     * another one that stands beside the main window; and a chart that stands there itself is in sight.
     *
     * @param home where the list is
     * @return the id of the chart that shows the pick; null when none was asked for
     */
    private String showChart(WorkspaceState home, PickInstrument pick) {
        if (pick.chart() == PickInstrument.Chart.NONE) return null;
        synchronized (chartLock) {
            Workspace workspace = perspectives.active();
            WorkspaceState state = workspace.state();
            PanelState list = list(home, pick.panelId()).orElse(null);
            if (list != null && !list.linked()) return ownChart(workspace, home, list, pick);
            String group = list == null ? WorkspaceState.FOCUS_GROUP : list.group();
            List<PanelState> beside = others(workspace).stream().flatMap(other -> other.state().outside().stream())
                    .filter(panel -> group.equals(panel.group()) && panel.kind().instrumentBound() && !panel.equals(list)).toList();
            // One that is hidden behind the list, in the same slot, cannot be shown without taking the list away.
            List<PanelState> charts = state.fromBackToFront().stream().filter(panel -> panel.kind() == PanelKind.CHART && group.equals(panel.group()))
                    .filter(panel -> list == null || state.inCenter(panel.panelId()) || state.onScreen(panel)
                            || !state.placement(panel.panelId()).equals(state.placement(list.panelId()))).toList();
            if (charts.isEmpty()) {
                return beside.stream().filter(panel -> panel.kind() == PanelKind.CHART).map(PanelState::panelId).findFirst()
                        .orElseGet(() -> openPanel(workspace, new OpenPanel(PanelKind.CHART, group, null, false)).reference());
            }
            String chart = charts.stream().filter(state::onScreen).reduce((back, front) -> front).orElseGet(charts::getLast).panelId();
            CentralWindows.Area area = areaOrUsual(state.perspectiveId());
            // The news it was picked in need not show it themselves.
            boolean seen = !beside.isEmpty() || state.panelsInGroup(group).stream().filter(panel -> list == null || !panel.panelId().equals(list.panelId()))
                    .filter(panel -> panel.kind() == PanelKind.CHART || panel.kind().instrumentBound() && state.inCenter(panel.panelId()))
                    .anyMatch(panel -> CentralWindows.inSight(state, panel, area));
            if (!seen || pick.chart() == PickInstrument.Chart.IN_FRONT) workspace.update(current -> forward(current, chart));
            return chart;
        }
    }

    /** An unlinked list speaks to no other window: the pick gets a chart of its own, unless there is one already. */
    private String ownChart(Workspace workspace, WorkspaceState home, PanelState list, PickInstrument pick) {
        WorkspaceState state = workspace.state();
        Selection picked = list.kind().instrumentBound() ? instrument(pick).map(instrument -> new Selection(instrument, pick.listing())).orElse(null)
                : home.selection(list.selectionGroup()).orElse(null);
        if (picked == null) return null;
        Optional<PanelState> there = state.fromBackToFront().stream().filter(panel -> panel.kind() == PanelKind.CHART && !panel.linked())
                .filter(panel -> state.selectionOf(panel.panelId()).filter(shown -> shown.instrument().id().equals(picked.instrument().id())).isPresent())
                .reduce((back, front) -> front);
        if (there.isEmpty()) return openInstrumentPanel(workspace, OpenInstrumentPanel.of(PanelKind.CHART, picked.instrument(), picked.listing())).reference();
        String chart = there.get().panelId();
        workspace.update(current -> forward(current, chart));
        return chart;
    }

    // ── Place and line of business of the lists ────────────────

    /**
     * The user chose a place or a line of business in a window: it holds for the windows linked with it. The window
     * has the focus, so the plainly linked ones follow it also when it has a colour or is unlinked.
     */
    private CommandResult narrow(Workspace workspace, String panelId, UnaryOperator<MarketScope> choice) {
        synchronized (scopeLock) {
            WorkspaceState state = workspace.state();
            PanelState window = state.window(panelId).orElse(null);
            if (window == null && panelId != null) return CommandResult.failed(state, "Fenster nicht gefunden: " + panelId);
            String group = window == null ? WorkspaceState.FOCUS_GROUP : window.selectionGroup();
            MarketScope before = state.scope(group), plain = state.scope(WorkspaceState.FOCUS_GROUP);
            narrowed(workspace, group, choice.apply(before), panelId);
            if (!WorkspaceState.FOCUS_GROUP.equals(group)) {
                // The windows that followed this one also follow it back to everything.
                if (before.equals(plain)) narrowed(workspace, WorkspaceState.FOCUS_GROUP, choice.apply(plain), panelId);
                else leadLists(workspace, window);
            }
            return CommandResult.ok(workspace.state());
        }
    }

    /** The plainly linked lists go by the list with the focus; one that shows everything leaves them as they are. */
    private void leadLists(Workspace workspace, PanelState window) {
        synchronized (scopeLock) {
            WorkspaceState state = workspace.state();
            MarketScope shown = state.scopeOf(window), plain = state.scope(WorkspaceState.FOCUS_GROUP), next = plain;
            if (window.followsFocus() || shown.everything()) return;
            Set<MarketScope.Part> parts = window.kind().narrowedBy();
            if (parts.contains(MarketScope.Part.PLACE)) next = next.withPlace(shown.place());
            if (parts.contains(MarketScope.Part.BRANCH)) next = next.withBranch(shown.branch());
            if (!next.equals(plain)) narrowed(workspace, WorkspaceState.FOCUS_GROUP, next, window.panelId());
        }
    }

    private static void narrowed(Workspace workspace, String group, MarketScope scope, String sourcePanelId) {
        workspace.update(current -> {
            WorkspaceState updated = current.withScope(group, scope);
            return new Workspace.Transition(updated, List.of(new ScopeChanged(updated.version(), group, updated.scope(group), sourcePanelId)));
        });
    }

    /** The lists stay narrowed to the same when the user changes the perspective; one that is apart takes and gives nothing. */
    private void takeScopes(Workspace from, Workspace to) {
        if (from == to || apart.contains(to.state().perspectiveId())) return;
        synchronized (scopeLock) {
            List<String> shared = new ArrayList<>(List.of(WorkspaceState.FOCUS_GROUP));
            for (ColourGroup colour : ColourGroup.values()) shared.add(colour.id());
            for (String group : shared) {
                MarketScope scope = from.state().scope(group);
                if (!scope.equals(to.state().scope(group))) narrowed(to, group, scope, null);
            }
        }
    }

    /** Whether another window than the given one narrows its list with this colour. */
    private boolean narrows(ColourGroup colour, String exceptPanelId) {
        return wearing(colour, exceptPanelId).stream().flatMap(workspace -> workspace.state().panelsInGroup(colour.id()).stream())
                .anyMatch(panel -> !panel.panelId().equals(exceptPanelId) && !panel.kind().narrowedBy().isEmpty());
    }

    /** What the lists of a colour are narrowed to; {@link MarketScope#ALL} while no window but the given one narrows its list with it. */
    public MarketScope scopeOf(ColourGroup colour, String exceptPanelId) {
        return narrows(colour, exceptPanelId) ? workspace().state().scope(colour.id()) : MarketScope.ALL;
    }

    /**
     * What a colour shows in any perspective; empty for a colour that is free, because no window but the given
     * one wears it. A menu names it, and a window that takes the colour takes this instrument.
     *
     * @param except a window, or the {@linkplain PanelState#place place} of a tab
     */
    public Optional<Instrument> instrumentOf(ColourGroup colour, String except) {
        for (Workspace workspace : wearing(colour, except)) {
            WorkspaceState state = workspace.state();
            Optional<Instrument> shown = state.selection(colour.id()).map(Selection::instrument)
                    .or(() -> perspectives.pendingSelection(state.perspectiveId(), colour.id()).map(SelectionReference::instrument));
            if (shown.isPresent()) return shown;
        }
        return Optional.empty();
    }

    /** The perspectives with a window or a tab of the colour, the active one first; see {@link PanelState#wears}. */
    private List<Workspace> wearing(ColourGroup colour, String except) {
        List<Workspace> result = new ArrayList<>();
        Workspace shown = workspace();
        result.add(shown);
        result.addAll(others(shown));
        result.removeIf(workspace -> !workspace.state().wears(colour.id(), except));
        return result;
    }

    /**
     * A fresh instrument window (menu, shortcut) follows the one with the focus, a chart like any other. It gets
     * an instrument of its own, and is unlinked by that, as soon as the user names one in it.
     */
    private CommandResult openFresh(Workspace workspace, OpenPanel command) {
        boolean fresh = command.group() == null && !command.focusExisting() && command.kind().instrumentBound();
        // The first list of a colour starts with everything, not with what the colour's last one was narrowed to.
        ColourGroup.of(ColourGroup.current(command.group())).filter(colour -> !narrows(colour, null)
                && !workspace.state().scope(colour.id()).everything()).ifPresent(colour -> narrowed(workspace, colour.id(), MarketScope.ALL, null));
        return openPanel(workspace, fresh ? new OpenPanel(command.kind(), WorkspaceState.FOCUS_GROUP, command.settings(), false) : command);
    }

    /** The instrument in focus of a perspective, if any. */
    public Optional<Selection> focusSelection(WorkspaceState state) {
        return activeWindows.inFocus(state);
    }

    /** The window the linked ones follow at the moment, if any leads. */
    public Optional<PanelState> leadingWindow(WorkspaceState state) {
        return activeWindows.leader(state, perspectives.pendingSelections(state.perspectiveId()).keySet());
    }

    /**
     * Keep in mind which window and which instrument the user worked with. Showing a side window by its button
     * does not count, a click into it does: only then the user turned to its instrument.
     */
    private void rememberFocus(WorkspaceCommand command, CommandResult result) {
        WorkspaceState state = result.state();
        switch (command) {
            case SelectInstrument select -> activeWindows.worked(state, select.group(), select.sourcePanelId());
            case SelectListing select -> activeWindows.worked(state, select.group(), select.sourcePanelId());
            case AssignInstrument assign -> workedIn(state, assign.panelId());
            case LinkPanel link -> linked(state, link.panelId());
            case OpenTab open -> linked(state, open.panelId());
            case ShowTab show -> linked(state, show.panelId());
            case CloseTab close -> linked(state, close.panelId());
            case LinkTab link when state.panel(link.panelId()).filter(panel -> link.tabId().equals(panel.tab())).isPresent() -> linked(state, link.panelId());
            case TakeOutTab ignored -> linked(state, result.reference());
            case MoveTab move when !move.toPanelId().equals(move.panelId()) -> linked(state, move.toPanelId());
            // News that turn to the security of their window, or away from it.
            case ConfigureNews news -> linked(state, news.panelId());
            case OpenInstrumentPanel open -> workedIn(state, result.reference());
            case OpenPanel open -> workedIn(state, result.reference());
            case FocusPanel focus -> workedIn(state, focus.panelId());
            case MinimizePanel minimize when !minimize.minimized() -> workedIn(state, minimize.panelId());
            case MoveTool move -> workedInCentre(state, move.toolId());
            case ShowTool show when show.visible() -> workedInCentre(state, show.toolId());
            default -> { }
        }
    }

    private void workedInCentre(WorkspaceState state, String reference) {
        resolvePanel(state, reference).map(PanelState::panelId).filter(state::inCenter).ifPresent(id -> workedIn(state, id));
    }

    /**
     * A window with an instrument or a colour of its own from now on has the focus; one that follows, or is about
     * something else at the moment, changes nothing.
     */
    private void linked(WorkspaceState state, String panelId) {
        boolean leads = state.panel(panelId).filter(panel -> !panel.followsFocus() && panel.aboutInstrument()).isPresent();
        if (!leads) activeWindows.follows(state.perspectiveId(), panelId);
        else workedIn(state, panelId);
    }

    private void workedIn(WorkspaceState state, String panelId) {
        PanelState panel = panelId == null ? null : state.panel(panelId).orElse(null);
        if (panel == null) return;
        if (panel.kind().instrumentBound()) activeWindows.worked(state, panel.aboutInstrument() ? panel.selectionGroup() : null, panelId);
        // A click into the news of a security is no word about a place, even if the window has one in reserve.
        if (!panel.kind().narrowedBy().isEmpty() && !panel.kind().instrumentBound()) leadLists(workspace(), panel);
    }

    /** A new independent window that starts with the given instrument; no other window changes. */
    private CommandResult openInstrumentPanel(Workspace workspace, OpenInstrumentPanel command) {
        Instrument instrument = command.instrument() != null ? command.instrument()
                : resolveInstrument(command.instrumentId()).orElse(null);
        if (instrument == null) {
            return CommandResult.failed(workspace.state(), "Wertpapier nicht gefunden: " + command.instrumentId());
        }
        PanelSettings settings = command.kind() == PanelKind.CHART ? newChart(withType(instrument)) : null;
        CommandResult opened = openPanel(workspace, new OpenPanel(command.kind(), null, settings, false));
        String panelId = opened.reference();
        if (!opened.ok() || panelId == null) return opened;
        String own = PanelState.ownGroup(panelId);
        long sequence = nextSequence(sequenceKey(workspace, own));
        CommandResult selected = show(workspace, own, selectionFor(command.kind(), completeMasterData(instrument),
                command.listing(), command.venueChosen()), null, sequence);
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

    /** An instrument that comes without a venue. The one found by comparing all of them suits charts already, but no order. */
    private Selection usualSelection(Instrument instrument) {
        Listing listing = chooseListing(instrument).orElse(null);
        boolean compared = listing != null && defaults != null && defaults.compared(instrument).stream().anyMatch(choice -> choice.listing().equals(listing));
        return new Selection(instrument, listing, compared);
    }

    private Optional<Listing> chooseListing(Instrument instrument) {
        if (instrument.exchangeIds().isEmpty()) return Optional.empty();
        List<Listing> listings = overview.listings(instrument);
        return defaults != null ? defaults.chooseOpened(instrument, listings) : listingPreference.choose(instrument, listings);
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
        restoreSelections(perspectiveId, group -> true);
    }

    /** @param wanted the selection keys in question; what else is waited for stays as it is */
    private void restoreSelections(String perspectiveId, Predicate<String> wanted) {
        Workspace workspace = perspectives.workspace(perspectiveId).orElse(null);
        if (workspace == null) return;
        // First what is on screen, then what the tabs behind have.
        perspectives.pendingSelections(perspectiveId).entrySet().stream().filter(entry -> wanted.test(entry.getKey()))
                .sorted(Comparator.comparing(entry -> PanelState.isTabGroup(entry.getKey()))).forEach(entry -> {
            String group = entry.getKey();
            WorkspaceState state = workspace.state();
            Optional<PanelState> window = state.panels().stream().filter(panel -> panel.keeps(group)).findFirst();
            boolean windowGone = PanelState.isOwnGroup(group) && window.isEmpty();
            // A choice made in the meantime wins over the stored one.
            if (windowGone || state.selection(group).isPresent()) {
                perspectives.settlePendingSelection(perspectiveId, group);
                return;
            }
            // A linked window only remembers its own instrument; it is looked up when the window goes back to it.
            if (window.filter(panel -> panel.linked() && !PanelState.isTabGroup(group)).isPresent()) return;
            // Without a session the lookup can only fail; wait for the login instead of reporting that.
            if (connectionState != ConnectionState.CONNECTED) return;
            try {
                selectStored(workspace, group, entry.getValue());
                if (workspace.state().selection(group).isPresent()) perspectives.settlePendingSelection(perspectiveId, group);
            } catch (RuntimeException failure) {
                failSelection(workspace, group, message(failure));
            }
        });
        followFocus(workspace, false);
    }

    /** In one step with its venue, so that a chart does not load the usual one first. */
    private void selectStored(Workspace workspace, String group, SelectionReference reference) {
        String perspective = workspace.state().perspectiveId();
        long sequence = nextSequence(sequenceKey(workspace, group));
        Instrument instrument = resolveInstrument(reference.instrumentId()).orElse(null);
        // The user turned to another tab meanwhile: it is waited for in another place, where it is looked up again.
        if (!perspectives.pendingSelection(perspective, group).filter(reference::equals).isPresent()) return;
        if (instrument == null) {
            failSelection(workspace, group, "Wertpapier nicht gefunden: " + reference.instrumentId());
            return;
        }
        Listing stored = reference.listingId() == null ? null : overview.listings(instrument).stream()
                .filter(listing -> listing.id().value().equals(reference.listingId())).findFirst().orElse(null);
        show(workspace, group, stored == null ? usualSelection(instrument)
                : new Selection(instrument, stored, reference.venueChosen()), null, sequence);
    }

    // ── Panels ─────────────────────────────────────────────────

    /**
     * The group a window of this kind is linked to when {@code group} is asked for. Group A holds what was
     * picked in a list; a window that shows an instrument follows the one with the focus instead, and a list
     * shares the plain chain of those windows.
     */
    private static String linkOf(PanelKind kind, String group) {
        if (group == null || group.isBlank() || PanelState.isOwnGroup(group)) return null;
        String current = ColourGroup.current(group);
        return kind.linkable() && WorkspaceState.DEFAULT_GROUP.equals(current) ? WorkspaceState.FOCUS_GROUP : current;
    }

    /**
     * The open panel that is the view a group asks for: one linked to it. The main view, the one of a plain
     * open, is also shown by a window with an instrument of its own, and if need be by one with a colour. Among
     * several of the same link, the one that stands as the command asks for already is meant, and otherwise the one from
     * which the fewest views were taken out. One without the view that is asked for cannot be it.
     */
    private static Optional<PanelState> existingView(WorkspaceState state, OpenPanel command, String group) {
        String view = command.settings() instanceof FixedViews views ? views.view() : null;
        List<PanelState> candidates = state.panels().stream().filter(panel -> panel.kind() == command.kind() && (view == null || panel.tabNames().contains(view)))
                .sorted(Comparator.comparing((PanelState panel) -> view == null ? !panel.settings().equals(command.settings()) : !view.equals(panel.frontTab()))
                        .thenComparing(PanelState::lacking)).toList();
        Optional<PanelState> linked = candidates.stream().filter(panel -> Objects.equals(panel.group(), group)).findFirst();
        if (!WorkspaceState.DEFAULT_GROUP.equals(command.group())) return linked;
        return linked.or(() -> candidates.stream().filter(panel -> !panel.linked()).findFirst())
                .or(() -> candidates.stream().filter(panel -> panel.colour().isPresent()).findFirst());
    }

    /**
     * Open a panel or bring the existing one forward. Single-instance kinds are matched by kind
     * alone; multi-instance kinds by kind and group unless {@code focusExisting} is off, which
     * deliberately opens an additional view. A found slot panel is shown in its slot, a found
     * window is focused. The first panel of a side kind goes to its default slot; additional
     * instances open as windows in the centre.
     */
    private CommandResult openPanel(Workspace workspace, OpenPanel command) {
        String[] reference = new String[1];
        String asked = linkOf(command.kind(), command.group());
        // A list starts with the plain chain, however it is opened; only the user takes it out.
        String group = asked == null && command.kind().linkable() && !command.kind().instrumentBound() ? WorkspaceState.FOCUS_GROUP : asked;
        WorkspaceState next = workspace.update(current -> {
            Optional<PanelState> existing = command.kind().multiInstance()
                    ? (command.focusExisting() ? existingView(current, command, group) : Optional.empty())
                    : current.panelOfKind(command.kind());
            if (existing.isPresent()) {
                reference[0] = existing.get().panelId();
                return forward(current, reference[0]);
            }
            PanelSettings settings = command.settings();
            if (settings == null && command.kind() == PanelKind.CHART) {
                settings = newChart(Optional.ofNullable(group).flatMap(current::selection).map(Selection::instrument).orElse(null));
            }
            PanelState panel = new PanelState(newPanelId(command.kind()), command.kind(), group,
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
        boolean tab = command.settings() instanceof PanelSettings.CompanySettings;
        return CommandResult.ok(tab ? turnTo(workspace, reference[0], command.settings()).state() : next, reference[0]);
    }

    /** An entry such as "Analysten" leads to its tab, also in a window that is open already; other settings are not touched. */
    private CommandResult turnTo(Workspace workspace, String panelId, PanelSettings wanted) {
        return updatePanel(workspace, panelId, panel -> panel.settings() instanceof PanelSettings.CompanySettings company && wanted instanceof PanelSettings.CompanySettings entry
                ? panel.withSettings(company.withTab(entry.tab())) : panel, (version, panel) -> new PanelConfigured(version, panel));
    }

    /**
     * The entry of a list may not know what kind of security it is. Where charts of different kinds start differently
     * this is asked before the window opens; otherwise nothing waits for it.
     */
    private Instrument withType(Instrument instrument) {
        if (!instrument.type().isBlank() || chartTemplates == null) return instrument;
        try {
            return chartTemplates.snapshot().defaults().isEmpty() ? instrument : completeMasterData(instrument);
        } catch (RuntimeException failure) {
            return instrument;
        }
    }

    /** What a new chart of this instrument looks like; null leaves the instrument open. */
    private ChartSettings newChart(Instrument instrument) {
        return fresh(instrument, defaults == null ? ChartSettings.defaults() : defaults.policy().chartDefaults(instrument));
    }

    /** With the template for this kind of security. Templates that cannot be read never keep a chart from opening. */
    private ChartSettings fresh(Instrument instrument, ChartSettings chart) {
        if (chartTemplates == null) return chart;
        try {
            return chartTemplates.fresh(instrument, chart);
        } catch (RuntimeException failure) {
            return chart;
        }
    }

    private CommandResult closePanel(Workspace workspace, String panelId) {
        WorkspaceState next = workspace.update(current -> {
            if (current.panel(panelId).isEmpty()) return Workspace.Transition.unchanged(current);
            PanelState gone = current.panel(panelId).get();
            List<PanelState> panels = new ArrayList<>(current.panels());
            panels.removeIf(panel -> panel.panelId().equals(panelId));
            List<WorkspaceEvent> events = new ArrayList<>();
            // What the panel and its tabs have for themselves goes with it; shared groups stay for their other panels.
            WorkspaceState updated = TabMoves.handedOver(current.withSelections(TabKeys.without(current.selections(), panelId)).withPanels(panels), gone,
                    current.selectionOf(panelId).orElse(null), events);
            events.add(new PanelClosed(updated.version(), panelId));
            return new Workspace.Transition(tabMoves.leave(updated, current, gone, null, areaOrUsual(current.perspectiveId()), events), events);
        });
        perspectives.changePendingSelections(next.perspectiveId(), pending -> TabKeys.without(pending, panelId));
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
            return CommandResult.failed(workspace.state(), "Fenster nicht gefunden: " + command.toolId());
        }
        String id = panel.get().panelId();
        if (command.visible()) {
            PanelKind.parse(command.toolId()).filter(entry -> entry != entry.window())
                    .ifPresent(entry -> turnTo(workspace, id, PanelSettings.defaultsFor(entry)));
        }
        if (workspace.state().inCenter(id)) {
            return command.visible()
                    ? focusWindow(workspace, id)
                    : CommandResult.failed(workspace.state(), "Fenster in der Mitte werden geschlossen, nicht ausgeblendet.");
        }
        return tools(workspace, tools -> tools.withOpen(id, command.visible()));
    }

    /** Move a window to another place; it stays linked, or unlinked, the way it was. */
    private CommandResult moveTool(Workspace workspace, MoveTool command) {
        Optional<PanelState> panel = resolvePanel(workspace.state(), command.toolId());
        if (panel.isEmpty()) return CommandResult.failed(workspace.state(), "Fenster nicht gefunden: " + command.toolId());
        String id = panel.get().panelId();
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
            // One that stood beside the main window comes into it with that.
            if (state.undocked() && !ToolArrangement.CENTER.equals(command.slot())) {
                PanelState docked = updated.panel(id).orElseThrow().withUndocked(false);
                updated = updated.withPanel(docked);
                events.add(new PanelDockingChanged(updated.version(), docked));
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
            return CommandResult.failed(current, "Fenster nicht gefunden: " + command.panelId());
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

    /** A window that is there comes into view: in the centre to the front, at a side in its slot. */
    private static Workspace.Transition forward(WorkspaceState current, String panelId) {
        if (current.panel(panelId).isEmpty()) return Workspace.Transition.unchanged(current);
        if (current.inCenter(panelId)) return restoreAndFocus(current, panelId);
        if (current.tools().isOpen(panelId)) return Workspace.Transition.unchanged(current);
        WorkspaceState shown = current.withTools(current.tools().withOpen(panelId, true));
        return new Workspace.Transition(shown, List.of(new ToolsChanged(shown.version(), shown.tools())));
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

    /** Link a window to the one with the focus or to a colour, or unlink it; see {@link LinkPanel}. */
    private CommandResult linkPanel(Workspace workspace, LinkPanel command) {
        WorkspaceState state = workspace.state();
        PanelState panel = state.panel(command.panelId()).orElse(null);
        if (panel == null) return CommandResult.failed(state, "Fenster nicht gefunden: " + command.panelId());
        String target = linkOf(panel.kind(), command.group());
        if (Objects.equals(panel.group(), target)) return CommandResult.ok(state);
        return target == null ? unlink(workspace, panel, command.keepShown() || panel.tab() != null) : link(workspace, panel, panel.tab(), target);
    }

    /**
     * The window shows what its new group shows; its own instrument stays in memory for the way back.
     *
     * @param tabId the tab that is linked, in front or behind; null for a window without tabs. A tab remembers no
     *              instrument beside the one it shows
     */
    private CommandResult link(Workspace workspace, PanelState panel, String tabId, String target) {
        String perspective = workspace.state().perspectiveId(), id = panel.panelId(), place = PanelState.place(id, tabId);
        Optional<ColourGroup> colour = ColourGroup.of(target);
        List<Workspace> wearing = colour.map(worn -> wearing(worn, place)).orElse(List.of());
        boolean firstList = !panel.kind().narrowedBy().isEmpty() && colour.isPresent() && !narrows(colour.get(), id);
        // A colour may be worn in another perspective only. What this one still knows of it is then long gone.
        boolean here = colour.isEmpty() || wearing.contains(workspace);
        if (!here) perspectives.settlePendingSelection(perspective, target);
        Optional<Selection> elsewhere = here ? Optional.empty()
                : wearing.stream().map(other -> other.state().selection(target)).flatMap(Optional::stream).findFirst();
        Optional<SelectionReference> awaited = here ? perspectives.pendingSelection(perspective, target)
                : wearing.stream().map(other -> perspectives.pendingSelection(other.state().perspectiveId(), target))
                        .flatMap(Optional::stream).findFirst();
        Optional<SelectionReference> own = perspectives.awaited(workspace.state(), panel, tabId);
        WorkspaceState next = workspace.update(current -> {
            PanelState existing = current.panel(id).orElse(null);
            PanelState changed = existing == null ? null : existing.linkedTo(tabId, target);
            if (existing == null || changed.equals(existing)) return Workspace.Transition.unchanged(current);
            // The first window of a group brings its instrument along.
            Selection shown = (here ? current.selection(target) : elsewhere)
                    .or(() -> awaited.or(() -> own).isPresent() ? Optional.empty() : current.selectionOf(id, tabId)).orElse(null);
            boolean seeded = shown != null && !shown.equals(current.selection(target).orElse(null));
            WorkspaceState updated = (shown == null ? current.withoutSelection(target) : current.withSelection(target, shown))
                    .withPanel(changed);
            if (tabId != null) updated = updated.withoutSelection(existing.ownGroupOf(tabId));
            // Likewise the first list of a colour brings along what it is narrowed to.
            if (firstList) updated = updated.withScope(target, current.scopeOf(existing));
            List<WorkspaceEvent> events = new ArrayList<>();
            if (seeded) events.add(new InstrumentSelected(updated.version(), target, shown, null));
            events.add(new PanelConfigured(updated.version(), changed));
            return new Workspace.Transition(updated, events);
        });
        // Before the login nothing is looked up yet: the group waits for its instrument, or for the window's.
        if (next.selection(target).isEmpty()) {
            awaited.or(() -> own).ifPresent(reference -> perspectives.awaitSelection(perspective, target, reference));
        }
        if (tabId != null) next.panel(id).ifPresent(linked -> perspectives.settlePendingSelection(perspective, linked.ownGroupOf(tabId)));
        return CommandResult.ok(next);
    }

    /** The window goes back to its own instrument; without one, or when asked to, it keeps what it shows. */
    private CommandResult unlink(Workspace workspace, PanelState panel, boolean keepShown) {
        String perspective = workspace.state().perspectiveId();
        String own = PanelState.ownGroup(panel.panelId());
        boolean remembered = !keepShown && perspectives.pendingSelection(perspective, own).isPresent();
        Optional<SelectionReference> awaited = perspectives.pendingSelection(perspective, panel.selectionGroup());
        WorkspaceState next = workspace.update(current -> {
            PanelState existing = current.panel(panel.panelId()).orElse(null);
            if (existing == null || !existing.linked()) return Workspace.Transition.unchanged(current);
            PanelState changed = existing.withGroup(null);
            WorkspaceState updated = current.withPanel(changed);
            Optional<Selection> shown = current.selection(existing.selectionGroup());
            boolean goesBack = !keepShown && (remembered || current.selection(own).isPresent());
            if (!goesBack && shown.isPresent()) updated = updated.withSelection(own, shown.get());
            updated = updated.withScope(own, current.scopeOf(existing));
            return new Workspace.Transition(updated, List.of(new PanelConfigured(updated.version(), changed)));
        });
        if (remembered) {
            restoreSelections(perspective);
        } else if (next.selection(own).isPresent()) {
            perspectives.settlePendingSelection(perspective, own);
        } else {
            awaited.ifPresent(reference -> perspectives.awaitSelection(perspective, own, reference));
        }
        return CommandResult.ok(workspace.state());
    }

    // ── Tabs ───────────────────────────────────────────────────

    private CommandResult openTab(Workspace workspace, OpenTab command) {
        String panelId = command.panelId();
        CommandResult refused = withoutTab(workspace.state(), panelId, null);
        if (refused != null) return refused;
        Selection own = null;
        if (command.instrument() != null) {
            Instrument instrument = completeMasterData(command.instrument());
            own = selectionFor(workspace.state().panel(panelId).orElseThrow().kind(), instrument, command.listing(), false);
            if (own.listing() == null) return CommandResult.failed(workspace.state(), noVenue(instrument));
        }
        PanelTab opened = new PanelTab(newTabId(), own == null ? WorkspaceState.FOCUS_GROUP : null);
        turn(workspace, panelId, window -> {
            List<PanelTab> tabs = new ArrayList<>(window.tabs());
            tabs.add(opened);
            return window.withTabs(tabs, opened.id());
        }, own);
        return CommandResult.ok(workspace.state(), opened.id());
    }

    private CommandResult showTab(Workspace workspace, ShowTab command) {
        CommandResult refused = withoutTab(workspace.state(), command.panelId(), command.tabId());
        if (refused != null) return refused;
        turn(workspace, command.panelId(), window -> window.tab(command.tabId()).isEmpty() ? window
                : window.withTabs(window.tabs(), command.tabId()), null);
        return CommandResult.ok(workspace.state(), command.tabId());
    }

    private CommandResult closeTab(Workspace workspace, CloseTab command) {
        String tabId = command.tabId();
        CommandResult refused = withoutTab(workspace.state(), command.panelId(), tabId);
        if (refused != null) return refused;
        if (workspace.state().panel(command.panelId()).orElseThrow().tabs().size() == 1) {
            return CommandResult.failed(workspace.state(), "Der letzte Reiter bleibt offen.");
        }
        turn(workspace, command.panelId(), window -> {
            int at = window.tabs().stream().map(PanelTab::id).toList().indexOf(tabId);
            if (at < 0 || window.tabs().size() == 1) return window;
            List<PanelTab> left = new ArrayList<>(window.tabs());
            left.remove(at);
            return window.withTabs(left, tabId.equals(window.tab()) ? left.get(Math.min(at, left.size() - 1)).id() : window.tab());
        }, null);
        return CommandResult.ok(workspace.state());
    }

    private CommandResult linkTab(Workspace workspace, LinkTab command) {
        String panelId = command.panelId(), tabId = command.tabId();
        CommandResult refused = withoutTab(workspace.state(), panelId, tabId);
        if (refused != null) return refused;
        PanelState window = workspace.state().panel(panelId).orElseThrow();
        if (tabId.equals(window.tab())) return linkPanel(workspace, new LinkPanel(panelId, command.group(), true));
        String target = linkOf(window.kind(), command.group());
        if (Objects.equals(window.tab(tabId).orElseThrow().group(), target)) return CommandResult.ok(workspace.state());
        return ColourGroup.of(target).isPresent() ? link(workspace, window, tabId, target) : keep(workspace, window, tabId, target);
    }

    /** A tab behind the front is unlinked, or goes by the other windows from now on. Either way it keeps what it shows. */
    private CommandResult keep(Workspace workspace, PanelState window, String tabId, String target) {
        String perspective = workspace.state().perspectiveId(), own = PanelState.tabGroup(window.panelId(), tabId);
        Optional<SelectionReference> awaited = perspectives.awaited(workspace.state(), window, tabId);
        WorkspaceState next = workspace.update(current -> {
            PanelState existing = current.panel(window.panelId()).orElse(null);
            // It came to the front meanwhile, where another command links it, or it is gone.
            if (existing == null || tabId.equals(existing.tab()) || existing.tab(tabId).isEmpty()) return Workspace.Transition.unchanged(current);
            PanelState changed = existing.linkedTo(tabId, target);
            Optional<Selection> shown = awaited.isPresent() ? Optional.empty() : current.selectionOf(window.panelId(), tabId);
            WorkspaceState updated = shown.map(selection -> current.withSelection(own, selection)).orElse(current).withPanel(changed);
            return new Workspace.Transition(updated, List.of(new PanelConfigured(updated.version(), changed)));
        });
        if (next.selection(own).isPresent()) perspectives.settlePendingSelection(perspective, own);
        else if (next.panel(window.panelId()).filter(panel -> panel.keeps(own)).isPresent()) {
            awaited.ifPresent(reference -> perspectives.awaitSelection(perspective, own, reference));
        }
        return CommandResult.ok(next);
    }

    private CommandResult takeOutTab(Workspace workspace, TakeOutTab command) {
        String refusal = TabMoves.refusal(workspace.state(), command.panelId(), command.tab(), null);
        if (refusal != null) return CommandResult.failed(workspace.state(), refusal);
        String opened = newPanelId(workspace.state().panel(command.panelId()).orElseThrow().kind());
        tabMoves.move(workspace, command.panelId(), command.tab(), opened, -1, command.place());
        return CommandResult.ok(workspace.state(), opened);
    }

    private CommandResult moveTab(Workspace workspace, MoveTab command) {
        String to = command.toPanelId(), refusal = TabMoves.refusal(workspace.state(), command.panelId(), command.tab(), to);
        if (refusal != null) return CommandResult.failed(workspace.state(), refusal);
        if (to.equals(command.panelId())) {
            return CommandResult.ok(updatePanel(workspace, to, window -> window.tabNames().contains(command.tab()) ? TabMoves.ordered(window, command.tab(), command.index()) : window,
                    (version, panel) -> new PanelConfigured(version, panel)).state(), to);
        }
        tabMoves.move(workspace, command.panelId(), command.tab(), to, command.index(), new WindowPlace.Free());
        return CommandResult.ok(workspace.update(current -> forward(current, to)), to);
    }

    /** Where the window would stand in the middle that this command makes; empty when it goes elsewhere or cannot be made. */
    public Optional<PanelBounds> placeOf(TakeOutTab command) {
        return tabMoves.preview(workspace().state(), command.panelId(), command.tab(), command.place());
    }

    /** Why a command about a tab cannot be carried out; null when it can. */
    private static CommandResult withoutTab(WorkspaceState state, String panelId, String tabId) {
        PanelState window = state.panel(panelId).orElse(null);
        if (window == null) return CommandResult.failed(state, "Fenster nicht gefunden: " + panelId);
        if (!window.kind().tabbed()) return CommandResult.failed(state, "Dieses Fenster hat keine Reiter.");
        return tabId == null || window.tab(tabId).isPresent() ? null : CommandResult.failed(state, "Reiter nicht gefunden: " + tabId);
    }

    /**
     * Tabs of a window open, close or come to the front. What each of them keeps goes with it, see {@link TabKeys}. One
     * that goes by the other windows and has kept an instrument brings it to all of them.
     *
     * @param change the window as it is afterwards; the same one when there is nothing to do any more
     * @param own    what a new tab starts with; null for none
     */
    private void turn(Workspace workspace, String panelId, UnaryOperator<PanelState> change, Selection own) {
        WorkspaceState state = workspace.state();
        String perspective = state.perspectiveId(), shared = WorkspaceState.FOCUS_GROUP, shown = PanelState.ownGroup(panelId);
        Map<String, SelectionReference> waiting = perspectives.pendingSelections(perspective);
        // Told first, so that no other command takes the window behind this one for the one that leads now.
        state.panel(panelId).ifPresent(before -> {
            PanelState after = change.apply(before);
            if (before.tab().equals(after.tab()) || !after.followsFocus()) return;
            String kept = PanelState.tabGroup(panelId, after.tab());
            if (state.selection(kept).isPresent() || waiting.containsKey(kept)) activeWindows.brought(perspective);
            else activeWindows.follows(perspective, panelId);
        });
        PanelState[] step = new PanelState[2];
        WorkspaceState next = workspace.update(current -> {
            PanelState before = current.panel(panelId).orElse(null), after = before == null ? null : change.apply(before);
            if (before == null || after.equals(before)) return Workspace.Transition.unchanged(current);
            step[0] = before;
            step[1] = after;
            WorkspaceState updated = current.withPanel(after);
            Map<String, Selection> selections = TabKeys.changed(current.selections(), updated.panels(), before, after);
            Selection plain = selections.get(shared);
            SelectionReference kept = after.followsFocus() && !current.selections().containsKey(PanelState.tabGroup(panelId, after.tab()))
                    ? waiting.get(PanelState.tabGroup(panelId, after.tab())) : null;
            // It brings something that is not looked up yet: from now on the linked windows wait for it too.
            if (kept != null && plain != null && !plain.instrument().id().equals(kept.instrumentId())) selections.remove(shared);
            if (own != null) selections.put(shown, own);
            updated = updated.withSelections(selections);
            boolean brought = plain != null && !plain.equals(current.selections().get(shared));
            if (!before.tab().equals(after.tab())) claim(perspective, shown);
            if (brought) claim(perspective, shared);
            List<WorkspaceEvent> events = new ArrayList<>(List.of(new PanelConfigured(updated.version(), after)));
            // The window itself learns it with its tab.
            if (brought) events.add(new InstrumentSelected(updated.version(), shared, plain, panelId));
            return new Workspace.Transition(updated, events);
        });
        if (step[0] == null || !perspectives.changePendingSelections(perspective, pending -> TabKeys.changed(pending, next.panels(), step[0], step[1]))) return;
        claim(perspective, shown);
        claim(perspective, shared);
        // The name of what is waited for is known already; whoever writes it asks again.
        workspace.update(current -> new Workspace.Transition(current, current.panel(panelId).stream()
                .<WorkspaceEvent>map(window -> new PanelConfigured(current.version(), window)).toList()));
        restoreSelections(perspective, group -> group.equals(shared) || PanelState.belongsTo(panelId, group));
    }

    /** Whoever is still looking something up for this selection key comes too late. */
    private void claim(String perspective, String group) {
        nextSequence(perspective + "/" + group);
    }

    /** One that no tab ever had, also over a restart. */
    private String newTabId() {
        return Long.toString(tabIds.updateAndGet(last -> Math.max(last + 1, System.currentTimeMillis())), 36);
    }

    private CommandResult undockPanel(Workspace workspace, UndockPanel command) {
        CommandResult changed = updatePanel(workspace, command.panelId(), panel -> panel.withUndocked(command.undocked()),
                (version, panel) -> new PanelDockingChanged(version, panel));
        CentralWindows.Area area = area(changed.state().perspectiveId());
        if (!changed.ok() || command.undocked() || area == null) return changed;
        // One that was made outside has no place yet.
        return CommandResult.ok(workspace.update(current -> {
            List<WorkspaceEvent> events = new ArrayList<>();
            WorkspaceState placed = CentralWindows.placeNew(current, area, events);
            return events.isEmpty() ? Workspace.Transition.unchanged(current) : new Workspace.Transition(placed, events);
        }));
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
            // The window the user turned to last is the main one.
            WorkspaceState updated = CentralWindows.arrange(current, command.arrangement(),
                    current.frontWindow().map(PanelState::panelId).orElse(null), areaOrUsual(current.perspectiveId()), events);
            return events.isEmpty() ? Workspace.Transition.unchanged(current) : new Workspace.Transition(updated, events);
        }));
    }

    /** A window that fills the area is the one in front. */
    private static CommandResult maximizePanel(Workspace workspace, MaximizePanel command) {
        WorkspaceState next = workspace.update(current -> {
            PanelState panel = current.panel(command.panelId()).orElse(null);
            if (panel == null || panel.maximized() == command.maximized()) return Workspace.Transition.unchanged(current);
            PanelState changed = panel.withMaximized(command.maximized());
            WorkspaceState updated = current.withPanel(changed);
            if (changed.maximized()) updated = updated.withInFront(changed.panelId());
            return new Workspace.Transition(updated, List.of(new PanelMoved(updated.version(), changed)));
        });
        return next.panel(command.panelId()).isPresent() ? CommandResult.ok(next)
                : CommandResult.failed(next, "Fenster nicht gefunden: " + command.panelId());
    }

    private CommandResult configureChart(Workspace workspace, ConfigureChart command) {
        String group = linkOf(PanelKind.CHART, command.group());
        WorkspaceState next = workspace.update(current -> {
            List<PanelState> panels = new ArrayList<>();
            List<PanelState> changed = new ArrayList<>();
            for (PanelState panel : current.panels()) {
                boolean addressed = panel.kind() == PanelKind.CHART && (panel.panelId().equals(command.panelId())
                        || (command.panelId() == null && Objects.equals(panel.group(), group)));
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
        if (command.productPrices() != null) updated = updated.withProductPrices(command.productPrices());
        return updated;
    }

    private CommandResult configureNews(Workspace workspace, ConfigureNews command) {
        return updatePanel(workspace, command.panelId(), panel -> panel.kind() == PanelKind.NEWS
                        ? panel.withSettings(command.settings()) : panel,
                (version, panel) -> new PanelConfigured(version, panel));
    }

    private CommandResult configureTimeAndSales(Workspace workspace, ConfigureTimeAndSales command) {
        return updatePanel(workspace, command.panelId(), panel -> {
            if (panel.kind() != PanelKind.TIME_AND_SALES) return panel;
            PanelSettings.TimeAndSalesSettings current = panel.settings() instanceof PanelSettings.TimeAndSalesSettings settings
                    ? settings : PanelSettings.TimeAndSalesSettings.defaults();
            return panel.withSettings(new PanelSettings.TimeAndSalesSettings(
                    command.window() != null ? command.window() : current.window(),
                    command.filter() != null ? command.filter() : current.filter()));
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
                : CommandResult.failed(next, "Fenster nicht gefunden: " + panelId);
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
        var updated = watchlists.add(command.watchlistId(), new WatchlistEntry(name, command.listing(), "", command.isin(), command.wkn()), command.place());
        return emit(workspace, state -> new WatchlistChanged(state.version(), updated.id()));
    }

    private CommandResult addToWatchlist(Workspace workspace, AddManyToWatchlist command) {
        if (watchlists == null) return CommandResult.failed(workspace.state(), "Watchlists nicht verfügbar.");
        var updated = watchlists.addAll(command.watchlistId(), command.newName(), command.entries());
        return emit(workspace, state -> new WatchlistChanged(state.version(), updated.id()));
    }

    private CommandResult removeFromWatchlist(Workspace workspace, RemoveFromWatchlist command) {
        if (watchlists == null) return CommandResult.failed(workspace.state(), "Watchlists nicht verfügbar.");
        var updated = watchlists.remove(command.watchlistId(), new ListingId(command.listingId()));
        return emit(workspace, state -> new WatchlistChanged(state.version(), updated.id()));
    }

    private CommandResult moveWatchlistEntries(Workspace workspace, MoveWatchlistEntries command) {
        if (watchlists == null) return CommandResult.failed(workspace.state(), "Watchlists nicht verfügbar.");
        var updated = watchlists.move(command.fromId(), command.toId(), command.listingIds().stream().map(ListingId::new).toList(), command.place());
        return emit(workspace, state -> new WatchlistChanged(state.version(), updated.id()));
    }

    /**
     * The steps the user would take one after the other: the ticket turns to the instrument, comes on screen and is
     * filled in. One that goes with the others gets the instrument like a pick in a list, any other one as its own.
     */
    private CommandResult prepareOrder(PrepareOrder command) {
        WorkspaceState state = workspace().state();
        Instrument instrument = command.instrument() != null ? command.instrument() : resolveInstrument(command.instrumentId()).orElse(null);
        if (instrument == null) return CommandResult.failed(state, "Wertpapier nicht gefunden: " + command.instrumentId());
        PanelState ticket = state.panelOfKind(PanelKind.ORDER).orElse(null);
        WorkspaceCommand turn = new TurnToInstrument(ticket == null ? null : ticket.panelId(), instrument, command.listing());
        WorkspaceCommand show = new ShowTool(PanelKind.ORDER.id(), true);
        // Only a window on screen leads the others, so one with a chain of its own is shown first.
        List<WorkspaceCommand> steps = ticket == null || ticket.followsFocus() ? List.of(turn, show) : List.of(show, turn);
        for (WorkspaceCommand step : steps) {
            CommandResult taken = handle(step);
            if (!taken.ok()) return taken;
        }
        WorkspaceState filled = workspace().update(current -> {
            Selection shown = current.panelOfKind(PanelKind.ORDER).flatMap(panel -> current.selection(panel.selectionGroup())).orElse(null);
            // The user was faster and has turned to another instrument, which these fields are not for.
            if (shown == null || !shown.instrument().id().equals(instrument.id())) return Workspace.Transition.unchanged(current);
            return new Workspace.Transition(current, List.of(new OrderDraftPrepared(current.version(), shown, command.side(), command.type(),
                    command.quantity(), command.limit(), command.stop(), command.validUntil())));
        });
        return CommandResult.ok(filled, filled.panelOfKind(PanelKind.ORDER).map(PanelState::panelId).orElse(null));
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
