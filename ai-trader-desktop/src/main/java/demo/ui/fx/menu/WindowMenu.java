package demo.ui.fx.menu;

import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.workspace.PanelAbout;
import com.aresstack.aitrader.application.workspace.PanelGroup;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.SnapLayout;
import com.aresstack.aitrader.application.workspace.UndoHistory;
import com.aresstack.aitrader.application.workspace.WindowPlaces.Arrangement;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.shell.PanelHost;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.shortcut.FxShortcuts;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.window.DockWidget;
import demo.ui.fx.window.SnapSettings;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.event.EventTarget;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.ContextMenuEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * What one does with the windows of a perspective: open one, put them in order, take back the last closing.
 * The main menu and a right click where no window stands show the same entries, made anew each time from
 * what is open.
 */
public final class WindowMenu {
    /** Longer descriptions of the last step would make the whole menu wide. */
    private static final int LONGEST_STEP = 46;

    private final FxPerspectives perspectives;
    private final FxShortcuts shortcuts;
    private final Predicate<PanelKind> offered;
    private ContextMenu shown;

    /** @param offered whether the program has a window of this kind to open */
    public WindowMenu(FxPerspectives perspectives, FxShortcuts shortcuts, Predicate<PanelKind> offered) {
        this.perspectives = perspectives;
        this.shortcuts = shortcuts;
        this.offered = offered;
    }

    /** The windows one can open, in one submenu per group; a window names its group in {@link PanelKind}. */
    public List<MenuItem> windows() {
        List<MenuItem> groups = new ArrayList<>();
        for (PanelGroup group : PanelGroup.values()) {
            Menu menu = new Menu(group.label());
            for (PanelKind kind : group.kinds()) if (offered.test(kind)) menu.getItems().addAll(window(kind));
            if (!menu.getItems().isEmpty()) groups.add(menu);
        }
        return groups;
    }

    /**
     * The window that is open comes to the front, without one it opens; where a second one makes sense, it is offered
     * once the first is open. A chart is always a new one.
     */
    private List<MenuItem> window(PanelKind kind) {
        MenuItem open = entry(kind.label(), WorkspaceCommand.OpenPanel.named(kind), kind == PanelKind.CHART ? DeskShortcuts.CHART_NEW : DeskShortcuts.view(kind));
        MenuTips.tip(open, PanelAbout.of(kind).sentence());
        // A window with a security of its own is none of those that come to the front, so the entry itself opens another one then.
        boolean there = perspectives.active().state().panels().stream().filter(panel -> panel.kind() == kind)
                .anyMatch(panel -> !kind.instrumentBound() || WorkspaceState.FOCUS_GROUP.equals(panel.group()));
        if (!there || kind == PanelKind.CHART || !kind.multiInstance()) return List.of(open);
        MenuItem another = entry(kind.label() + ", weiteres Fenster", kind.instrumentBound() ? WorkspaceCommand.OpenPanel.fresh(kind)
                : new WorkspaceCommand.OpenPanel(kind, WorkspaceState.DEFAULT_GROUP, null, false), null);
        return List.of(open, MenuTips.tip(another, "Öffnet ein zweites Fenster dieser Art neben dem, das schon offen ist."));
    }

    /** The orders in which all windows of the middle can stand, and the way back to the one the perspective came with. */
    public Menu arrangements() {
        Menu menu = new Menu("Fenster anordnen");
        WorkspaceState state = perspectives.active().state();
        boolean none = state.panels().stream().noneMatch(panel -> state.inCenter(panel.panelId()) && !panel.minimized());
        for (Arrangement arrangement : Arrangement.values()) {
            MenuItem item = entry(arrangement.label(), new WorkspaceCommand.ArrangeWindows(arrangement), DeskShortcuts.arrange(arrangement));
            item.setDisable(none);
            if (none) MenuTips.tip(item, "In der Mitte steht gerade kein Fenster.");
            menu.getItems().add(item);
        }
        MenuItem reset = reset(perspectives, perspectives.activeId());
        shortcuts.decorate(reset, DeskShortcuts.WINDOWS_RESET);
        menu.getItems().addAll(new SeparatorMenuItem(), reset, new SeparatorMenuItem(), zones());
        return menu;
    }

    /** Back to the arrangement a perspective came with; also for the menu of its tab. */
    public static MenuItem reset(FxPerspectives perspectives, String perspectiveId) {
        MenuItem item = new MenuItem("Anordnung zurücksetzen");
        boolean own = PerspectiveTemplates.origin(perspectiveId).isEmpty();
        item.setDisable(own);
        item.setOnAction(event -> perspectives.execute(new WorkspaceCommand.ResetPerspective(perspectiveId)));
        return MenuTips.tip(item, own ? "Diese Perspektive hast du selbst angelegt. Es gibt keine mitgelieferte Anordnung, zu der sie zurückkehren könnte."
                : "Stellt die Fenster wieder so hin, wie die Perspektive mitgeliefert wurde.");
    }

    /** The zones a dragged window shows while the second mouse button is held, for this perspective. */
    private Menu zones() {
        Menu menu = new Menu("Raster beim Ziehen");
        ToggleGroup choice = new ToggleGroup();
        String perspectiveId = perspectives.activeId();
        SnapSettings snap = SnapSettings.get();
        for (SnapLayout layout : snap.layouts()) {
            RadioMenuItem item = new RadioMenuItem(layout.name());
            item.setToggleGroup(choice);
            item.setSelected(layout.id().equals(snap.layoutIdFor(perspectiveId)));
            item.setOnAction(event -> snap.setLayoutFor(perspectiveId, layout.id()));
            menu.getItems().add(MenuTips.tip(item, "Zieh ein Fenster an seinem Titel und drück dabei die zweite Maustaste: "
                    + "Dann erscheint dieses Raster, und das Fenster rastet darin ein."));
        }
        return menu;
    }

    /** Takes back the last closing or deleting and says which one it is. */
    public MenuItem undo() {
        String what = perspectives.history().newest().map(UndoHistory.Step::what).orElse("");
        MenuItem item = entry(what.isEmpty() ? "Rückgängig" : "Rückgängig: "
                + (what.length() > LONGEST_STEP ? what.substring(0, LONGEST_STEP - 1).strip() + "…" : what), new WorkspaceCommand.Undo(), DeskShortcuts.UNDO);
        item.setMnemonicParsing(false);
        item.setDisable(what.isEmpty());
        return what.isEmpty() ? MenuTips.tip(item, "Es wurde noch nichts geschlossen oder gelöscht.") : item;
    }

    private MenuItem entry(String label, WorkspaceCommand command, String actionId) {
        MenuItem item = new MenuItem(label);
        item.setOnAction(event -> perspectives.execute(command));
        return actionId == null ? item : shortcuts.decorate(item, actionId);
    }

    /** Opens the entries at the mouse on a right click where no window stands. */
    public WindowMenu onFreeArea(PerspectiveHost host) {
        host.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, event -> {
            if (!free(event.getTarget())) return;
            if (shown != null) shown.hide();
            shown = new ContextMenu();
            shown.getItems().addAll(windows());
            shown.getItems().addAll(new SeparatorMenuItem(), arrangements(), undo());
            shown.show(host, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        return this;
    }

    private static boolean free(EventTarget target) {
        for (Node at = target instanceof Node node ? node : null; at != null; at = at.getParent()) {
            if (at instanceof DockWidget) return false;
            if (at instanceof PanelHost) return true;
        }
        return false;
    }
}
