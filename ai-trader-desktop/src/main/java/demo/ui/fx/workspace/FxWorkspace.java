package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.ColourGroup;
import com.aresstack.aitrader.application.workspace.CommandBus;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.Workspace;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketScope;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.Node;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * JavaFX projection of the core workspace.
 *
 * <p>Commands are forwarded unchanged to the bus (which runs them off the FX thread); events
 * and state are republished on the FX thread so views can bind without synchronisation.
 *
 * <p>A window gets the workspace {@linkplain #in seen from itself}: what the user picks in its list
 * ({@link #pick}) or narrows it to ({@link #showPlace}, {@link #showBranch}) then goes where the window's
 * chain leads, without the window knowing its link.
 */
public final class FxWorkspace implements AutoCloseable {
    /** Under this key the node of a window keeps the workspace as the window sees it. */
    private static final String SEEN_FROM_HERE = "aitrader.workspace";

    private final Workspace workspace;
    private final CommandBus bus;
    private final ReadOnlyObjectWrapper<WorkspaceState> state;
    private final List<Consumer<WorkspaceEvent>> listeners;
    private final Subscription subscription;
    /** The perspective's own one, for the view of a window; else this. */
    private final FxWorkspace whole;
    private final String panelId;
    private Consumer<String> onFailure = message -> { };

    public FxWorkspace(Workspace workspace, CommandBus bus) {
        this.workspace = Objects.requireNonNull(workspace, "workspace");
        this.bus = Objects.requireNonNull(bus, "bus");
        whole = this;
        panelId = null;
        listeners = new CopyOnWriteArrayList<>();
        state = new ReadOnlyObjectWrapper<>(workspace.state());
        subscription = workspace.observe(event -> onFx(() -> {
            // Keep the property ahead of the event so listeners see the state the event describes.
            if (event.version() >= state.get().version()) state.set(workspace.state());
            for (Consumer<WorkspaceEvent> listener : listeners) listener.accept(event);
        }));
    }

    private FxWorkspace(FxWorkspace whole, String panelId) {
        this.whole = whole;
        this.panelId = Objects.requireNonNull(panelId, "panelId");
        workspace = whole.workspace;
        bus = whole.bus;
        listeners = whole.listeners;
        state = whole.state;
        subscription = () -> { };
    }

    /** The same workspace seen from one window; closing it closes nothing. */
    public FxWorkspace in(String panelId) {
        return new FxWorkspace(whole, panelId);
    }

    /** Everything in this node, which is the content of a window, finds this workspace with {@link #around}. */
    public void surround(Node window) {
        window.getProperties().put(SEEN_FROM_HERE, this);
    }

    /**
     * The workspace seen from the window a node is in, for what is shared by all windows, such as an entry of the
     * right-click menu; empty for a node outside of all windows, such as the search in the title bar.
     */
    public static Optional<FxWorkspace> around(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (at.hasProperties() && at.getProperties().get(SEEN_FROM_HERE) instanceof FxWorkspace seen) return Optional.of(seen);
        }
        return Optional.empty();
    }

    /** Whether both are the workspace of the same perspective, from whichever window it is seen. */
    public boolean same(FxWorkspace other) {
        return other != null && other.whole == whole;
    }

    /** The window this workspace is seen from; empty for the perspective as a whole. */
    public Optional<String> panelId() {
        return Optional.ofNullable(panelId);
    }

    public ReadOnlyObjectProperty<WorkspaceState> stateProperty() {
        return state.getReadOnlyProperty();
    }

    public WorkspaceState state() {
        return state.get();
    }

    public Optional<Selection> selection(String group) {
        return state.get().selection(group);
    }

    /**
     * The instrument in focus: that of the instrument window the user worked in last, else the main
     * group's. Windows that are not bound to one instrument start with it.
     */
    public Optional<Selection> focusSelection() {
        if (bus instanceof com.aresstack.aitrader.application.workspace.WorkspaceCommandBus commands) {
            return commands.focusSelection(state.get());
        }
        return selection(WorkspaceState.DEFAULT_GROUP);
    }

    /**
     * The stored instrument a window or group still waits for, e.g. after a start before the login.
     * Its name can be shown, the instrument itself is not available yet.
     */
    public Optional<com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference> pendingSelection(String group) {
        if (bus instanceof com.aresstack.aitrader.application.workspace.WorkspaceCommandBus commands) {
            return commands.perspectives().pendingSelection(state.get().perspectiveId(), group);
        }
        return Optional.empty();
    }

    /**
     * The instrument kept under a selection key, see {@link PanelState#selectionGroup()}: the one shown, or the
     * stored one it waits for, as far as that is known before the login.
     */
    public Optional<Instrument> instrument(String key) {
        return selection(key).map(Selection::instrument)
                .or(() -> pendingSelection(key).map(reference -> reference.instrument()));
    }

    /** The same for a tab of a window, also one that is not in front. */
    public Optional<Instrument> instrumentOf(String panelId, String tabId) {
        return state.get().panel(panelId).flatMap(window -> window.selectionGroups(tabId).stream().map(this::instrument).flatMap(Optional::stream).findFirst());
    }

    /** What the windows of a colour show, in whichever perspective; empty while no window but the given one wears it. */
    public Optional<Instrument> instrumentOf(ColourGroup colour, String exceptPanelId) {
        if (bus instanceof com.aresstack.aitrader.application.workspace.WorkspaceCommandBus commands) {
            return commands.instrumentOf(colour, exceptPanelId);
        }
        return instrument(colour.id());
    }

    /** The window the linked ones follow at the moment; empty while none has the focus that shows an instrument. */
    public Optional<PanelState> leadingWindow() {
        if (bus instanceof com.aresstack.aitrader.application.workspace.WorkspaceCommandBus commands) {
            return commands.leadingWindow(state.get());
        }
        return Optional.empty();
    }

    // ── What the user chooses in a window ──────────────────────

    /**
     * The user picked an instrument in this window's list, with a double click or Enter: whoever goes by the list shows
     * it, and there is a chart to be seen with it, see {@link WorkspaceCommand.PickInstrument}. A list does not call this
     * itself; {@code ListPick} does, the same way for every list.
     *
     * @param listing the venue the list shows it at; null for the usual one
     */
    public CompletableFuture<CommandResult> pick(Instrument instrument, Listing listing) {
        return pick(instrument, listing, Chart.THERE);
    }

    /** @param chart what happens to the chart: nothing when the caller opens another window for the pick */
    public CompletableFuture<CommandResult> pick(Instrument instrument, Listing listing, Chart chart) {
        return execute(WorkspaceCommand.PickInstrument.of(panelId, instrument, listing).with(chart));
    }

    /** The same for a list that knows an ISIN or another number only. */
    public CompletableFuture<CommandResult> pick(String instrumentId, Chart chart) {
        return execute(WorkspaceCommand.PickInstrument.byId(panelId, instrumentId).with(chart));
    }

    /**
     * This window turns to an instrument by itself, e.g. back to an order begun or to a plan opened from its menu; the
     * windows linked with it go along and its chain stays as it is, see {@link WorkspaceCommand.TurnToInstrument}. What
     * the user names in the title of the window is an {@link WorkspaceCommand.AssignInstrument} instead.
     */
    public CompletableFuture<CommandResult> turnTo(Instrument instrument, Listing listing) {
        return execute(new WorkspaceCommand.TurnToInstrument(panelId, instrument, listing));
    }

    /** Whether a selection under this key was picked in a list that speaks to the same windows as this one's. */
    public boolean picksInto(String key) {
        return state.get().window(panelId).filter(panel -> panel.kind().lists()).map(PanelState::pickGroup).orElse(WorkspaceState.DEFAULT_GROUP).equals(key);
    }

    /**
     * What this window's chain says right now; for a list that is what the windows that go by it show, wherever it was
     * chosen, and for an unlinked one what was picked in it last. Before the login the instrument waited for, without
     * its venue.
     */
    public Optional<Selection> shown() {
        String key = state.get().window(panelId).filter(panel -> panel.kind().linkable()).map(PanelState::selectionGroup).orElse(WorkspaceState.FOCUS_GROUP);
        return selection(key).or(() -> instrument(key).map(instrument -> new Selection(instrument, null)));
    }

    /**
     * The user narrowed this window to a place; the windows linked with it are narrowed too, as far as they can
     * be. This window hears of it like the others, through {@code WorkspacePanel.scopeChanged}.
     *
     * @param place null for the whole world
     */
    public CompletableFuture<CommandResult> showPlace(MarketScope.Place place) {
        return execute(new WorkspaceCommand.ShowPlace(panelId, place));
    }

    /**
     * The same for a line of business.
     *
     * @param branch null for all of them
     */
    public CompletableFuture<CommandResult> showBranch(MarketScope.Branch branch) {
        return execute(new WorkspaceCommand.ShowBranch(panelId, branch));
    }

    /** What this window is narrowed to; for the perspective as a whole what the plainly linked windows are. */
    public MarketScope scope() {
        WorkspaceState now = state.get();
        return panelId == null ? now.scope(WorkspaceState.FOCUS_GROUP)
                : now.window(panelId).map(now::scopeOf).orElse(MarketScope.ALL);
    }

    /** What the windows of a colour are narrowed to; everything while no window but the given one is narrowed by it. */
    public MarketScope scopeOf(ColourGroup colour, String exceptPanelId) {
        if (bus instanceof com.aresstack.aitrader.application.workspace.WorkspaceCommandBus commands) {
            return commands.scopeOf(colour, exceptPanelId);
        }
        return state.get().scope(colour.id());
    }

    /** Where the window would stand in the middle that this command makes; empty when it goes elsewhere or cannot be made. */
    public Optional<PanelBounds> placeOf(WorkspaceCommand.TakeOutTab command) {
        return bus instanceof com.aresstack.aitrader.application.workspace.WorkspaceCommandBus commands ? commands.placeOf(command) : Optional.empty();
    }

    /** Receive events on the FX thread. */
    public Subscription onEvent(Consumer<WorkspaceEvent> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    public void setOnFailure(Consumer<String> handler) {
        whole.onFailure = handler == null ? message -> { } : handler;
    }

    /** Surface a problem that did not go through a command, on the FX thread. */
    public void reportFailure(String message) {
        onFx(() -> whole.onFailure.accept(message));
    }

    /** Issue a command; failures are reported to the failure handler on the FX thread. */
    public CompletableFuture<CommandResult> execute(WorkspaceCommand command) {
        CompletableFuture<CommandResult> result = bus.execute(command);
        result.whenComplete((outcome, failure) -> onFx(() -> {
            if (failure != null) whole.onFailure.accept(failure.getMessage() == null ? "Vorgang fehlgeschlagen." : failure.getMessage());
            else if (!outcome.ok()) whole.onFailure.accept(outcome.message());
        }));
        return result;
    }

    private static void onFx(Runnable action) {
        if (Platform.isFxApplicationThread()) action.run();
        else Platform.runLater(action);
    }

    @Override public void close() {
        if (whole != this) return;
        subscription.close();
        listeners.clear();
    }
}
