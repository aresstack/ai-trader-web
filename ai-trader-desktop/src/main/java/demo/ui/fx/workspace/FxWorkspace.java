package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.CommandBus;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.Workspace;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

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
 */
public final class FxWorkspace implements AutoCloseable {
    private final Workspace workspace;
    private final CommandBus bus;
    private final ReadOnlyObjectWrapper<WorkspaceState> state = new ReadOnlyObjectWrapper<>();
    private final List<Consumer<WorkspaceEvent>> listeners = new CopyOnWriteArrayList<>();
    private final Subscription subscription;
    private Consumer<String> onFailure = message -> { };

    public FxWorkspace(Workspace workspace, CommandBus bus) {
        this.workspace = Objects.requireNonNull(workspace, "workspace");
        this.bus = Objects.requireNonNull(bus, "bus");
        state.set(workspace.state());
        subscription = workspace.observe(event -> onFx(() -> {
            // Keep the property ahead of the event so listeners see the state the event describes.
            if (event.version() >= state.get().version()) state.set(workspace.state());
            for (Consumer<WorkspaceEvent> listener : listeners) listener.accept(event);
        }));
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

    /** Receive events on the FX thread. */
    public Subscription onEvent(Consumer<WorkspaceEvent> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    public void setOnFailure(Consumer<String> handler) {
        onFailure = handler == null ? message -> { } : handler;
    }

    /** Surface a problem that did not go through a command, on the FX thread. */
    public void reportFailure(String message) {
        onFx(() -> onFailure.accept(message));
    }

    /** Issue a command; failures are reported to the failure handler on the FX thread. */
    public CompletableFuture<CommandResult> execute(WorkspaceCommand command) {
        CompletableFuture<CommandResult> result = bus.execute(command);
        result.whenComplete((outcome, failure) -> onFx(() -> {
            if (failure != null) onFailure.accept(failure.getMessage() == null ? "Vorgang fehlgeschlagen." : failure.getMessage());
            else if (!outcome.ok()) onFailure.accept(outcome.message());
        }));
        return result;
    }

    private static void onFx(Runnable action) {
        if (Platform.isFxApplicationThread()) action.run();
        else Platform.runLater(action);
    }

    @Override public void close() {
        subscription.close();
        listeners.clear();
    }
}
