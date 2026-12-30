package demo.ui.fx.menu;

import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import demo.ui.fx.Theme;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.shortcut.FxShortcuts;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;

import java.util.ArrayList;
import java.util.List;

/** Main menu: the connection, the windows of the active perspective, appearance, settings and help. */
public final class FxHamburgerMenu {
    private FxHamburgerMenu() {
    }

    public static ContextMenu build(Scene scene, WindowMenu windows, ConnectionController connection, Runnable openSettings,
                                    FxShortcuts shortcuts) {
        MenuItem connect = new MenuItem("Mit comdirect verbinden");
        connect.setOnAction(event -> connection.connect());
        connect.disableProperty().bind(connection.stateProperty().isNotEqualTo(ConnectionController.State.DISCONNECTED));
        MenuItem disconnect = new MenuItem("Verbindung trennen");
        disconnect.setOnAction(event -> connection.disconnect());
        disconnect.disableProperty().bind(connection.stateProperty().isNotEqualTo(ConnectionController.State.CONNECTED)
                .and(connection.stateProperty().isNotEqualTo(ConnectionController.State.RECONNECTING)));
        Menu theme = new Menu("Darstellung");
        MenuItem settings = shortcuts.decorate(new MenuItem("Einstellungen …"), DeskShortcuts.SETTINGS);
        settings.setOnAction(event -> openSettings.run());
        settings.disableProperty().bind(connection.stateProperty().isEqualTo(ConnectionController.State.CONNECTING));
        MenuItem help = shortcuts.decorate(new MenuItem("Hilfe"), DeskShortcuts.HELP);
        help.setOnAction(event -> shortcuts.run(DeskShortcuts.HELP));
        MenuItem report = shortcuts.decorate(new MenuItem("Etwas stimmt nicht …"), DeskShortcuts.REPORT);
        report.setOnAction(event -> shortcuts.run(DeskShortcuts.REPORT));

        ContextMenu menu = new ContextMenu();
        Runnable fill = () -> {
            Menu open = new Menu("Fenster öffnen");
            open.getItems().setAll(windows.windows());
            theme.getItems().setAll(themes(scene));
            List<MenuItem> entries = new ArrayList<>(List.of(connect, disconnect, new SeparatorMenuItem(),
                    open, windows.arrangements(), windows.undo(), new SeparatorMenuItem(), theme, settings));
            if (shortcuts.handles(DeskShortcuts.REPORT)) entries.add(report);
            if (shortcuts.handles(DeskShortcuts.HELP)) entries.add(help);
            menu.getItems().setAll(entries);
        };
        fill.run();
        // What is open and what was closed last may be something else each time.
        menu.setOnShowing(event -> fill.run());
        return menu;
    }

    /** The settings can change it as well, so the mark is set anew each time. */
    private static List<MenuItem> themes(Scene scene) {
        ToggleGroup group = new ToggleGroup();
        List<MenuItem> items = new ArrayList<>();
        for (Theme candidate : Theme.values()) {
            RadioMenuItem item = new RadioMenuItem(candidate.label());
            item.setToggleGroup(group);
            item.setSelected(Theme.current() == candidate);
            item.setOnAction(event -> candidate.select(scene));
            items.add(item);
        }
        return items;
    }
}
