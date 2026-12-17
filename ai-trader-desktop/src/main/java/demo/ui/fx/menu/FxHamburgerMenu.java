package demo.ui.fx.menu;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.Theme;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;

/** Main menu: session, panels for the active perspective, appearance and settings. */
public final class FxHamburgerMenu {
    private FxHamburgerMenu() {
    }

    public static ContextMenu build(Scene scene, FxPerspectives perspectives, ConnectionController connection,
                                    Runnable openSettings) {
        ContextMenu menu = new ContextMenu();
        MenuItem connect = new MenuItem("Mit comdirect verbinden");
        connect.setOnAction(event -> connection.connect());
        connect.disableProperty().bind(connection.stateProperty().isNotEqualTo(ConnectionController.State.DISCONNECTED));
        MenuItem disconnect = new MenuItem("Verbindung trennen");
        disconnect.setOnAction(event -> connection.disconnect());
        disconnect.disableProperty().bind(connection.stateProperty().isNotEqualTo(ConnectionController.State.CONNECTED));
        Menu panels = new Menu("Panel öffnen");
        for (PanelKind kind : PanelKind.values()) {
            if (kind == PanelKind.ORDERS || kind == PanelKind.PERFORMANCE) continue;
            MenuItem item = new MenuItem(kind.label());
            item.setOnAction(event -> perspectives.execute(new WorkspaceCommand.OpenPanel(kind,
                    WorkspaceState.DEFAULT_GROUP, null, false)));
            panels.getItems().add(item);
        }
        Menu theme = new Menu("Darstellung");
        ToggleGroup group = new ToggleGroup();
        for (Theme candidate : Theme.values()) {
            RadioMenuItem item = new RadioMenuItem(candidate.label());
            item.setToggleGroup(group);
            item.setSelected(Theme.current() == candidate);
            item.setOnAction(event -> candidate.select(scene));
            theme.getItems().add(item);
        }
        MenuItem settings = new MenuItem("Einstellungen …");
        settings.setOnAction(event -> openSettings.run());
        settings.disableProperty().bind(connection.stateProperty().isEqualTo(ConnectionController.State.CONNECTING));
        menu.getItems().addAll(connect, disconnect, new SeparatorMenuItem(), panels, theme,
                new SeparatorMenuItem(), settings);
        return menu;
    }
}
