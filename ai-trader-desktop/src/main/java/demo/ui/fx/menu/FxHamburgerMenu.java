package demo.ui.fx.menu;

import com.aresstack.aitrader.application.workspace.ExplorerMode;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import demo.ui.fx.Theme;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.FxWorkspace;
import demo.ui.fx.workspace.WorkspaceLibrary;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToggleGroup;

import java.util.function.Supplier;

/** Main menu: session, workspaces, panels, explorer modes, sidebars, theme and settings. */
public final class FxHamburgerMenu {
    private FxHamburgerMenu() {
    }

    public static ContextMenu build(Scene scene, FxWorkspace workspace, WorkspaceLibrary library,
                                    Supplier<WorkspaceConfiguration> capture, ConnectionController connection,
                                    Runnable openSettings) {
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
        menu.getItems().addAll(connect, disconnect, settings, new SeparatorMenuItem(),
                workspaces(workspace, library, capture), panels(workspace), explorer(workspace),
                sidebars(workspace), theme(scene));
        return menu;
    }

    private static Menu workspaces(FxWorkspace workspace, WorkspaceLibrary library, Supplier<WorkspaceConfiguration> capture) {
        Menu menu = new Menu("Workspace");
        Runnable rebuild = () -> {
            menu.getItems().clear();
            for (WorkspaceConfiguration configuration : library.configurations()) {
                MenuItem item = new MenuItem(configuration.name());
                item.setOnAction(event -> library.switchTo(configuration.id()));
                menu.getItems().add(item);
            }
            MenuItem save = new MenuItem("Speichern");
            save.setOnAction(event -> library.saveCurrent(capture));
            MenuItem saveAs = new MenuItem("Speichern unter …");
            saveAs.setOnAction(event -> {
                TextInputDialog dialog = new TextInputDialog(workspace.state().name());
                dialog.setTitle("Workspace speichern");
                dialog.setHeaderText("Name des Workspace");
                dialog.showAndWait().map(String::trim).filter(name -> !name.isEmpty())
                        .ifPresent(name -> library.saveAs(name, capture));
            });
            menu.getItems().addAll(new SeparatorMenuItem(), save, saveAs);
        };
        rebuild.run();
        library.configurations().addListener((javafx.collections.ListChangeListener<WorkspaceConfiguration>) change -> rebuild.run());
        return menu;
    }

    private static Menu panels(FxWorkspace workspace) {
        Menu menu = new Menu("Panel öffnen");
        for (PanelKind kind : PanelKind.values()) {
            MenuItem item = new MenuItem(kind.label());
            item.setOnAction(event -> workspace.execute(new WorkspaceCommand.OpenPanel(kind,
                    com.aresstack.aitrader.application.workspace.WorkspaceState.DEFAULT_GROUP, null, false)));
            menu.getItems().add(item);
        }
        return menu;
    }

    private static Menu explorer(FxWorkspace workspace) {
        Menu menu = new Menu("Explorer");
        ToggleGroup group = new ToggleGroup();
        for (ExplorerMode mode : ExplorerMode.values()) {
            RadioMenuItem item = new RadioMenuItem(mode.label());
            item.setToggleGroup(group);
            item.setDisable(!mode.available());
            item.setSelected(workspace.state().explorerMode() == mode);
            item.setOnAction(event -> workspace.execute(new WorkspaceCommand.SetExplorerMode(mode)));
            menu.getItems().add(item);
        }
        workspace.stateProperty().addListener((observable, oldValue, state) -> {
            for (int i = 0; i < ExplorerMode.values().length; i++) {
                ((RadioMenuItem) menu.getItems().get(i)).setSelected(ExplorerMode.values()[i] == state.explorerMode());
            }
        });
        return menu;
    }

    private static Menu sidebars(FxWorkspace workspace) {
        Menu menu = new Menu("Leisten");
        MenuItem explorer = new MenuItem("Market Explorer ein/aus\tStrg+B");
        explorer.setOnAction(event -> workspace.execute(new WorkspaceCommand.ShowExplorer(!workspace.state().explorerVisible())));
        MenuItem assistant = new MenuItem("KI-Assistent ein/aus\tStrg+J");
        assistant.setOnAction(event -> workspace.execute(new WorkspaceCommand.ShowAssistant(!workspace.state().assistantVisible())));
        MenuItem order = new MenuItem("Orderticket ein/aus\tStrg+O");
        order.setOnAction(event -> workspace.execute(new WorkspaceCommand.ShowOrderPanel(!workspace.state().orderPanelVisible())));
        menu.getItems().addAll(explorer, assistant, order);
        return menu;
    }

    private static Menu theme(Scene scene) {
        Menu menu = new Menu("Darstellung");
        ToggleGroup group = new ToggleGroup();
        for (Theme theme : Theme.values()) {
            RadioMenuItem item = new RadioMenuItem(theme.label());
            item.setToggleGroup(group);
            item.setSelected(Theme.current() == theme);
            item.setOnAction(event -> theme.select(scene));
            menu.getItems().add(item);
        }
        return menu;
    }
}
