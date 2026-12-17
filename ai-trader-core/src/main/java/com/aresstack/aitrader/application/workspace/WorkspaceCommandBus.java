package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.NewsSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.*;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * Executes commands against a {@link Workspace} on a worker executor.
 *
 * <p>Pure layout changes are applied immediately. Selections that need provider lookups
 * (instrument by id, listings of an instrument) run on the executor; a lookup that finishes
 * after a newer selection for the same group is discarded.
 */
public final class WorkspaceCommandBus implements CommandBus {
    private final Workspace workspace;
    private final MarketOverview overview;
    private final ListingPreference listingPreference;
    private final Watchlists watchlists;
    private final ConnectionActions connection;
    private final Executor executor;
    private final Map<String, AtomicLong> selectionSequence = new ConcurrentHashMap<>();
    private final AtomicLong panelIds = new AtomicLong();

    public WorkspaceCommandBus(Workspace workspace, MarketOverview overview, ListingPreference listingPreference,
                               Watchlists watchlists, ConnectionActions connection) {
        this(workspace, overview, listingPreference, watchlists, connection,
                Executors.newCachedThreadPool(runnable -> {
                    Thread thread = new Thread(runnable, "workspace-commands");
                    thread.setDaemon(true);
                    return thread;
                }));
    }

    public WorkspaceCommandBus(Workspace workspace, MarketOverview overview, ListingPreference listingPreference,
                               Watchlists watchlists, ConnectionActions connection, Executor executor) {
        this.workspace = Objects.requireNonNull(workspace, "workspace");
        this.overview = Objects.requireNonNull(overview, "overview");
        this.listingPreference = listingPreference == null ? ListingPreference.first() : listingPreference;
        this.watchlists = watchlists;
        this.connection = connection == null ? ConnectionActions.unavailable() : connection;
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    public Workspace workspace() {
        return workspace;
    }

    @Override public CompletableFuture<CommandResult> execute(WorkspaceCommand command) {
        Objects.requireNonNull(command, "command");
        CompletableFuture<CommandResult> result = new CompletableFuture<>();
        executor.execute(() -> {
            try {
                result.complete(handle(command));
            } catch (RuntimeException failure) {
                result.complete(CommandResult.failed(workspace.state(), message(failure)));
            }
        });
        return result;
    }

    /** Report a broker session change from the composition root. */
    public void connectionChanged(ConnectionState state) {
        workspace.update(current -> {
            if (current.connection() == state) return Workspace.Transition.unchanged(current);
            WorkspaceState next = current.withConnection(state);
            return new Workspace.Transition(next, List.of(new ConnectionChanged(next.version(), state)));
        });
    }

    private CommandResult handle(WorkspaceCommand command) {
        return switch (command) {
            case SelectInstrument select -> selectInstrument(select);
            case SelectListing select -> selectListing(select);
            case OpenPanel open -> openPanel(open);
            case ClosePanel close -> closePanel(close.panelId());
            case UndockPanel undock -> undockPanel(undock);
            case ConfigureChart configure -> configureChart(configure);
            case ConfigureNews configure -> configureNews(configure);
            case SetExplorerMode mode -> setExplorerMode(mode.mode());
            case ShowExplorer show -> sidebars(show.visible(), null, null);
            case ShowAssistant show -> sidebars(null, show.visible(), null);
            case ShowOrderPanel show -> sidebars(null, null, show.visible());
            case ApplyConfiguration apply -> applyConfiguration(apply.configuration());
            case AddToWatchlist add -> addToWatchlist(add);
            case RemoveFromWatchlist remove -> removeFromWatchlist(remove);
            case PrepareOrder prepare -> prepareOrder(prepare);
            case OpenNewsArticle open -> emit(new NewsArticleOpened(workspace.state().version(), open.articleId()));
            case Connect ignored -> { connection.connect(); yield CommandResult.ok(workspace.state()); }
            case Disconnect ignored -> { connection.disconnect(); yield CommandResult.ok(workspace.state()); }
        };
    }

    // ── Selection ──────────────────────────────────────────────

    private CommandResult selectInstrument(SelectInstrument command) {
        long sequence = nextSequence(command.group());
        Instrument instrument = command.instrument() != null ? command.instrument()
                : resolveInstrument(command.instrumentId()).orElse(null);
        if (instrument == null) {
            return failSelection(command.group(), "Instrument nicht gefunden: " + command.instrumentId());
        }
        Listing listing = command.listing();
        if (listing == null) listing = chooseListing(instrument).orElse(null);
        if (isStale(command.group(), sequence)) return CommandResult.ok(workspace.state());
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

    private CommandResult selectListing(SelectListing command) {
        WorkspaceState current = workspace.state();
        Selection selection = current.selection(command.group()).orElse(null);
        if (selection == null) return CommandResult.failed(current, "Keine Auswahl in Gruppe " + command.group() + ".");
        long sequence = nextSequence(command.group());
        Listing listing = command.listing();
        if (listing == null) {
            listing = overview.listings(selection.instrument()).stream()
                    .filter(candidate -> candidate.id().value().equals(command.listingId())).findFirst().orElse(null);
        }
        if (listing == null) return failSelection(command.group(), "Handelsplatz nicht gefunden: " + command.listingId());
        if (!listing.instrumentId().equals(selection.instrument().id())) {
            return CommandResult.failed(current, "Handelsplatz gehört nicht zum ausgewählten Instrument.");
        }
        if (isStale(command.group(), sequence)) return CommandResult.ok(workspace.state());
        Selection updated = selection.withListing(listing);
        return CommandResult.ok(workspace.update(state -> {
            WorkspaceState next = state.withSelection(command.group(), updated);
            return new Workspace.Transition(next, List.of(
                    new ListingSelected(next.version(), command.group(), updated, command.sourcePanelId())));
        }));
    }

    private Optional<Instrument> resolveInstrument(String instrumentId) {
        List<Instrument> found = overview.findInstruments(instrumentId).instruments();
        return found.stream().filter(candidate -> candidate.id().equalsIgnoreCase(instrumentId)).findFirst()
                .or(() -> found.stream().filter(candidate -> candidate.wkn().equalsIgnoreCase(instrumentId)
                        || candidate.isin().equalsIgnoreCase(instrumentId)).findFirst());
    }

    private Optional<Listing> chooseListing(Instrument instrument) {
        if (instrument.exchangeIds().isEmpty()) return Optional.empty();
        return listingPreference.choose(overview.listings(instrument));
    }

    private long nextSequence(String group) {
        return selectionSequence.computeIfAbsent(group, key -> new AtomicLong()).incrementAndGet();
    }

    private boolean isStale(String group, long sequence) {
        return selectionSequence.get(group).get() != sequence;
    }

    private CommandResult failSelection(String group, String message) {
        WorkspaceState state = workspace.update(current -> new Workspace.Transition(current,
                List.of(new SelectionFailed(current.version(), group, message))));
        return CommandResult.failed(state, message);
    }

    // ── Panels ─────────────────────────────────────────────────

    private CommandResult openPanel(OpenPanel command) {
        String[] reference = new String[1];
        WorkspaceState next = workspace.update(current -> {
            if (command.focusExisting()) {
                Optional<PanelState> existing = current.panels().stream()
                        .filter(panel -> panel.kind() == command.kind()
                                && Objects.equals(panel.group(), command.group())).findFirst();
                if (existing.isPresent()) {
                    reference[0] = existing.get().panelId();
                    return Workspace.Transition.unchanged(current);
                }
            }
            PanelState panel = new PanelState(newPanelId(command.kind()), command.kind(), command.group(),
                    command.settings(), nextRow(current), 0, false);
            reference[0] = panel.panelId();
            List<PanelState> panels = new ArrayList<>(current.panels());
            panels.add(panel);
            WorkspaceState updated = current.withPanels(panels);
            return new Workspace.Transition(updated, List.of(new PanelOpened(updated.version(), panel)));
        });
        return CommandResult.ok(next, reference[0]);
    }

    private CommandResult closePanel(String panelId) {
        WorkspaceState next = workspace.update(current -> {
            if (current.panel(panelId).isEmpty()) return Workspace.Transition.unchanged(current);
            List<PanelState> panels = new ArrayList<>(current.panels());
            panels.removeIf(panel -> panel.panelId().equals(panelId));
            WorkspaceState updated = current.withPanels(panels);
            return new Workspace.Transition(updated, List.of(new PanelClosed(updated.version(), panelId)));
        });
        return CommandResult.ok(next);
    }

    private CommandResult undockPanel(UndockPanel command) {
        return updatePanel(command.panelId(), panel -> panel.withUndocked(command.undocked()),
                (version, panel) -> new PanelDockingChanged(version, panel));
    }

    private CommandResult configureChart(ConfigureChart command) {
        WorkspaceState next = workspace.update(current -> {
            List<PanelState> panels = new ArrayList<>();
            List<PanelState> changed = new ArrayList<>();
            for (PanelState panel : current.panels()) {
                boolean addressed = panel.kind() == PanelKind.CHART && (panel.panelId().equals(command.panelId())
                        || (command.panelId() == null && Objects.equals(panel.group(), command.group())));
                if (addressed && panel.settings() instanceof ChartSettings settings) {
                    PanelState patched = panel.withSettings(patch(settings, command));
                    panels.add(patched);
                    changed.add(patched);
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
        return updated;
    }

    private CommandResult configureNews(ConfigureNews command) {
        return updatePanel(command.panelId(), panel -> panel.kind() == PanelKind.NEWS
                        ? panel.withSettings(new NewsSettings(command.onlySelectedInstrument())) : panel,
                (version, panel) -> new PanelConfigured(version, panel));
    }

    private CommandResult updatePanel(String panelId, java.util.function.UnaryOperator<PanelState> change,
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

    // ── Sidebars, explorer, configuration ──────────────────────

    private CommandResult setExplorerMode(ExplorerMode mode) {
        if (!mode.available()) {
            return CommandResult.failed(workspace.state(), mode.label() + ": noch keine Datenquelle verfügbar.");
        }
        return CommandResult.ok(workspace.update(current -> {
            if (current.explorerMode() == mode) return Workspace.Transition.unchanged(current);
            WorkspaceState updated = current.withExplorerMode(mode);
            return new Workspace.Transition(updated, List.of(new ExplorerModeChanged(updated.version(), mode)));
        }));
    }

    private CommandResult sidebars(Boolean explorer, Boolean assistant, Boolean orderPanel) {
        return CommandResult.ok(workspace.update(current -> {
            boolean e = explorer == null ? current.explorerVisible() : explorer;
            boolean a = assistant == null ? current.assistantVisible() : assistant;
            boolean o = orderPanel == null ? current.orderPanelVisible() : orderPanel;
            if (e == current.explorerVisible() && a == current.assistantVisible() && o == current.orderPanelVisible()) {
                return Workspace.Transition.unchanged(current);
            }
            WorkspaceState updated = current.withSidebars(e, a, o);
            return new Workspace.Transition(updated, List.of(new SidebarsChanged(updated.version(), e, a, o)));
        }));
    }

    private CommandResult applyConfiguration(WorkspaceConfiguration configuration) {
        List<PanelState> panels = new ArrayList<>();
        for (PanelConfiguration panel : configuration.panels()) {
            panels.add(new PanelState(newPanelId(panel.kind()), panel.kind(), panel.group(), panel.settings(),
                    panel.row(), panel.column(), false));
        }
        // Keep selections of groups the configuration does not override; references are re-resolved below.
        WorkspaceState next = workspace.update(current -> {
            Map<String, Selection> selections = new LinkedHashMap<>(current.selections());
            WorkspaceState updated = current.withLayout(configuration.id(), configuration.name(),
                    configuration.explorerMode(), configuration.explorerVisible(), configuration.assistantVisible(),
                    configuration.orderPanelVisible(), selections, panels);
            return new Workspace.Transition(updated, List.of(new WorkspaceSwitched(updated.version(), updated)));
        });
        for (Map.Entry<String, SelectionReference> entry : configuration.selections().entrySet()) {
            if (next.selection(entry.getKey()).isEmpty()) restoreSelection(entry.getKey(), entry.getValue());
        }
        return CommandResult.ok(workspace.state());
    }

    private void restoreSelection(String group, SelectionReference reference) {
        try {
            selectInstrument(SelectInstrument.byId(group, reference.instrumentId()));
            if (reference.listingId() != null && workspace.state().selection(group).isPresent()) {
                selectListing(new SelectListing(group, null, reference.listingId(), null));
            }
        } catch (RuntimeException failure) {
            failSelection(group, message(failure));
        }
    }

    // ── Watchlist, order, news ─────────────────────────────────

    private CommandResult addToWatchlist(AddToWatchlist command) {
        if (watchlists == null) return CommandResult.failed(workspace.state(), "Watchlists nicht verfügbar.");
        String name = command.instrumentName() == null ? command.listing().instrumentId() : command.instrumentName();
        var updated = watchlists.add(command.watchlistId(), new WatchlistEntry(name, command.listing()));
        return emit(new WatchlistChanged(workspace.state().version(), updated.id()));
    }

    private CommandResult removeFromWatchlist(RemoveFromWatchlist command) {
        if (watchlists == null) return CommandResult.failed(workspace.state(), "Watchlists nicht verfügbar.");
        var updated = watchlists.remove(command.watchlistId(), new ListingId(command.listingId()));
        return emit(new WatchlistChanged(workspace.state().version(), updated.id()));
    }

    private CommandResult prepareOrder(PrepareOrder command) {
        WorkspaceState next = workspace.update(current -> {
            if (current.selection(command.group()).isEmpty()) return Workspace.Transition.unchanged(current);
            WorkspaceState updated = current.orderPanelVisible() ? current
                    : current.withSidebars(current.explorerVisible(), current.assistantVisible(), true);
            List<WorkspaceEvent> events = new ArrayList<>();
            if (updated != current) {
                events.add(new SidebarsChanged(updated.version(), updated.explorerVisible(),
                        updated.assistantVisible(), true));
            }
            events.add(new OrderDraftPrepared(updated.version(), command.group(), command.side(), command.type(),
                    command.quantity(), command.limit(), command.stop(), command.validUntil()));
            return new Workspace.Transition(updated, events);
        });
        return next.selection(command.group()).isPresent() ? CommandResult.ok(next)
                : CommandResult.failed(next, "Keine Auswahl in Gruppe " + command.group() + ".");
    }

    private CommandResult emit(WorkspaceEvent event) {
        return CommandResult.ok(workspace.update(current ->
                new Workspace.Transition(current, List.of(event))));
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
