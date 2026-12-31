package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.Optional;

/** The way from any window to its help: "Hilfe" at the end of its menu, and the help key. */
public final class SchoolHelp {
    private static volatile SchoolDesk desk;

    private SchoolHelp() {
    }

    /** Called before the first window is built; without a school the menus offer no help. */
    static void install(SchoolDesk school) {
        desk = school;
    }

    /** The school of the running program. */
    static Optional<SchoolDesk> desk() {
        return Optional.ofNullable(desk);
    }

    /** Adds "Hilfe" at the end of a window's menu. */
    public static void addTo(List<MenuItem> menu, PanelKind kind) {
        if (desk == null) return;
        MenuItem help = new MenuItem("Hilfe");
        help.setOnAction(event -> desk.showHelp(kind));
        menu.add(help);
    }

    /** The window the user means when they ask for help: the one with the keyboard, else the one they worked in last. */
    static Optional<PanelKind> window(Scene scene, FxPerspectives perspectives, PerspectiveHost host) {
        for (PanelState panel : perspectives.active().state().panels()) {
            Optional<WorkspacePanel> shown = host.active().registry().existing(panel.panelId());
            if (shown.isPresent() && within(scene.getFocusOwner(), shown.get().node())) return Optional.of(panel.entry());
        }
        return AdvisorComposer.get().lastView().map(view -> perspectives.of(view.panelId()).state().panel(view.panelId()).map(PanelState::entry).orElse(view.kind()));
    }

    private static boolean within(Node node, Node whole) {
        for (Node at = node; at != null; at = at.getParent()) if (at == whole) return true;
        return false;
    }
}
