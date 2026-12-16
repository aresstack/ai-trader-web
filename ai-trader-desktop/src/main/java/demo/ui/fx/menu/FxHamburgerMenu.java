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

    public static ContextMenu build(Stage stage, WindowManager windows, ConnectionController connection) {
        ContextMenu menu = new ContextMenu();
        MenuItem connect = new MenuItem("Mit comdirect verbinden");
        connect.setOnAction(event -> connection.connect());
        connect.disableProperty().bind(connection.stateProperty().isNotEqualTo(ConnectionController.State.DISCONNECTED));
        MenuItem disconnect = new MenuItem("Verbindung trennen");
        disconnect.setOnAction(event -> connection.disconnect());
        disconnect.disableProperty().bind(connection.stateProperty().isNotEqualTo(ConnectionController.State.CONNECTED));
        menu.getItems().addAll(connect, disconnect, new SeparatorMenuItem());
        for (ViewId view : ViewId.values()) {
            MenuItem item = new MenuItem(view.getDisplayName());
            item.setOnAction(event -> windows.openOrFocus(view));
            menu.getItems().add(item);
        }
        return menu;
    }
}
