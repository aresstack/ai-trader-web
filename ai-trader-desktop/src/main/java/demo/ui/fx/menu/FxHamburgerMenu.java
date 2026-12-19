package demo.ui.fx.menu;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.Theme;
import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.shortcut.FxShortcuts;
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
                                    Runnable openSettings, FxShortcuts shortcuts) {
        ContextMenu menu = new ContextMenu();
        MenuItem connect = new MenuItem("Mit comdirect verbinden");
        connect.setOnAction(event -> connection.connect());
        connect.disableProperty().bind(connection.stateProperty().isNotEqualTo(ConnectionController.State.DISCONNECTED));
        MenuItem disconnect = new MenuItem("Verbindung trennen");
        disconnect.setOnAction(event -> connection.disconnect());
        disconnect.disableProperty().bind(connection.stateProperty().isNotEqualTo(ConnectionController.State.CONNECTED)
                .and(connection.stateProperty().isNotEqualTo(ConnectionController.State.RECONNECTING)));
        // Plain open focuses the existing view; "Weitere Ansicht" adds one where the kind allows it.
        Menu panels = new Menu("Panel öffnen");
        Menu more = new Menu("Weitere Ansicht öffnen");
        for (PanelKind kind : PanelKind.values()) {
            // The multi-timeframe analysis is a mode of the chart window now; stored panels of that kind still open.
            if (kind == PanelKind.ORDERS || kind == PanelKind.TIMEFRAMES) continue;
            MenuItem item = new MenuItem(kind.label());
            item.setOnAction(event -> perspectives.execute(WorkspaceCommand.OpenPanel.of(kind)));
            if (shortcuts != null) shortcuts.decorate(item, DeskShortcuts.view(kind));
            panels.getItems().add(item);
            if (kind.multiInstance()) {
                MenuItem extra = new MenuItem(kind.label());
                extra.setOnAction(event -> perspectives.execute(new WorkspaceCommand.OpenPanel(kind,
                        WorkspaceState.DEFAULT_GROUP, null, false)));
                if (shortcuts != null && kind == PanelKind.CHART) shortcuts.decorate(extra, DeskShortcuts.CHART_NEW);
                more.getItems().add(extra);
            }
        }
        panels.getItems().add(new SeparatorMenuItem());
        panels.getItems().add(more);
        // Snap layout of this perspective: the zones a dragged window shows while the second mouse button is held.
        Menu zones = new Menu("Fensterraster");
        zones.setOnShowing(event -> {
            zones.getItems().clear();
            ToggleGroup choice = new ToggleGroup();
            String perspectiveId = perspectives.activeId();
            demo.ui.fx.window.SnapSettings snap = demo.ui.fx.window.SnapSettings.get();
            for (com.aresstack.aitrader.application.workspace.SnapLayout layout : snap.layouts()) {
                RadioMenuItem item = new RadioMenuItem(layout.name());
                item.setToggleGroup(choice);
                item.setSelected(layout.id().equals(snap.layoutIdFor(perspectiveId)));
                item.setOnAction(ignored -> snap.setLayoutFor(perspectiveId, layout.id()));
                zones.getItems().add(item);
            }
            MenuItem hint = new MenuItem("Fenster am Titel ziehen und dabei die zweite Maustaste drücken");
            hint.setDisable(true);
            zones.getItems().addAll(new SeparatorMenuItem(), hint);
        });
        zones.getItems().add(new MenuItem("…"));
        panels.getItems().addAll(new SeparatorMenuItem(), zones);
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
        if (shortcuts != null) shortcuts.decorate(settings, DeskShortcuts.SETTINGS);
        settings.disableProperty().bind(connection.stateProperty().isEqualTo(ConnectionController.State.CONNECTING));
        menu.getItems().addAll(connect, disconnect, new SeparatorMenuItem(), panels, theme,
                new SeparatorMenuItem(), settings);
        return menu;
    }
}
