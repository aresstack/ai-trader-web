package demo.ui.fx.shell;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.ToolArrangement;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import demo.ui.fx.panel.PanelFactory;
import demo.ui.fx.toolwindow.ToolLayoutState;
import demo.ui.fx.toolwindow.ToolWindowLayout;
import demo.ui.fx.toolwindow.ToolWindowModel;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.layout.StackPane;

/**
 * One perspective on screen: tool-window frame around the panel grid. The tool model mirrors
 * the workspace's arrangement; user changes go back as commands so assistants see the same state.
 */
public final class PerspectiveView extends StackPane implements AutoCloseable {
    private final FxWorkspace workspace;
    private final ToolWindowModel model = new ToolWindowModel();
    private final ToolCatalog catalog = new ToolCatalog();
    private final ToolWindowLayout layout;
    private final PanelHost panels;
    private final Subscription events;
    private final Runnable modelListener;
    private boolean applying;

    public PerspectiveView(DesktopContext context, FxWorkspace workspace) {
        this.workspace = workspace;
        catalog.register(model, context, workspace);
        applyArrangement(workspace.state().tools());
        panels = new PanelHost(workspace, new PanelFactory(context));
        layout = new ToolWindowLayout(model, panels);
        getChildren().add(layout);
        events = workspace.onEvent(this::onEvent);
        modelListener = model.onChange(ignored -> publish());
    }

    public PanelHost panels() {
        return panels;
    }

    public ToolWindowModel tools() {
        return model;
    }

    private void onEvent(WorkspaceEvent event) {
        switch (event) {
            case WorkspaceEvent.ToolsChanged changed -> applyArrangement(changed.tools());
            case WorkspaceEvent.LayoutReplaced replaced -> applyArrangement(replaced.state().tools());
            default -> { }
        }
    }

    private void applyArrangement(ToolArrangement arrangement) {
        ToolLayoutState target = ToolArrangementBridge.toLayout(arrangement);
        if (target.equals(model.capture())) return;
        applying = true;
        try {
            model.apply(target);
        } finally {
            applying = false;
        }
    }

    /** Report drag-and-drop, toggles and divider moves as one arrangement command. */
    private void publish() {
        if (applying) return;
        ToolArrangement arrangement = ToolArrangementBridge.toArrangement(model.capture());
        if (!arrangement.equals(workspace.state().tools())) {
            workspace.execute(new WorkspaceCommand.ArrangeTools(arrangement));
        }
    }

    @Override public void close() {
        events.close();
        modelListener.run();
        panels.closeAll();
        catalog.close();
    }
}
