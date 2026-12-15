package demo.ui.fx.menu;

import demo.ui.fx.ViewId;
import demo.ui.fx.window.WindowManager;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.stage.Stage;

public final class FxHamburgerMenu {
    private FxHamburgerMenu() {}

    public static ContextMenu build(Stage stage, WindowManager windows) {
        ContextMenu menu = new ContextMenu();
        for (ViewId view : ViewId.values()) {
            MenuItem item = new MenuItem(view.getDisplayName());
            item.setOnAction(event -> windows.openOrFocus(view));
            menu.getItems().add(item);
        }
        return menu;
    }
}
