package demo.ui.fx.shell;

import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.MoveTab;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.TakeOutTab;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.shortcut.FxShortcuts;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * What {@link TabDrag} does with the mouse, for the menu of a tab, the menu of its window and the keys: into a window of its
 * own, into another one that takes it, and along the row.
 */
public final class TabMenu {
    private final FxWorkspace workspace;
    private final PanelRegistry registry;
    private final PanelHost middle;
    private final Supplier<FxShortcuts> shortcuts;

    /** @param shortcuts the keys of the program; gives null as long as there are none */
    TabMenu(FxWorkspace workspace, PanelRegistry registry, PanelHost middle, Supplier<FxShortcuts> shortcuts) {
        this.workspace = workspace;
        this.registry = registry;
        this.middle = middle;
        this.shortcuts = shortcuts;
    }

    // ── Menus ───────────────────────────────────────────────────

    /** For a right click on a tab. */
    List<MenuItem> ofTab(String panelId, String tab) {
        PanelState window = workspace.state().panel(panelId).orElse(null);
        if (window == null || !window.tabNames().contains(tab)) return List.of();
        // The keys are about the tab in front.
        boolean front = tab.equals(window.frontTab());
        int at = window.tabNames().indexOf(tab), last = window.tabNames().size() - 1;
        List<MenuItem> items = new ArrayList<>();
        if (last > 0) items.add(entry("In eigenes Fenster verschieben", front ? DeskShortcuts.TAB_APART : "", () -> takeOut(window, tab)));
        items.addAll(back(window, tab, "In „%s“ verschieben"));
        if (at > 0) items.add(entry("Nach links verschieben", front ? DeskShortcuts.TAB_LEFT : "", () -> shift(window, tab, -1)));
        if (at < last) items.add(entry("Nach rechts verschieben", front ? DeskShortcuts.TAB_RIGHT : "", () -> shift(window, tab, 1)));
        return items;
    }

    /** For the menu of a window: about its tab in front, or about the window itself when it has no other. */
    List<MenuItem> ofWindow(String panelId) {
        PanelState window = workspace.state().panel(panelId).orElse(null);
        String tab = window == null ? null : window.frontTab();
        if (tab == null) return List.of();
        if (window.tabNames().size() == 1) return back(window, tab, "Als Reiter in „%s“ verschieben");
        String name = registry.existing(panelId).map(WorkspacePanel::tabStrip).map(row -> "„" + row.label(tab) + "“").orElse("Reiter");
        return List.of(entry(name + " in eigenes Fenster verschieben", DeskShortcuts.TAB_APART, () -> takeOut(window, tab)));
    }

    /** One entry for every window that takes the tab, the likeliest first. Two of the same name go by their whole titles. */
    private List<MenuItem> back(PanelState window, String tab, String text) {
        List<PanelState> homes = workspace.state().homes(window, tab);
        Map<String, PanelState> names = new LinkedHashMap<>();
        for (PanelState home : homes) {
            boolean alone = homes.stream().filter(other -> other.label().equals(home.label())).count() == 1;
            names.putIfAbsent(alone ? home.label() : registry.existing(home.panelId()).map(panel -> panel.title().getValue()).orElse(home.label()), home);
        }
        List<MenuItem> items = new ArrayList<>();
        names.forEach((name, home) -> items.add(entry(text.formatted(name), window.tabNames().size() == 1 && items.isEmpty() ? DeskShortcuts.TAB_APART : "",
                () -> workspace.execute(new MoveTab(window.panelId(), tab, home.panelId())))));
        return items;
    }

    private MenuItem entry(String text, String key, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> action.run());
        FxShortcuts keys = shortcuts.get();
        if (keys != null && !key.isEmpty()) item.setAccelerator(keys.shown(key));
        return item;
    }

    // ── Keys ────────────────────────────────────────────────────

    /**
     * For the window the user turned to last. One key goes both ways: the tab in front gets a window of its own, the only one
     * of a window goes back to the others.
     */
    public void apart() {
        workspace.state().turnedTo().ifPresent(this::apart);
    }

    /** The tab in front of the window the user turned to last goes one place to the left or to the right. */
    public void shift(int by) {
        workspace.state().turnedTo().ifPresent(window -> shift(window, window.frontTab(), by));
    }

    /** The same keys in a window beside the main window. */
    void pressed(String panelId, KeyEvent event) {
        FxShortcuts keys = shortcuts.get();
        PanelState window = workspace.state().panel(panelId).orElse(null);
        if (keys == null || window == null) return;
        if (keys.matches(DeskShortcuts.TAB_APART, event)) apart(window);
        else if (keys.matches(DeskShortcuts.TAB_LEFT, event)) shift(window, window.frontTab(), -1);
        else if (keys.matches(DeskShortcuts.TAB_RIGHT, event)) shift(window, window.frontTab(), 1);
        else return;
        event.consume();
    }

    private void apart(PanelState window) {
        String tab = window.frontTab();
        List<PanelState> homes = tab == null || window.tabNames().size() > 1 ? List.of() : workspace.state().homes(window, tab);
        if (!homes.isEmpty()) workspace.execute(new MoveTab(window.panelId(), tab, homes.getFirst().panelId()));
        // The workspace says why when there is nothing to take out.
        else takeOut(window, tab == null ? "" : tab);
    }

    // ── The moves ───────────────────────────────────────────────

    private void takeOut(PanelState window, String tab) {
        workspace.execute(out(window.panelId(), tab));
    }

    /** What gives a tab a window of its own where nobody chose a place for it. */
    public TakeOutTab out(String panelId, String tab) {
        return new TakeOutTab(panelId, tab, middle.apart(panelId));
    }

    private void shift(PanelState window, String tab, int by) {
        int place = window.tabNames().indexOf(tab) + by;
        if (tab != null && place >= 0 && place < window.tabNames().size()) workspace.execute(new MoveTab(window.panelId(), tab, window.panelId(), place));
    }
}
