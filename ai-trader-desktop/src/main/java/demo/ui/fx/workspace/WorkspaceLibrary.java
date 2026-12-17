package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Saved workspaces: built-in defaults merged with the user's file. Switching applies the
 * configuration through the command bus; saving captures the current layout from the shell.
 */
public final class WorkspaceLibrary {
    private final FxWorkspace workspace;
    private final WorkspaceStore store;
    private final Executor worker;
    private final ObservableList<WorkspaceConfiguration> configurations = FXCollections.observableArrayList();

    public WorkspaceLibrary(FxWorkspace workspace, WorkspaceStore store, Executor worker) {
        this.workspace = workspace;
        this.store = store;
        this.worker = worker;
    }

    public ObservableList<WorkspaceConfiguration> configurations() {
        return configurations;
    }

    /** Load user workspaces; built-in ids missing from the file keep their defaults. */
    public List<WorkspaceConfiguration> load() {
        List<WorkspaceConfiguration> merged = new ArrayList<>();
        List<WorkspaceConfiguration> stored;
        try {
            stored = store.load();
        } catch (RuntimeException failure) {
            workspace.reportFailure(failure.getMessage());
            stored = List.of();
        }
        for (WorkspaceConfiguration preset : WorkspaceConfiguration.defaults()) {
            merged.add(stored.stream().filter(saved -> saved.id().equals(preset.id())).findFirst().orElse(preset));
        }
        for (WorkspaceConfiguration saved : stored) {
            if (merged.stream().noneMatch(existing -> existing.id().equals(saved.id()))) merged.add(saved);
        }
        configurations.setAll(merged);
        return merged;
    }

    public Optional<WorkspaceConfiguration> find(String id) {
        return configurations.stream().filter(configuration -> configuration.id().equals(id)).findFirst();
    }

    public void switchTo(String id) {
        find(id).ifPresent(configuration -> workspace.execute(new WorkspaceCommand.ApplyConfiguration(configuration)));
    }

    /** Persist the current layout under its own id. */
    public void saveCurrent(Supplier<WorkspaceConfiguration> capture) {
        store(capture.get());
    }

    /** Persist the current layout under a new id derived from the name. */
    public void saveAs(String name, Supplier<WorkspaceConfiguration> capture) {
        String id = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (id.isBlank()) id = "workspace-" + System.currentTimeMillis();
        WorkspaceConfiguration saved = capture.get().withIdAndName(id, name);
        store(saved);
        workspace.execute(new WorkspaceCommand.ApplyConfiguration(saved));
    }

    public void delete(String id) {
        if (WorkspaceConfiguration.defaults().stream().anyMatch(preset -> preset.id().equals(id))) return;
        configurations.removeIf(configuration -> configuration.id().equals(id));
        persist();
    }

    private void store(WorkspaceConfiguration saved) {
        configurations.removeIf(configuration -> configuration.id().equals(saved.id()));
        configurations.add(saved);
        persist();
    }

    private void persist() {
        List<WorkspaceConfiguration> snapshot = List.copyOf(configurations);
        worker.execute(() -> {
            try {
                store.save(snapshot);
            } catch (RuntimeException failure) {
                workspace.reportFailure(failure.getMessage());
            }
        });
    }
}
