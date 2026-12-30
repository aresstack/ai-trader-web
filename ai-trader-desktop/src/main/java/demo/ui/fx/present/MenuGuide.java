package demo.ui.fx.present;

import javafx.beans.value.ChangeListener;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Shows the way to an entry of a menu: opens the menu as the user would, opens the submenus on the way and marks
 * the entries, without choosing one. The menu closes with the frame, or when the user clicks. On the JavaFX
 * thread.
 */
final class MenuGuide {
    /** The colours of the {@link Spotlight}'s frame, so both read as one mark. */
    private static final String MARKED = "-fx-background-color: rgba(245,166,35,0.22); -fx-border-color: #f5a623;"
            + " -fx-border-width: 2; -fx-border-radius: 4; -fx-background-radius: 4;";

    /** What was opened and marked, to be put back as it was. */
    private final List<Runnable> undo = new ArrayList<>();
    private final Runnable closed;

    /** @param closed told when the user closes the menu, by choosing an entry or by clicking elsewhere */
    MenuGuide(Runnable closed) {
        this.closed = closed;
    }

    /** @param shown the entries that were found, from the menu's first level on; what the menu holds when no entry was asked for */
    record Way(List<String> shown, List<String> inside) {
    }

    /** Opens the menu behind a button and marks the way to an entry. */
    Way open(ButtonBase button, List<String> path) {
        Set<Window> before = new HashSet<>(Window.getWindows());
        List<MenuItem> items;
        if (button instanceof MenuButton menu) {
            menu.show();
            undo.add(menu::hide);
            ChangeListener<Boolean> hidden = (observable, was, showing) -> {
                if (!showing) closed.run();
            };
            menu.showingProperty().addListener(hidden);
            undo.add(() -> menu.showingProperty().removeListener(hidden));
            items = menu.getItems();
        } else {
            button.fire();
            items = opened(before);
        }
        return mark(items, path);
    }

    /** Opens the menu of a right-click at the middle of a node, e.g. a table row, and marks the way to an entry. */
    Way rightClick(Node node, List<String> path) {
        Set<Window> before = new HashSet<>(Window.getWindows());
        Bounds bounds = node.getLayoutBounds();
        double x = Math.min(bounds.getMinX() + 120, bounds.getCenterX()), y = bounds.getCenterY();
        Point2D screen = node.localToScreen(x, y);
        if (screen == null) throw new IllegalArgumentException("Das Fenster ist gerade nicht zu sehen.");
        Point2D scene = node.localToScene(x, y);
        Event.fireEvent(node, new ContextMenuEvent(node, node, ContextMenuEvent.CONTEXT_MENU_REQUESTED, scene.getX(), scene.getY(),
                screen.getX(), screen.getY(), false, null));
        return mark(opened(before), path);
    }

    private List<MenuItem> opened(Set<Window> before) {
        for (Window window : Window.getWindows()) {
            if (before.contains(window) || !(window instanceof ContextMenu menu) || !menu.isShowing()) continue;
            undo.add(menu::hide);
            EventHandler<WindowEvent> hidden = event -> closed.run();
            menu.addEventHandler(WindowEvent.WINDOW_HIDDEN, hidden);
            undo.add(() -> menu.removeEventHandler(WindowEvent.WINDOW_HIDDEN, hidden));
            return menu.getItems();
        }
        throw new IllegalArgumentException("Hier öffnet sich kein Menü.");
    }

    private Way mark(List<MenuItem> items, List<String> path) {
        List<String> shown = new ArrayList<>();
        List<MenuItem> level = items;
        for (String step : path) {
            MenuItem item = find(level, step);
            if (item == null) {
                close();
                throw missing(level, step);
            }
            shown.add(Press.textOf(item));
            String style = item.getStyle();
            item.setStyle(MARKED);
            undo.add(() -> item.setStyle(style));
            if (item instanceof Menu sub) {
                open(sub);
                undo.add(sub::hide);
                level = sub.getItems();
            } else level = List.of();
        }
        return new Way(shown, Press.entries(level));
    }

    /**
     * Opens a submenu as the mouse does when it reaches the entry. JavaFX places a submenu beside the entry the mouse stood on
     * last: {@link Menu#show()} alone opens it nowhere, or fails when that entry belongs to a menu that is gone.
     */
    private static void open(Menu sub) {
        Node entry = sub.getStyleableNode();
        if (entry != null) Event.fireEvent(entry, new MouseEvent(MouseEvent.MOUSE_ENTERED, 0, 0, 0, 0, MouseButton.NONE, 0,
                false, false, false, false, false, false, false, false, false, false, null));
        else sub.show();
    }

    /**
     * Whether the way leads through a menu that is not open.
     *
     * @throws IllegalArgumentException in words when an entry is missing
     */
    static void check(List<MenuItem> items, List<String> path) {
        List<MenuItem> level = items;
        for (String step : path) {
            MenuItem item = find(level, step);
            if (item == null) throw missing(level, step);
            if (item instanceof Menu sub) {
                // A submenu filled when it opens says nothing about its entries before.
                if (sub.getItems().isEmpty()) return;
                level = sub.getItems();
            } else level = List.of();
        }
    }

    private static IllegalArgumentException missing(List<MenuItem> level, String step) {
        return new IllegalArgumentException("Im Menü gibt es „" + step + "“ nicht. Es gibt: " + String.join(", ", Press.entries(level)) + ".");
    }

    private static MenuItem find(List<MenuItem> items, String name) {
        List<MenuItem> named = items.stream().filter(item -> !Press.textOf(item).isEmpty()).toList();
        int index = Setting.match(named.stream().map(Press::textOf).toList(), name.strip().replaceFirst("\\s*…$", ""));
        return index < 0 ? null : named.get(index);
    }

    /** Closes what was opened and takes the marks away. */
    void close() {
        for (int i = undo.size() - 1; i >= 0; i--) undo.get(i).run();
        undo.clear();
    }
}
