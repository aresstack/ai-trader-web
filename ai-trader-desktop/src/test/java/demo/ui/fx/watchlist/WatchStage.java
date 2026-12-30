package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;

/** A watchlist in a window of its own beside the program, for tests with the real mouse and real keys. */
final class WatchStage implements AutoCloseable {
    /** The list in it, the user's own. */
    static final String ID = "mine";

    private final DemoDesk desk;
    private final Robot robot;
    private final Stage stage;
    private WatchWindow window;

    /** @param settings for the list {@link #ID}, whatever list they name */
    WatchStage(DemoDesk desk, WatchlistSettings settings, double width, double height) throws Exception {
        this.desk = desk;
        Watchlists lists = desk.context().watchlists();
        if (lists.find(ID).isEmpty()) lists.insert(new Watchlist(ID, "Meine", List.of()), 0);
        robot = onFx(Robot::new);
        stage = onFx(() -> {
            window = new WatchWindow(desk.context(), desk.workspace(), settings.withWatchlist(ID), changed -> Platform.runLater(() -> window.applySettings(changed)));
            Stage beside = new Stage();
            beside.setScene(new Scene((Parent) window.node(), width, height));
            Theme.METAL.apply(beside.getScene());
            beside.setAlwaysOnTop(true);
            beside.setX(0);
            beside.setY(0);
            beside.show();
            beside.requestFocus();
            return beside;
        });
    }

    WatchWindow window() {
        return window;
    }

    Stage stage() {
        return stage;
    }

    /** Puts these values on the list, in place of all others. */
    void put(List<WatchlistEntry> entries) throws Exception {
        desk.context().watchlists().update(ID, list -> list.withEntries(entries));
        await("the rows are there", () -> onFx(() -> entries.stream().allMatch(entry -> row(entry.instrumentName()) != null)));
    }

    @Override public void close() throws Exception {
        onFx(() -> {
            window.close();
            stage.close();
            return null;
        });
    }

    // ── What is on screen; on the JavaFX thread ────────────────

    /** The row of a value, or the title of a group; null when it is not on screen. */
    IndexedCell<?> row(String name) {
        for (IndexedCell<?> cell : rows()) {
            WatchRow row = (WatchRow) cell.getItem();
            if ((row.isHead() ? row.group() : row.entry().instrumentName()).equals(name)) return cell;
        }
        return null;
    }

    List<IndexedCell<?>> rows() {
        List<IndexedCell<?>> cells = new ArrayList<>();
        window.node().applyCss();
        ((Parent) window.node()).layout();
        for (String style : List.of(".tree-table-row-cell", ".list-cell")) {
            for (Node node : window.node().lookupAll(style)) {
                if (node instanceof IndexedCell<?> cell && !cell.isEmpty() && cell.isVisible() && cell.getItem() instanceof WatchRow) cells.add(cell);
            }
        }
        return cells;
    }

    /** One cell of a row of the table; null when its column is not there. */
    Node cell(String name, QuoteColumn column) {
        IndexedCell<?> row = row(name);
        if (row == null) return null;
        for (Node node : row.lookupAll(".tree-table-cell")) {
            if (node instanceof TreeTableCell<?, ?> cell && cell.isVisible() && cell.getTableColumn() != null && cell.getTableColumn().getUserData() == column) return cell;
        }
        return null;
    }

    /** The titles of the columns, from left to right. */
    List<String> titles() {
        return window.node().lookup("#watchlist-entries") instanceof TreeTableView<?> table
                ? table.getVisibleLeafColumns().stream().map(TreeTableColumn::getText).toList() : List.of();
    }

    /** Something in a popup, e.g. a menu or a card; null when it is not there. */
    static Node popup(String selector) {
        for (Window each : Window.getWindows()) {
            if (!(each instanceof PopupWindow popup) || !popup.isShowing()) continue;
            Node found = popup.getScene().getRoot().lookup(selector);
            if (found != null && found.isVisible()) return found;
        }
        return null;
    }

    // ── Hands ──────────────────────────────────────────────────

    void click(Node node) throws Exception {
        click(node, MouseButton.PRIMARY);
    }

    void click(Node node, MouseButton button) throws Exception {
        Bounds place = onFx(() -> node.localToScreen(node.getLayoutBounds()));
        click(place.getCenterX(), place.getCenterY(), button);
    }

    void click(double x, double y, MouseButton button) throws Exception {
        onFx(() -> {
            robot.mouseMove(x, y);
            robot.mousePress(button);
            robot.mouseRelease(button);
            return null;
        });
        Thread.sleep(80);
    }

    /** Presses the last one while the others are held down. */
    void press(KeyCode... keys) throws Exception {
        onFx(() -> {
            for (KeyCode key : keys) robot.keyPress(key);
            for (int k = keys.length - 1; k >= 0; k--) robot.keyRelease(keys[k]);
            return null;
        });
        Thread.sleep(80);
    }

    /** Small letters, digits, blanks and commas. */
    void type(String text) throws Exception {
        for (char one : text.toCharArray()) {
            press(one == ' ' ? KeyCode.SPACE : one == ',' ? KeyCode.COMMA : KeyCode.getKeyCode(String.valueOf(one).toUpperCase(java.util.Locale.ROOT)));
        }
    }
}
