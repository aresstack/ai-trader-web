package demo.ui.fx.shell;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.assistant.AssistantPane;
import demo.ui.fx.explorer.MarketExplorer;
import demo.ui.fx.panel.OrderPanel;
import demo.ui.fx.panel.PanelFactory;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;

/**
 * Explorer | panel grid | assistant and order ticket. Sidebar visibility follows the workspace
 * state; widths are kept locally and captured into the configuration on save.
 */
public final class WorkspaceShell extends BorderPane {
    private final FxWorkspace workspace;
    private final SplitPane split = new SplitPane();
    private final SidebarPane explorerPane;
    private final SidebarPane rightPane;
    private final MarketExplorer explorer;
    private final PanelHost panels;
    private final AssistantPane assistant;
    private final OrderPanel order;
    private final VBox rightContent = new VBox();
    private final Subscription events;
    private double explorerWidth = 280;
    private double rightWidth = 380;

    public WorkspaceShell(FxWorkspace workspace, MarketExplorer explorer, PanelFactory factory,
                          AssistantPane assistant, OrderPanel order) {
        this.workspace = workspace;
        this.explorer = explorer;
        this.assistant = assistant;
        this.order = order;
        this.panels = new PanelHost(workspace, factory);
        explorerPane = new SidebarPane("Market Explorer", false,
                () -> workspace.execute(new WorkspaceCommand.ShowExplorer(false)));
        explorerPane.setRail(explorer.rail());
        explorerPane.setContent(explorer.content());
        explorerPane.setPrefWidth(explorerWidth);
        rightPane = new SidebarPane("Assistent & Order", true, this::hideRight);
        rightPane.setContent(rightContent);
        rightPane.setPrefWidth(rightWidth);
        VBox.setVgrow(assistant, javafx.scene.layout.Priority.SOMETIMES);
        VBox.setVgrow(order.node(), javafx.scene.layout.Priority.ALWAYS);
        assistant.setPrefHeight(260);
        assistant.setMinHeight(160);
        split.getItems().addAll(explorerPane, panels, rightPane);
        SplitPane.setResizableWithParent(explorerPane, false);
        SplitPane.setResizableWithParent(rightPane, false);
        setCenter(split);
        events = workspace.onEvent(this::onEvent);
        applySidebars(workspace.state());
    }

    public PanelHost panels() {
        return panels;
    }

    public MarketExplorer explorer() {
        return explorer;
    }

    private void onEvent(WorkspaceEvent event) {
        switch (event) {
            case WorkspaceEvent.SidebarsChanged ignored -> applySidebars(workspace.state());
            case WorkspaceEvent.WorkspaceSwitched switched -> applySidebars(switched.state());
            default -> { }
        }
    }

    private void hideRight() {
        workspace.execute(new WorkspaceCommand.ShowAssistant(false));
        workspace.execute(new WorkspaceCommand.ShowOrderPanel(false));
    }

    /** Show or hide the side columns and keep the divider positions sensible. */
    private void applySidebars(WorkspaceState state) {
        rememberWidths();
        rightContent.getChildren().clear();
        if (state.assistantVisible()) rightContent.getChildren().add(assistant);
        if (state.orderPanelVisible()) rightContent.getChildren().add(order.node());
        boolean right = state.assistantVisible() || state.orderPanelVisible();
        rightPane.setHeading(state.assistantVisible() && state.orderPanelVisible() ? "Assistent & Order"
                : state.orderPanelVisible() ? "Order" : "KI-Assistent");
        split.getItems().clear();
        if (state.explorerVisible()) split.getItems().add(explorerPane);
        split.getItems().add(panels);
        if (right) split.getItems().add(rightPane);
        explorerPane.shownProperty().set(state.explorerVisible());
        rightPane.shownProperty().set(right);
        layoutDividers(state.explorerVisible(), right);
    }

    private void layoutDividers(boolean explorerShown, boolean rightShown) {
        javafx.application.Platform.runLater(() -> {
            double total = Math.max(1, split.getWidth());
            int index = 0;
            if (explorerShown) split.setDividerPosition(index++, explorerWidth / total);
            if (rightShown) split.setDividerPosition(index, 1 - rightWidth / total);
        });
    }

    private void rememberWidths() {
        if (explorerPane.isVisible() && explorerPane.getWidth() > 0) explorerWidth = explorerPane.getWidth();
        if (rightPane.isVisible() && rightPane.getWidth() > 0) rightWidth = rightPane.getWidth();
    }

    public void applyWidths(WorkspaceConfiguration configuration) {
        explorerWidth = configuration.explorerWidth() > 0 ? configuration.explorerWidth() : explorerWidth;
        rightWidth = configuration.assistantWidth() > 0 ? configuration.assistantWidth() : rightWidth;
        layoutDividers(workspace.state().explorerVisible(),
                workspace.state().assistantVisible() || workspace.state().orderPanelVisible());
    }

    /** Capture the current layout for persistence. */
    public WorkspaceConfiguration capture() {
        rememberWidths();
        return WorkspaceConfiguration.capture(workspace.state(), explorerWidth, rightWidth, rightWidth);
    }

    public void closeAll() {
        events.close();
        panels.closeAll();
        explorer.close();
        order.close();
        assistant.close();
    }
}
