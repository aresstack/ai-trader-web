package demo.ui.fx.menu;

import demo.ui.fx.ViewId;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.window.WindowManager;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.stage.Stage;

public final class FxHamburgerMenu {
    private FxHamburgerMenu() {}

    public static ContextMenu build(Stage stage, WindowManager windows, ConnectionController connection, Runnable openSettings) {
        ContextMenu menu = new ContextMenu();
        MenuItem connect = new MenuItem("Mit comdirect verbinden");
        connect.setOnAction(event -> connection.connect());
        connect.disableProperty().bind(connection.stateProperty().isNotEqualTo(ConnectionController.State.DISCONNECTED));
        MenuItem disconnect = new MenuItem("Verbindung trennen");
        disconnect.setOnAction(event -> connection.disconnect());
        disconnect.disableProperty().bind(connection.stateProperty().isNotEqualTo(ConnectionController.State.CONNECTED));
        MenuItem settings = new MenuItem("Einstellungen …");
        settings.setOnAction(event -> openSettings.run());
        settings.disableProperty().bind(connection.stateProperty().isEqualTo(ConnectionController.State.CONNECTING));
        menu.getItems().addAll(connect, disconnect, settings, new SeparatorMenuItem());
        for (ViewId view : ViewId.values()) {
            MenuItem item = new MenuItem(view.getDisplayName());
            item.setOnAction(event -> windows.openOrFocus(view));
            menu.getItems().add(item);
        }
        return menu;
    }
}
