package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.List;

/**
 * Frame around a {@link WorkspacePanel}: title, header controls, options, refresh, undock, close.
 *
 * <p>Replaces the free-floating DockWidget; layout is owned by {@link PanelHost}.
 */
public final class PanelFrame extends BorderPane {
    private final WorkspacePanel panel;
    private final FxWorkspace workspace;
    private final Label title = new Label();
    private final Button undock = iconButton(demo.ui.fx.toolwindow.Icons.UNDOCK, "Abdocken");
    private PanelState state;

    PanelFrame(PanelState state, WorkspacePanel panel, FxWorkspace workspace) {
        this.state = state;
        this.panel = panel;
        this.workspace = workspace;
        getStyleClass().add("panel-frame");
        title.getStyleClass().add("title");
        title.textProperty().bind(panel.title());
        HBox controls = new HBox(4);
        controls.getStyleClass().add("header-controls");
        controls.setAlignment(Pos.CENTER_LEFT);
        controls.getChildren().addAll(panel.headerControls());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button options = iconButton(demo.ui.fx.toolwindow.Icons.MORE, "Optionen");
        options.setOnAction(event -> optionsMenu().show(options, javafx.geometry.Side.BOTTOM, 0, 0));
        Button refresh = iconButton(demo.ui.fx.toolwindow.Icons.REFRESH, "Aktualisieren");
        refresh.setOnAction(event -> panel.refresh());
        undock.setOnAction(event -> workspace.execute(new WorkspaceCommand.UndockPanel(state.panelId(), !this.state.undocked())));
        Button close = iconButton(demo.ui.fx.toolwindow.Icons.CLOSE, "Schließen");
        close.setOnAction(event -> workspace.execute(new WorkspaceCommand.ClosePanel(state.panelId())));
        HBox header = new HBox(6, title, controls, spacer, options, refresh, undock, close);
        header.getStyleClass().add("panel-header");
        header.setAlignment(Pos.CENTER_LEFT);
        setTop(header);
        setCenter(panel.node());
        setMinSize(160, 120);
        apply(state);
    }

    String panelId() {
        return state.panelId();
    }

    WorkspacePanel panel() {
        return panel;
    }

    PanelState state() {
        return state;
    }

    void apply(PanelState updated) {
        state = updated;
        undock.setGraphic(demo.ui.fx.toolwindow.Icons.of(updated.undocked() ? demo.ui.fx.toolwindow.Icons.DOCK : demo.ui.fx.toolwindow.Icons.UNDOCK, 13));
        undock.setTooltip(new Tooltip(updated.undocked() ? "Andocken" : "Abdocken"));
        panel.apply(updated);
    }

    private ContextMenu optionsMenu() {
        ContextMenu menu = new ContextMenu();
        List<MenuItem> own = panel.options();
        if (!own.isEmpty()) {
            menu.getItems().addAll(own);
            menu.getItems().add(new SeparatorMenuItem());
        }
        menu.getItems().add(groupMenu());
        return menu;
    }

    /** Let the user link the panel to group A, B, C or detach it. */
    private Menu groupMenu() {
        Menu groups = new Menu("Verknüpfung");
        ToggleGroup toggle = new ToggleGroup();
        for (String group : List.of(WorkspaceState.DEFAULT_GROUP, "B", "C")) {
            RadioMenuItem item = new RadioMenuItem("Gruppe " + group);
            item.setToggleGroup(toggle);
            item.setSelected(group.equals(state.group()));
            item.setOnAction(event -> relink(group));
            groups.getItems().add(item);
        }
        RadioMenuItem none = new RadioMenuItem("Unverknüpft");
        none.setToggleGroup(toggle);
        none.setSelected(!state.linked());
        none.setOnAction(event -> relink(null));
        groups.getItems().add(none);
        return groups;
    }

    private void relink(String group) {
        // Re-open as a panel of the chosen group; settings travel along.
        workspace.execute(new WorkspaceCommand.ClosePanel(state.panelId()))
                .thenRun(() -> workspace.execute(new WorkspaceCommand.OpenPanel(state.kind(), group, state.settings(), false)));
    }

    private static Button iconButton(String icon, String tooltip) {
        Button button = new Button();
        button.setGraphic(demo.ui.fx.toolwindow.Icons.of(icon, 13));
        button.getStyleClass().add("icon-button");
        button.setTooltip(new Tooltip(tooltip));
        button.setFocusTraversable(false);
        return button;
    }
}
