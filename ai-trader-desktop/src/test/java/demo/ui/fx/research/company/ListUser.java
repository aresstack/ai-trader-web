package demo.ui.fx.research.company;

import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.text.Text;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.fail;

/** What a user reads and does in the windows about a company, whose lists open their rows. */
final class ListUser {
    private static final PseudoClass OPEN = PseudoClass.getPseudoClass("open");

    private ListUser() {
    }

    /** Everything written in a part of a window, as far as it is shown. */
    static List<String> texts(Node node) {
        List<String> texts = new ArrayList<>();
        if (node == null || !node.isVisible()) return texts;
        if (node instanceof Labeled label && label.getText() != null && !label.getText().isBlank()) texts.add(label.getText());
        if (node instanceof TextArea area) texts.add(area.getText());
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) texts.addAll(texts(child));
        return texts;
    }

    static List<Node> rows(Node list) {
        return ((Parent) list).getChildrenUnmodifiable().stream().filter(row -> row.lookup(".fold-line") != null).toList();
    }

    static Node row(Node list, String text) {
        return rows(list).stream().filter(row -> texts(row).stream().anyMatch(line -> line.contains(text))).findFirst().orElseThrow(() -> new AssertionError("no row " + text));
    }

    /** The rows that show what stands behind them. */
    static List<Node> unfolded(Node list) {
        return rows(list).stream().filter(row -> row.getPseudoClassStates().contains(OPEN)).toList();
    }

    static void click(Node node) throws Exception {
        onFx(() -> {
            for (Node at = node; at != null; at = at.getParent()) {
                if (at instanceof ButtonBase button) {
                    button.fire();
                    return null;
                }
                if (at.getOnMouseClicked() == null) continue;
                at.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 3, 3, 3, 3, MouseButton.PRIMARY, 1, false, false, false, false, false, false, false, true, false, true, null));
                return null;
            }
            return fail("nothing to click at " + node);
        });
    }

    static void click(Node list, String row) throws Exception {
        click(onFx(() -> row(list, row).lookup(".fold-line")));
    }

    static void key(Node node, KeyCode code) throws Exception {
        onFx(() -> {
            Event.fireEvent(node, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
            return null;
        });
    }

    /** What the menu of a right click on something offers; it is closed again afterwards. */
    static List<String> offered(Node node) throws Exception {
        onFx(() -> {
            var at = node.localToScreen(40, 10);
            Event.fireEvent(node, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 40, 10, at.getX(), at.getY(), false, null));
            return null;
        });
        await("the menu", () -> onFx(() -> menu() != null));
        return onFx(() -> {
            ContextMenu menu = menu();
            List<String> entries = menu.getItems().stream().map(MenuItem::getText).filter(Objects::nonNull).toList();
            menu.hide();
            return entries;
        });
    }

    private static ContextMenu menu() {
        for (Window window : Window.getWindows()) if (window instanceof ContextMenu menu && menu.isShowing()) return menu;
        return null;
    }

    /** The names at the beginning of the rows, in the order they stand in. */
    static List<String> names(Node list) throws Exception {
        return onFx(() -> rows(list).stream().map(row -> ((Labeled) row.lookup(".list-name")).getText()).toList());
    }

    /** The texts of the window that cannot be read whole, and those that stand outside at a side. */
    static List<String> cut(Node window) throws Exception {
        return onFx(() -> {
            List<String> cut = new ArrayList<>();
            cut(window, window.localToScene(window.getLayoutBounds()), cut);
            return cut;
        });
    }

    private static void cut(Node node, Bounds seen, List<String> cut) {
        if (!node.isVisible()) return;
        if (node instanceof Labeled label && label.getText() != null && !label.getText().isBlank() && label.getWidth() > 0) {
            if (label.lookup(".text") instanceof Text words && words.getText().length() < label.getText().length()) cut.add(label.getText());
            Bounds at = label.localToScene(label.getLayoutBounds());
            if (at.getMinX() < seen.getMinX() - 0.5 || at.getMaxX() > seen.getMaxX() + 0.5) cut.add("outside: " + label.getText());
        }
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) cut(child, seen, cut);
    }
}
