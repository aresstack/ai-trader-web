package demo.ui.fx.menu;

import com.aresstack.aitrader.application.workspace.PanelGroup;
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

import java.util.List;

/** Main menu: session, panels for the active perspective, appearance and settings. */
public final class FxHamburgerMenu {
    private FxHamburgerMenu() {
    }

    /** @param offered whether the program has a window of this kind to open */
    public static ContextMenu build(Scene scene, FxPerspectives perspectives, ConnectionController connection,
                                    Runnable openSettings, FxShortcuts shortcuts, java.util.function.Predicate<PanelKind> offered) {
        ContextMenu menu = new ContextMenu();
        MenuItem connect = new MenuItem("Mit comdirect verbinden");
        connect.setOnAction(event -> connection.connect());
        connect.disableProperty().bind(connection.stateProperty().isNotEqualTo(ConnectionController.State.DISCONNECTED));
        MenuItem disconnect = new MenuItem("Verbindung trennen");
        disconnect.setOnAction(event -> connection.disconnect());
        disconnect.disableProperty().bind(connection.stateProperty().isNotEqualTo(ConnectionController.State.CONNECTED)
                .and(connection.stateProperty().isNotEqualTo(ConnectionController.State.RECONNECTING)));
        // An instrument-bound view always opens as a new, independent window without a presupposed
        // instrument; the user picks one in it or drops one onto it. Other views focus the existing
        // one; "Weitere Ansicht" adds one where the kind allows it.
        Menu panels = new Menu("Panel öffnen");
        Menu more = new Menu("Weitere Ansicht öffnen");
        // One submenu per group; a view names its group in PanelKind, so none can be missing here.
        for (PanelGroup group : PanelGroup.values()) {
            List<PanelKind> kinds = group.kinds().stream().filter(offered).toList();
            if (kinds.isEmpty()) continue;
            Menu submenu = new Menu(group.label());
            for (PanelKind kind : kinds) {
                MenuItem item = new MenuItem(kind.label());
                item.setOnAction(event -> perspectives.execute(kind.instrumentBound()
                        ? WorkspaceCommand.OpenPanel.fresh(kind) : WorkspaceCommand.OpenPanel.of(kind)));
                if (shortcuts != null) shortcuts.decorate(item, kind == PanelKind.CHART ? DeskShortcuts.CHART_NEW : DeskShortcuts.view(kind));
                submenu.getItems().add(item);
                if (kind.multiInstance() && !kind.instrumentBound()) {
                    MenuItem extra = new MenuItem(kind.label());
                    extra.setOnAction(event -> perspectives.execute(new WorkspaceCommand.OpenPanel(kind,
                            WorkspaceState.DEFAULT_GROUP, null, false)));
                    more.getItems().add(extra);
                }
            }
            panels.getItems().add(submenu);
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
