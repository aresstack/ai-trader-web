package demo.ui.fx.shell;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.panel.PanelFactory;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Lays out the panels of the workspace state as rows of split panes and routes selection
 * events to the panels of the affected group. Undocked panels live in their own stage.
 */
public final class PanelHost extends StackPane {
    private final FxWorkspace workspace;
    private final PanelFactory factory;
    private final Map<String, PanelFrame> frames = new LinkedHashMap<>();
    private final Map<String, Stage> stages = new LinkedHashMap<>();
    private final Label placeholder = new Label("Keine Panels geöffnet. Über ☰ oder das Workspace-Menü Panels hinzufügen.");
    private final Subscription events;
    private List<String> layoutSignature = List.of();

    public PanelHost(FxWorkspace workspace, PanelFactory factory) {
        this.workspace = workspace;
        this.factory = factory;
        getStyleClass().add("workspace-area");
        placeholder.getStyleClass().add("placeholder");
        placeholder.setWrapText(true);
        events = workspace.onEvent(this::onEvent);
        sync(workspace.state());
    }

    public int openPanelCount() {
        return frames.size();
    }

    public List<PanelFrame> frames() {
        return List.copyOf(frames.values());
    }

    private void onEvent(WorkspaceEvent event) {
        switch (event) {
            case WorkspaceEvent.PanelOpened opened -> sync(workspace.state());
            case WorkspaceEvent.PanelClosed closed -> sync(workspace.state());
            case WorkspaceEvent.WorkspaceSwitched switched -> sync(switched.state());
            case WorkspaceEvent.PanelDockingChanged changed -> {
                applyState(changed.panel());
                sync(workspace.state());
            }
            case WorkspaceEvent.PanelConfigured configured -> applyState(configured.panel());
            case WorkspaceEvent.InstrumentSelected selected ->
                    route(selected.group(), selected.selection(), selected.sourcePanelId());
            case WorkspaceEvent.ListingSelected selected ->
                    route(selected.group(), selected.selection(), selected.sourcePanelId());
            default -> { }
        }
    }

    private void applyState(PanelState state) {
        PanelFrame frame = frames.get(state.panelId());
        if (frame != null) frame.apply(state);
    }

    private void route(String group, Selection selection, String sourcePanelId) {
        for (PanelFrame frame : frames.values()) {
            if (group.equals(frame.state().group()) && !frame.panelId().equals(sourcePanelId)) {
                frame.panel().selectionChanged(selection);
            }
        }
    }

    /** Create missing frames, drop closed ones and rebuild the grid when the arrangement changed. */
    private void sync(WorkspaceState state) {
        List<String> ids = state.panels().stream().map(PanelState::panelId).toList();
        for (String id : new ArrayList<>(frames.keySet())) {
            if (!ids.contains(id)) dispose(id);
        }
        for (PanelState panel : state.panels()) {
            if (!frames.containsKey(panel.panelId())) create(panel);
            else frames.get(panel.panelId()).apply(panel);
        }
        List<String> signature = state.panels().stream()
                .map(panel -> panel.panelId() + ":" + panel.row() + ":" + panel.column() + ":" + panel.undocked()).toList();
        if (!signature.equals(layoutSignature)) {
            layoutSignature = signature;
            rebuild(state);
        }
    }

    private void create(PanelState panel) {
        WorkspacePanel content = factory.create(panel, workspace);
        PanelFrame frame = new PanelFrame(panel, content, workspace);
        frames.put(panel.panelId(), frame);
        panel.groupIfLinked().flatMap(workspace::selection).ifPresent(content::selectionChanged);
    }

    private void dispose(String id) {
        PanelFrame frame = frames.remove(id);
        Stage stage = stages.remove(id);
        if (stage != null) stage.close();
        if (frame != null) frame.panel().close();
    }

    private void rebuild(WorkspaceState state) {
        Map<Integer, List<PanelFrame>> rows = new TreeMap<>();
        for (PanelState panel : state.panels()) {
            PanelFrame frame = frames.get(panel.panelId());
            if (panel.undocked()) {
                showUndocked(frame);
                continue;
            }
            redock(frame);
            rows.computeIfAbsent(panel.row(), key -> new ArrayList<>()).add(frame);
        }
        getChildren().clear();
        if (rows.isEmpty()) {
            getChildren().add(placeholder);
            return;
        }
        SplitPane vertical = new SplitPane();
        vertical.setOrientation(Orientation.VERTICAL);
        for (List<PanelFrame> row : rows.values()) {
            row.sort(Comparator.comparingInt(frame -> frame.state().column()));
            if (row.size() == 1) {
                vertical.getItems().add(row.get(0));
            } else {
                SplitPane horizontal = new SplitPane();
                horizontal.getItems().addAll(row);
                vertical.getItems().add(horizontal);
            }
        }
        // Give the first row (usually the chart) the larger share.
        if (vertical.getItems().size() > 1) vertical.setDividerPositions(0.62);
        getChildren().add(vertical);
    }

    private void showUndocked(PanelFrame frame) {
        if (stages.containsKey(frame.panelId())) return;
        Stage stage = new Stage();
        stage.setTitle(frame.panel().title().getValue());
        frame.panel().title().addListener((observable, oldValue, value) -> stage.setTitle(value));
        Scene scene = new Scene(frame, 800, 520);
        if (getScene() != null) scene.getStylesheets().addAll(getScene().getStylesheets());
        stage.setScene(scene);
        stage.setOnCloseRequest(event -> workspace.execute(new WorkspaceCommand.UndockPanel(frame.panelId(), false)));
        stages.put(frame.panelId(), stage);
        stage.show();
    }

    private void redock(PanelFrame frame) {
        Stage stage = stages.remove(frame.panelId());
        if (stage != null) {
            stage.setOnCloseRequest(null);
            stage.getScene().setRoot(new StackPane());
            stage.close();
        }
    }

    public void closeAll() {
        events.close();
        for (String id : new ArrayList<>(frames.keySet())) dispose(id);
        getChildren().clear();
    }

    /** Node of a hosted panel, for tests and smoke checks. */
    public Node panelNode(String panelId) {
        PanelFrame frame = frames.get(panelId);
        return frame == null ? null : frame.panel().node();
    }
}
