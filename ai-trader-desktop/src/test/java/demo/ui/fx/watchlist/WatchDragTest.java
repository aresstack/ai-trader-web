package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.smart.SmartList;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings.View;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.IndexedCell;
import javafx.scene.input.DragEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Rows are carried with the real mouse: into a group, out of it, past their neighbours and onto another list. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WatchDragTest {
    /** The rows of the left list; each letter stands for a value of the demo. */
    private static final String START = "Chips[A B] Banken[C] D E";

    @TempDir Path home;
    private DemoDesk desk;
    private Robot robot;
    private Stage stage;
    private WatchWindow left, right;
    /** The values behind the letters. */
    private List<WatchlistEntry> values;
    /** How the last drag has ended: moved, added, or null where nothing could be put. */
    private TransferMode ended;
    private int drags;

    @Test void rowsGoWhereTheMouseTakesThem() throws Exception {
        try (DemoDesk opened = DemoDesk.open(home)) {
            desk = opened;
            values = desk.context().watchlists().all().getFirst().entries().stream().limit(10).toList();
            robot = onFx(Robot::new);
            for (View view : List.of(View.TABLE, View.LINES)) {
                open(view);
                intoGroupsAndPastNeighbours();
                aFoldedGroup();
                aSortedList();
                toTheEndOfALongList();
                ontoAnotherList();
                fromAListThatFillsItself();
                close();
            }
        }
    }

    private void intoGroupsAndPastNeighbours() throws Exception {
        drag(row(left, "D"), head(left, "Chips"));
        done(TransferMode.MOVE, "left", "Chips[D A B] Banken[C] E");
        drag(row(left, "E"), lower(left, "C"));
        done(TransferMode.MOVE, "left", "Chips[D A B] Banken[C E]");
        drag(row(left, "A"), below(left));
        done(TransferMode.MOVE, "left", "Chips[D B] Banken[C E] A");
        drag(row(left, "D"), lower(left, "B"));
        done(TransferMode.MOVE, "left", "Chips[B D] Banken[C E] A");

        press(row(left, "B"), false);
        press(row(left, "C"), true);
        drag(row(left, "C"), upper(left, "A"));
        done(TransferMode.MOVE, "left", "Chips[D] Banken[E] B C A");
        await("they are still marked", () -> onFx(() -> marked(left).equals(List.of("B", "C"))));
        await("the way back is offered", () -> onFx(() -> desk.stage().getScene().lookup("#undo-hint") != null));
        desk.run(new WorkspaceCommand.Undo());
        done(TransferMode.MOVE, "left", "Chips[B D] Banken[C E] A");
        reset();
    }

    /** It takes what is dropped on it, and opens for whoever waits. */
    private void aFoldedGroup() throws Exception {
        onFx(() -> {
            left.applySettings(left.settings().withGroupCollapsed("Banken", true));
            return null;
        });
        await("folded", () -> onFx(() -> cell(left, "C") == null));
        drag(row(left, "D"), head(left, "Banken"));
        done(TransferMode.MOVE, "left", "Chips[A B] Banken[C D] E");
        String name = name("D");
        await("nobody sees it there, so it is said", () -> onFx(() -> footer(left).text()).equals("„" + name + "“ liegt jetzt in „Banken“."));
        assertTrue(onFx(() -> cell(left, "C") == null), "still folded");

        grab(row(left, "B"));
        carry(head(left, "Banken"));
        await("it opens", () -> onFx(() -> cell(left, "C") != null));
        carry(lower(left, "C"));
        drop();
        done(TransferMode.MOVE, "left", "Chips[A] Banken[C B D] E");
        assertNotNull(onFx(() -> cell(left, "C")), "and stays open");
        reset();
    }

    /** The order says where a value stands, so only its group can be another one. */
    private void aSortedList() throws Exception {
        settings(settings -> WatchOrder.NAME.in(settings));
        drag(row(left, "A"), lower(left, "B"));
        done(null, "left", START);
        drag(row(left, "A"), row(left, "C"));
        done(TransferMode.MOVE, "left", "Chips[B] Banken[C A] D E");
        settings(settings -> WatchOrder.OWN.in(settings));
        reset();
    }

    /** The end is out of sight, but the empty row stands for it. */
    private void toTheEndOfALongList() throws Exception {
        onFx(() -> {
            stage.setHeight(260);
            return null;
        });
        desk.context().watchlists().update("left", list -> list.withEntries(entries("Chips[A B C D] Banken[E F G H] I J")));
        await("more rows than room", () -> onFx(() -> cell(left, "A") != null && cell(left, "J") == null));
        drag(row(left, "A"), onFx(() -> left.node().lookup(".watch-adder").localToScreen(120, 12)));
        await("it stands at the end", () -> layout("left").equals("Chips[B C D] Banken[E F G H] I J A"));
        assertEquals(TransferMode.MOVE, ended);
        await("it is seen there", () -> onFx(() -> cell(left, "A") != null && marked(left).equals(List.of("A"))));
        onFx(() -> {
            stage.setHeight(620);
            return null;
        });
        reset();
    }

    private void ontoAnotherList() throws Exception {
        press(row(left, "A"), false);
        press(row(left, "D"), true);
        drag(row(left, "A"), upper(right, "G"));
        done(TransferMode.MOVE, "left", "Chips[B] Banken[C] E");
        done(TransferMode.MOVE, "right", "F A D G");
        drag(row(right, "G"), row(left, "C"));
        done(TransferMode.MOVE, "right", "F A D");
        assertTrue(List.of("Chips[B] Banken[G C] E", "Chips[B] Banken[C G] E").contains(layout("left")), layout("left"));
        reset();
    }

    /** What it shows stays there: a value is added to the other list, and nothing can be put on it. */
    private void fromAListThatFillsItself() throws Exception {
        WatchDesk.of(desk.context()).automatic().register(new Filled());
        await("it is offered", () -> onFx(() -> {
            right.applySettings(right.settings().withWatchlist(Filled.ID));
            return cell(right, "H") != null;
        }));
        drag(row(right, "H"), upper(left, "B"));
        done(TransferMode.COPY, "left", "Chips[A H B] Banken[C] D E");
        assertNotNull(onFx(() -> cell(right, "H")), "it is still there");
        drag(row(right, "H"), below(left));
        done(TransferMode.COPY, "left", "Chips[A B] Banken[C] D E H");
        drag(row(left, "E"), row(right, "H"));
        done(null, "left", "Chips[A B] Banken[C] D E H");
        onFx(() -> {
            right.applySettings(right.settings().withWatchlist("right"));
            return null;
        });
    }

    /** A list as the program fills them. */
    private final class Filled implements SmartList {
        private static final String ID = PREFIX + "test";

        @Override public String id() {
            return ID;
        }

        @Override public String name() {
            return "Von selbst";
        }

        @Override public String about() {
            return "Zwei Werte für den Test";
        }

        @Override public List<WatchlistEntry> entries() {
            return values.subList(7, 9);
        }

        @Override public String nothing() {
            return "";
        }

        @Override public Subscription follow(Runnable changed) {
            return () -> { };
        }
    }

    // ── The two lists ──────────────────────────────────────────

    private void open(View view) throws Exception {
        reset();
        WatchlistSettings settings = WatchOrder.OWN.in(WatchlistSettings.defaults()).withView(view);
        onFx(() -> {
            left = new WatchWindow(desk.context(), desk.workspace(), settings.withWatchlist("left"), changed -> Platform.runLater(() -> left.applySettings(changed)));
            right = new WatchWindow(desk.context(), desk.workspace(), settings.withWatchlist("right"), changed -> Platform.runLater(() -> right.applySettings(changed)));
            HBox both = new HBox(left.node(), right.node());
            HBox.setHgrow(left.node(), Priority.ALWAYS);
            HBox.setHgrow(right.node(), Priority.ALWAYS);
            stage = new Stage();
            stage.setScene(new Scene(both, 1000, 620));
            Theme.METAL.apply(stage.getScene());
            stage.getScene().addEventFilter(DragEvent.DRAG_DONE, event -> {
                ended = event.getTransferMode();
                drags++;
            });
            stage.setAlwaysOnTop(true);
            stage.setX(0);
            stage.setY(0);
            stage.show();
            return null;
        });
    }

    private void close() throws Exception {
        onFx(() -> {
            left.close();
            right.close();
            stage.close();
            return null;
        });
    }

    /** Both lists as every part of the test finds them. */
    private void reset() throws Exception {
        put("left", START);
        put("right", "F G");
    }

    private List<WatchlistEntry> entries(String layout) {
        List<WatchlistEntry> entries = new ArrayList<>();
        String group = "";
        for (String word : layout.split("\\s+")) {
            int opens = word.indexOf('[');
            if (opens > 0) group = word.substring(0, opens);
            entries.add(values.get(word.replace("]", "").substring(opens + 1).charAt(0) - 'A').withGroup(group));
            if (word.endsWith("]")) group = "";
        }
        return entries;
    }

    private void put(String id, String layout) throws Exception {
        List<WatchlistEntry> entries = entries(layout);
        Watchlists lists = desk.context().watchlists();
        if (lists.find(id).isEmpty()) lists.insert(new Watchlist(id, id, entries), 0);
        else lists.update(id, list -> list.withEntries(entries));
        if (stage == null || !stage.isShowing()) return;
        WatchWindow window = id.equals("left") ? left : right;
        await(id + " on screen", () -> onFx(() -> letters(layout).stream().allMatch(letter -> cell(window, letter) != null)));
    }

    private static List<String> letters(String layout) {
        return layout.replaceAll("\\w+\\[", "").replace("]", "").chars().filter(Character::isLetter).mapToObj(Character::toString).toList();
    }

    /** A list written as in {@link #START}. */
    private String layout(String id) {
        StringBuilder text = new StringBuilder();
        String group = "";
        for (WatchlistEntry entry : desk.context().watchlists().find(id).orElseThrow().entries()) {
            boolean same = entry.group().equals(group);
            if (!same && !group.isEmpty()) text.append(']');
            if (!text.isEmpty()) text.append(' ');
            if (!same && entry.grouped()) text.append(entry.group()).append('[');
            group = entry.group();
            text.append(letter(entry));
        }
        return group.isEmpty() ? text.toString() : text.append(']').toString();
    }

    private String letter(WatchlistEntry entry) {
        for (int i = 0; i < values.size(); i++) if (values.get(i).listing().id().equals(entry.listing().id())) return String.valueOf((char) ('A' + i));
        return "?";
    }

    private String name(String letter) {
        return values.get(letter.charAt(0) - 'A').instrumentName();
    }

    private void done(TransferMode mode, String list, String layout) throws Exception {
        await(layout + " and not " + layout(list), () -> layout(list).equals(layout));
        assertEquals(mode, ended, "what the mouse has shown for " + layout);
        WatchWindow window = list.equals("left") ? left : right;
        await("the window shows it", () -> onFx(() -> letters(layout).stream().allMatch(letter -> cell(window, letter) != null || left.settings().collapsedGroups().contains("Banken"))));
    }

    private void settings(UnaryOperator<WatchlistSettings> change) throws Exception {
        onFx(() -> {
            left.applySettings(change.apply(left.settings()));
            return null;
        });
        Thread.sleep(100);
    }

    // ── Places ─────────────────────────────────────────────────

    private static WatchFooter footer(WatchWindow window) {
        return (WatchFooter) window.node().lookup(".watch-footer");
    }

    private List<String> marked(WatchWindow window) {
        List<String> marked = new ArrayList<>();
        for (WatchlistEntry value : values) {
            IndexedCell<?> cell = cell(window, letter(value));
            if (cell != null && cell.isSelected()) marked.add(letter(value));
        }
        return marked;
    }

    /** The row of a value on screen, or the title of a group; null when it is not there. */
    private IndexedCell<?> cell(WatchWindow window, String wanted) {
        window.node().applyCss();
        ((Parent) window.node()).layout();
        for (String style : List.of(".tree-table-row-cell", ".list-cell")) {
            for (Node node : window.node().lookupAll(style)) {
                if (!(node instanceof IndexedCell<?> cell) || cell.isEmpty() || !cell.isVisible() || !(cell.getItem() instanceof WatchRow row)) continue;
                if (row.isHead() ? row.group().equals(wanted) : letter(row.entry()).equals(wanted)) return cell;
            }
        }
        return null;
    }

    private Point2D at(WatchWindow window, String row, double share) throws Exception {
        await(row + " is on screen", () -> onFx(() -> cell(window, row) != null));
        return onFx(() -> {
            IndexedCell<?> cell = cell(window, row);
            return cell.localToScreen(120, cell.getHeight() * share);
        });
    }

    private Point2D row(WatchWindow window, String letter) throws Exception {
        return at(window, letter, 0.4);
    }

    private Point2D upper(WatchWindow window, String letter) throws Exception {
        return at(window, letter, 0.2);
    }

    private Point2D lower(WatchWindow window, String letter) throws Exception {
        return at(window, letter, 0.8);
    }

    private Point2D head(WatchWindow window, String group) throws Exception {
        return at(window, group, 0.5);
    }

    private Point2D below(WatchWindow window) throws Exception {
        return onFx(() -> footer(window).localToScreen(120, -20));
    }

    // ── The mouse ──────────────────────────────────────────────

    private void move(Point2D at) throws Exception {
        onFx(() -> {
            robot.mouseMove(at);
            return null;
        });
        Thread.sleep(15);
    }

    private void press(Point2D at, boolean more) throws Exception {
        move(at);
        onFx(() -> {
            if (more) robot.keyPress(KeyCode.CONTROL);
            robot.mousePress(MouseButton.PRIMARY);
            return null;
        });
        Thread.sleep(40);
        onFx(() -> {
            robot.mouseRelease(MouseButton.PRIMARY);
            if (more) robot.keyRelease(KeyCode.CONTROL);
            return null;
        });
        Thread.sleep(40);
    }

    private void drag(Point2D from, Point2D to) throws Exception {
        grab(from);
        carry(to);
        drop();
    }

    private void grab(Point2D from) throws Exception {
        move(from);
        onFx(() -> {
            robot.mousePress(MouseButton.PRIMARY);
            return null;
        });
        for (int i = 1; i <= 6; i++) move(from.add(i * 3, i));
        Thread.sleep(120);
    }

    private void carry(Point2D to) throws Exception {
        Point2D from = onFx(robot::getMousePosition);
        for (int i = 1; i <= 10; i++) move(from.interpolate(to, i / 10.0));
        Thread.sleep(100);
    }

    private void drop() throws Exception {
        int before = drags;
        onFx(() -> {
            robot.mouseRelease(MouseButton.PRIMARY);
            return null;
        });
        await("the drag has ended", () -> onFx(() -> drags > before));
    }
}
