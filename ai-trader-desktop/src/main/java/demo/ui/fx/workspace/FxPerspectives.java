package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.CommandBus;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.PerspectiveEvent;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * JavaFX projection of the perspective set: tab list, active id and one {@link FxWorkspace}
 * per perspective, all updated on the FX thread. Workspaces stay alive while inactive.
 */
public final class FxPerspectives implements AutoCloseable {
    /** Tab model entry. */
    public record Tab(String id, String name) { }

    private final Perspectives perspectives;
    private final CommandBus bus;
    private final ObservableList<Tab> tabs = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper activeId = new ReadOnlyStringWrapper();
    private final Map<String, FxWorkspace> workspaces = new LinkedHashMap<>();
    private final Subscription subscription;
    private Consumer<String> onFailure = message -> { };

    public FxPerspectives(Perspectives perspectives, CommandBus bus) {
        this.perspectives = perspectives;
        this.bus = bus;
        subscription = perspectives.observe(event -> onFx(() -> apply(event)));
        refreshTabs();
        activeId.set(perspectives.activeId());
    }

    public ObservableList<Tab> tabs() {
        return tabs;
    }

    public ReadOnlyStringProperty activeIdProperty() {
        return activeId.getReadOnlyProperty();
    }

    public String activeId() {
        return activeId.get();
    }

    /** Projection of one perspective, created on first use and kept. */
    public FxWorkspace workspace(String perspectiveId) {
        return workspaces.computeIfAbsent(perspectiveId, id -> {
            FxWorkspace workspace = new FxWorkspace(perspectives.workspace(id).orElseThrow(), bus);
            workspace.setOnFailure(message -> onFailure.accept(message));
            return workspace;
        });
    }

    /** What was closed or deleted and can be brought back; told on the thread that did it. */
    public com.aresstack.aitrader.application.workspace.UndoHistory history() {
        return perspectives.history();
    }

    public FxWorkspace active() {
        return workspace(activeId());
    }

    /**
     * The perspective a window belongs to. That is the one in front, or another one for a window that stands beside the main
     * window whatever perspective is shown; for a window that is gone it is the one in front.
     */
    public FxWorkspace of(String panelId) {
        if (active().state().panel(panelId).isPresent()) return active();
        return perspectives.ids().stream().filter(id -> perspectives.workspace(id).filter(any -> any.state().panel(panelId).isPresent()).isPresent())
                .findFirst().map(this::workspace).orElseGet(this::active);
    }

    /** The other perspectives with windows on screen: they stand beside the main window, see {@link WorkspaceState#outside}. */
    public List<WorkspaceState> alsoOnScreen() {
        return bus instanceof com.aresstack.aitrader.application.workspace.WorkspaceCommandBus commands ? commands.alsoOnScreen() : List.of();
    }

    public void setOnFailure(Consumer<String> handler) {
        onFailure = handler == null ? message -> { } : handler;
        workspaces.values().forEach(workspace -> workspace.setOnFailure(onFailure));
    }

    public CompletableFuture<CommandResult> execute(WorkspaceCommand command) {
        return active().execute(command);
    }

    private void apply(PerspectiveEvent event) {
        switch (event) {
            case PerspectiveEvent.Closed closed -> {
                FxWorkspace removed = workspaces.remove(closed.perspectiveId());
                if (removed != null) removed.close();
                refreshTabs();
            }
            case PerspectiveEvent.Activated activated -> {
                refreshTabs();
                activeId.set(activated.perspectiveId());
            }
            default -> refreshTabs();
        }
    }

    private void refreshTabs() {
        List<Tab> current = perspectives.ids().stream()
                .map(id -> new Tab(id, perspectives.workspace(id).map(w -> w.state().name()).orElse(id))).toList();
        if (!current.equals(tabs)) tabs.setAll(current);
    }

    private static void onFx(Runnable action) {
        if (Platform.isFxApplicationThread()) action.run();
        else Platform.runLater(action);
    }

    @Override public void close() {
        subscription.close();
        workspaces.values().forEach(FxWorkspace::close);
        workspaces.clear();
    }
}
