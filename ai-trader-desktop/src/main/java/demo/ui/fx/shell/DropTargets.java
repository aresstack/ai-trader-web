package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WindowPlace;
import com.aresstack.aitrader.application.workspace.WindowPlaces;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.MoveTab;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.MoveTool;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.TakeOutTab;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.toolwindow.ToolPlacement;
import demo.ui.fx.toolwindow.ToolWindowLayout;
import demo.ui.fx.ui.PanelHeader;
import demo.ui.fx.ui.TabStrip;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.window.DockWidget;
import demo.ui.fx.window.ScreenPlaces;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Where something the user holds can be let go, for the windows of one perspective.
 *
 * <ul>
 * <li>A tab: along its row, in another window that takes it (on its title bar or at a place in its row), beside a window or
 *     where the middle is free, at a side, and outside of the program. Over its own window it is enough to have pulled it
 *     out of the row.</li>
 * <li>A whole window by its title bar: at a side, and in another window when it has a single tab.</li>
 * </ul>
 *
 * <p>The place under the pointer is marked, and as long as the user holds something every window that takes it shows so. What
 * counts is always the window that lies in front there. Letting go sends one command. Points are those of the screen, because
 * windows beside the main window take part. The gestures themselves belong to {@link TabDrag} and {@link DockWidget}.
 */
final class DropTargets {
    private static final String TARGET = "drop-target", OFFER = "takes-tab";
    /** A tab that is moved along its row stays in it while the pointer is no further above or below it. */
    private static final double SHAKY = 12;

    private final FxWorkspace workspace;
    private final PanelRegistry registry;
    private final PanelHost middle;
    private final ToolWindowLayout sides;
    /** Undoes what shows that these windows take what the user holds; null while they hold nothing. */
    private List<Runnable> offers;
    private Drop shown;
    private Runnable unmark = () -> { };

    DropTargets(FxWorkspace workspace, PanelRegistry registry, PanelHost middle, ToolWindowLayout sides) {
        this.workspace = workspace;
        this.registry = registry;
        this.middle = middle;
        this.sides = sides;
    }

    /**
     * What the user holds.
     *
     * @param tab     null for a window without tabs or with several, which cannot be laid into another one
     * @param whole   nothing is left of the window without it
     * @param carried the window itself hangs at the pointer and lies over everything there
     */
    private record Held(PanelState window, String tab, boolean whole, boolean carried) {
        String id() {
            return window.panelId();
        }
    }

    /**
     * What happens when the user lets go here.
     *
     * @param command null where everything stays as it is
     * @param mark    shows the place; the answer takes that back
     */
    private record Drop(WorkspaceCommand command, Supplier<Runnable> mark) { }

    // ── A tab, and a window by its bar ──────────────────────────

    /** Shows where a tab would go that is let go at this point of the screen; empty where it would stay as it is. */
    Optional<WorkspaceCommand> hover(String panelId, String tab, double x, double y) {
        return hover(tab(panelId, tab), x, y);
    }

    /** Whether the tab goes anywhere from this point of the screen. */
    boolean drop(String panelId, String tab, double x, double y) {
        return drop(tab(panelId, tab), x, y);
    }

    /** For a window that is moved by its title bar. */
    DockWidget.DragDock carried(String panelId) {
        return new DockWidget.DragDock() {
            @Override public boolean hover(double screenX, double screenY) {
                return DropTargets.this.hover(window(panelId), screenX, screenY).isPresent();
            }

            @Override public boolean drop(double screenX, double screenY) {
                return DropTargets.this.drop(window(panelId), screenX, screenY);
            }

            @Override public void cancel() {
                clear();
            }
        };
    }

    /** The user holds nothing any more. */
    void clear() {
        show(null);
        if (offers != null) offers.forEach(Runnable::run);
        offers = null;
    }

    private Held tab(String panelId, String tab) {
        PanelState window = workspace.state().panel(panelId).orElse(null);
        return window == null || !window.tabNames().contains(tab) ? null : new Held(window, tab, window.tabNames().size() == 1, false);
    }

    private Held window(String panelId) {
        PanelState window = workspace.state().panel(panelId).orElse(null);
        return window == null ? null : new Held(window, window.tabNames().size() == 1 ? window.frontTab() : null, true, true);
    }

    private Optional<WorkspaceCommand> hover(Held held, double x, double y) {
        if (held == null) {
            clear();
            return Optional.empty();
        }
        if (offers == null) offers = offers(held);
        Drop drop = find(held, x, y);
        show(drop);
        return Optional.ofNullable(drop).map(Drop::command);
    }

    private boolean drop(Held held, double x, double y) {
        Drop drop = held == null ? null : find(held, x, y);
        clear();
        if (drop == null || drop.command() == null) return false;
        workspace.execute(drop.command());
        return true;
    }

    private void show(Drop drop) {
        if (drop == null ? shown == null : shown != null && Objects.equals(drop.command(), shown.command())) return;
        unmark.run();
        shown = drop;
        unmark = drop == null ? () -> { } : drop.mark().get();
    }

    private List<Runnable> offers(Held held) {
        return workspace.state().panels().stream().filter(window -> takes(window, held)).map(window -> bar(window.panelId())).filter(Objects::nonNull)
                .map(bar -> styled(bar, OFFER)).toList();
    }

    private static boolean takes(PanelState window, Held held) {
        return held.tab() != null && !window.panelId().equals(held.id()) && window.takes(held.window(), held.tab());
    }

    // ── What is there ───────────────────────────────────────────

    private Drop find(Held held, double x, double y) {
        Drop along = held.whole() ? null : along(held, x, y);
        if (along != null) return along;
        Window main = middle.getScene() == null ? null : middle.getScene().getWindow();
        // The window the user has just taken something out of lies in front, the others as they worked in them.
        List<PanelState> windows = new ArrayList<>(workspace.state().fromBackToFront().reversed());
        windows.remove(held.window());
        if (!held.carried()) windows.addFirst(held.window());
        for (PanelState window : windows) {
            Window stage = stage(window, main);
            if (covers(stage, x, y)) return stage == main ? inside(held, x, y) : over(held, window.panelId(), x, y);
        }
        if (covers(main, x, y)) return inside(held, x, y);
        return held.whole() || Window.getWindows().stream().anyMatch(each -> each instanceof Stage && covers(each, x, y)) ? null : outside(held, x, y);
    }

    private Window stage(PanelState window, Window main) {
        WorkspaceState state = workspace.state();
        if (!state.onScreen(window)) return null;
        if (!window.undocked() || !state.inCenter(window.panelId())) return main;
        return middle.frame(window.panelId()) instanceof DockWidget widget ? widget.window() : null;
    }

    private static boolean covers(Window window, double x, double y) {
        return window != null && window.isShowing() && !(window instanceof Stage stage && stage.isIconified())
                && x >= window.getX() && x < window.getX() + window.getWidth() && y >= window.getY() && y < window.getY() + window.getHeight();
    }

    /** In the main window. */
    private Drop inside(Held held, double x, double y) {
        String front = middle.windowAt(x, y, held.carried() ? held.id() : null);
        if (front != null) {
            Drop into = into(held, front, x, y);
            return into != null || held.whole() || front.equals(held.id()) && on(bar(front), x, y) ? into : beside(held, front, x, y);
        }
        String side = sides.windowAt(x, y).orElse(null);
        Drop into = side == null ? null : over(held, side, x, y);
        // A window that is moved about on the screens is laid into another one here, and nothing else.
        if (into != null || held.id().equals(side) || held.window().undocked() && held.whole()) return into;
        Point2D inScene = sides.localToScene(sides.screenToLocal(x, y));
        ToolPlacement slot = sides.placementAt(inScene.getX(), inScene.getY()).orElse(null);
        if (slot != null) return atSide(held, slot);
        return held.whole() || !on(middle, x, y) ? null : apart(held, new WindowPlace.Middle());
    }

    /** Along its own row. */
    private Drop along(Held held, double x, double y) {
        TabStrip row = row(held.id());
        Point2D at = row == null ? null : row.screenToLocal(x, y);
        if (at == null || at.getX() < 0 || at.getX() > row.getWidth() || at.getY() < -SHAKY || at.getY() > row.getHeight() + SHAKY) return null;
        int stands = row.order().indexOf(held.tab()), gap = row.gapAt(at.getX()), place = gap > stands ? gap - 1 : gap;
        boolean stays = gap == TabStrip.ANYWHERE || place == stands;
        return new Drop(stays ? null : new MoveTab(held.id(), held.tab(), held.id(), place), () -> marked(row, stays ? TabStrip.ANYWHERE : gap));
    }

    /** Over a window that gives no part of its own place: one at a side, or beside the program. */
    private Drop over(Held held, String panelId, double x, double y) {
        if (!panelId.equals(held.id())) return into(held, panelId, x, y);
        return held.whole() || on(bar(panelId), x, y) ? null : apart(held, middle.apart(panelId));
    }

    /** On the title bar of another window, or on its row of tabs; null elsewhere, and for a window that does not take it. */
    private Drop into(Held held, String panelId, double x, double y) {
        PanelHeader bar = bar(panelId);
        if (bar == null || !workspace.state().panel(panelId).map(window -> takes(window, held)).orElse(false)) return null;
        TabStrip row = row(panelId);
        boolean onRow = row != null && on(row, x, y);
        if (!onRow && !on(bar, x, y)) return null;
        int gap = onRow ? row.gapAt(row.screenToLocal(x, y).getX()) : TabStrip.ANYWHERE;
        return new Drop(new MoveTab(held.id(), held.tab(), panelId, gap), () -> {
            Runnable plain = styled(bar, TARGET), empty = row == null ? () -> { } : marked(row, gap);
            return () -> {
                plain.run();
                empty.run();
            };
        });
    }

    /** At the side of a window that is nearest. */
    private Drop beside(Held held, String panelId, double x, double y) {
        Region frame = middle.frame(panelId);
        Point2D at = frame.screenToLocal(x, y);
        double left = at.getX() / frame.getWidth(), top = at.getY() / frame.getHeight();
        double nearest = Math.min(Math.min(left, 1 - left), Math.min(top, 1 - top));
        WindowPlaces.Side side = nearest == left ? WindowPlaces.Side.LEFT : nearest == 1 - left ? WindowPlaces.Side.RIGHT
                : nearest == top ? WindowPlaces.Side.ABOVE : WindowPlaces.Side.BELOW;
        return apart(held, new WindowPlace.Beside(panelId, side));
    }

    /** In a window of its own; where that stands in the middle, its place is shown. */
    private Drop apart(Held held, WindowPlace place) {
        TakeOutTab command = new TakeOutTab(held.id(), held.tab(), place);
        return new Drop(command, () -> {
            middle.preview(workspace.placeOf(command).orElse(null));
            return () -> middle.preview(null);
        });
    }

    private Drop atSide(Held held, ToolPlacement slot) {
        if (held.whole() && workspace.state().placement(held.id()).equals(slot.name())) return null;
        WorkspaceCommand command = held.whole() ? new MoveTool(held.id(), slot.name(), Integer.MAX_VALUE)
                : new TakeOutTab(held.id(), held.tab(), new WindowPlace.Slot(slot.name(), Integer.MAX_VALUE));
        return new Drop(command, () -> {
            sides.highlight(slot);
            return () -> sides.highlight(null);
        });
    }

    /** Outside of the program: a window as large as the one it comes from, with its title bar at the pointer. */
    private Drop outside(Held held, double x, double y) {
        Bounds size = registry.existing(held.id()).orElseThrow().node().getLayoutBounds();
        return apart(held, new WindowPlace.Outside(ScreenPlaces.at(x, y, size.getWidth(), size.getHeight() + Ui.HEADER_HEIGHT)));
    }

    // ── The parts of a window ───────────────────────────────────

    /** The title bar of a window that is on screen, wherever that is; null for any other. */
    private PanelHeader bar(String panelId) {
        PanelHeader bar = middle.frame(panelId) instanceof DockWidget widget ? widget.bar() : sides.bar(panelId).orElse(null);
        return bar == null || bar.getScene() == null ? null : bar;
    }

    /** The tabs of a window; null for one with a single view, which has no row. */
    private TabStrip row(String panelId) {
        TabStrip row = registry.existing(panelId).map(WorkspacePanel::tabStrip).orElse(null);
        for (Node at = row; at != null; at = at.getParent()) if (!at.isVisible()) return null;
        return row == null || row.getScene() == null ? null : row;
    }

    private static boolean on(Node node, double x, double y) {
        Point2D at = node == null || node.getScene() == null ? null : node.screenToLocal(x, y);
        return at != null && node.getLayoutBounds().contains(at);
    }

    private static Runnable marked(TabStrip row, int gap) {
        row.mark(gap);
        return row::unmark;
    }

    private static Runnable styled(Node node, String style) {
        node.getStyleClass().add(style);
        return () -> node.getStyleClass().remove(style);
    }
}
