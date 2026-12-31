package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.watchlist.smart.SmartList;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings.View;
import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.ui.EmptyState;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The next value is typed into the empty row at the end of a list, with the real mouse and real keys. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WatchAdderTest {
    private static final String ID = "mine";

    @TempDir Path home;
    private DemoDesk desk;
    private Robot robot;
    private Stage stage;
    private WatchWindow window;
    private List<WatchlistEntry> values;

    @Test void theNextValueIsTypedBelowTheLastRow() throws Exception {
        try (DemoDesk opened = DemoDesk.open(home)) {
            desk = opened;
            values = desk.context().watchlists().all().getFirst().entries().stream().limit(12).toList();
            robot = onFx(Robot::new);
            for (View view : List.of(View.TABLE, View.LINES)) {
                open(view);
                oneAfterTheOther();
                whatStandsThereAlready();
                fasterThanTheBroker();
                withoutTheMouse();
                intoAGroup();
                moreRowsThanRoom();
                whileSearching();
                onAnEmptyList();
                onlyWhereTheUserDecides();
                onFx(() -> {
                    window.close();
                    stage.close();
                    return null;
                });
            }
        }
    }

    private void oneAfterTheOther() throws Exception {
        put(values.subList(0, 2));
        assertEquals(bottom(1), adder().getMinY(), 1.5, "right below the last row");
        click(adder().getMinX() + 40, (adder().getMinY() + adder().getMaxY()) / 2);
        await("the row is a field now", () -> onFx(() -> field().isFocused()));
        type("arvenix");
        await("the hits are there", this::hits);
        press(KeyCode.ENTER);
        await("it is on the list", () -> names().equals(List.of(name(0), name(1), "Arvenix Systems")));
        await("and marked", () -> onFx(this::marked).equals(List.of("Arvenix Systems")));
        assertTrue(onFx(() -> field().isFocused() && field().getText().isEmpty()), "ready for the next one");

        // Whoever knows what it is called does not wait for the hits.
        type("lumoptic");
        press(KeyCode.ENTER);
        await("the next one", () -> names().equals(List.of(name(0), name(1), "Arvenix Systems", "Lumoptic Devices")));
        await("below it", () -> Math.abs(bottom(3) - adder().getMinY()) < 1.5);
    }

    private void whatStandsThereAlready() throws Exception {
        type("arvenix");
        press(KeyCode.ENTER);
        await("it is said", () -> onFx(() -> footer().text()).equals("„Arvenix Systems“ steht schon hier."));
        assertEquals(4, names().size());
        assertEquals(List.of("Arvenix Systems"), onFx(this::marked));
    }

    /** The broker answers for one value sooner than for another; they stand as they were typed all the same. */
    private void fasterThanTheBroker() throws Exception {
        put(List.of());
        List<String> typed = new ArrayList<>(), said = Collections.synchronizedList(new ArrayList<>());
        onFx(() -> {
            WatchArrivals arrivals = new WatchArrivals(desk.workspace(), Stars.of(desk.context()), new Arriving());
            for (String id : List.of("DMARVX", "DMLMOD", "DMPXMR", "DMSTLK", "DMTRHV", "DMMLWK", "DMSCTA", "DMGNRL")) {
                Instrument value = desk.context().overview().findInstruments(id).instruments().getFirst();
                typed.add(value.name());
                arrivals.typed(InstrumentTransfer.of(value), null, () -> said.add(value.name()));
            }
            return null;
        });
        await("all are there", () -> said.size() == typed.size());
        assertEquals(typed, said);
        assertEquals(typed, names());
        put(values.subList(0, 2));
    }

    /** A window that shows the list and marks nothing. */
    private final class Arriving implements WatchArrivals.Owner {
        @Override public Watchlist list() {
            return desk.context().watchlists().find(ID).orElseThrow();
        }

        @Override public List<WatchSection> sections() {
            return List.of();
        }

        @Override public WatchlistSettings settings() {
            return window.settings();
        }

        @Override public void arrived(List<ListingId> entries) {
        }

        @Override public void fold(String group, boolean folded) {
        }

        @Override public void show(String list) {
        }

        @Override public void notice(String text) {
        }
    }

    private void withoutTheMouse() throws Exception {
        type("ar");
        press(KeyCode.ESCAPE);
        await("the keys are back in the rows", () -> onFx(() -> view().isFocused() && field().getText().isEmpty()));
        press(KeyCode.END);
        press(KeyCode.DOWN);
        await("from the last row to the empty one", () -> onFx(() -> field().isFocused()));
        press(KeyCode.UP);
        await("and back", () -> onFx(() -> view().isFocused()));
        press(KeyCode.HOME);
        press(KeyCode.DOWN);
        assertTrue(onFx(() -> view().isFocused()), "in between the arrow goes through the rows");
        press(KeyCode.INSERT);
        await("the key for a new row", () -> onFx(() -> field().isFocused()));
        press(KeyCode.ESCAPE);
    }

    private void intoAGroup() throws Exception {
        put(List.of(values.get(0).withGroup("Chips"), values.get(1), values.get(2).withGroup("Banken")));
        await("the groups are there", () -> onFx(() -> cell("Chips") != null));
        Point2D title = onFx(() -> cell("Chips").localToScreen(60, 8));
        onFx(() -> {
            robot.mouseMove(title);
            robot.mouseClick(MouseButton.SECONDARY);
            return null;
        });
        await("its menu", () -> onFx(() -> menu() != null));
        onFx(() -> {
            MenuItem add = menu().getItems().getFirst();
            assertEquals("Wert hinzufügen …", add.getText());
            menu().hide();
            add.fire();
            return null;
        });
        await("the row says where it goes", () -> onFx(() -> field().isFocused() && ((Label) window.node().lookup(".adder-group")).getText().equals("Chips")));
        type("arvenix");
        press(KeyCode.ENTER);
        await("behind the others of the group", () -> names().equals(List.of(name(0), "Arvenix Systems", name(2), name(1))));
        assertEquals("Chips", desk.context().watchlists().find(ID).orElseThrow().entries().get(1).group());
        press(KeyCode.ESCAPE);
        await("the next one is for no group again", () -> onFx(() -> !window.node().lookup(".adder-group").isVisible()));
    }

    private void moreRowsThanRoom() throws Exception {
        onFx(() -> {
            stage.setHeight(300);
            return null;
        });
        put(values);
        Bounds foot = onFx(() -> footer().localToScreen(footer().getLayoutBounds()));
        await("the empty row is always there", () -> Math.abs(adder().getMaxY() - foot.getMinY()) < 1.5);
        press(KeyCode.INSERT);
        type("arvenix");
        press(KeyCode.ENTER);
        await("the new one is seen, not below the edge", () -> onFx(() -> cell("Arvenix Systems") != null) && bottom("Arvenix Systems") <= adder().getMinY() + 1.5);
        type("lumoptic");
        press(KeyCode.ENTER);
        await("the next one as well", () -> onFx(() -> cell("Lumoptic Devices") != null) && bottom("Lumoptic Devices") <= adder().getMinY() + 1.5);
        press(KeyCode.ESCAPE);
        onFx(() -> {
            stage.setHeight(620);
            return null;
        });
    }

    /** What has just been typed is to be seen, so a search that hides it ends. */
    private void whileSearching() throws Exception {
        put(values.subList(0, 3));
        TextField search = (TextField) onFx(() -> {
            press(window, KeyCode.F);
            return window.node().lookup("#watchlist-search");
        });
        onFx(() -> {
            search.setText("gibt es nicht");
            return null;
        });
        await("nothing is found", () -> onFx(() -> cell(name(0)) == null));
        assertTrue(onFx(() -> adderNode().isVisible()));
        click(adder().getMinX() + 40, (adder().getMinY() + adder().getMaxY()) / 2);
        type("arvenix");
        press(KeyCode.ENTER);
        await("all rows are back", () -> onFx(() -> cell("Arvenix Systems") != null && cell(name(0)) != null));
        assertTrue(onFx(() -> field().isFocused()));
        press(KeyCode.ESCAPE);
    }

    private void onAnEmptyList() throws Exception {
        put(List.of());
        await("the row is the only one", () -> onFx(() -> cell(name(0)) == null));
        assertFalse(onFx(() -> window.node().lookupAll(".empty-state").stream().filter(EmptyState.class::isInstance).anyMatch(Node::isVisible)), "it says all there is to say");
        double top = onFx(() -> view().localToScreen(0, 0).getY());
        assertTrue(adder().getMinY() - top < 40, "at the top");
    }

    /** Lists that fill themselves and those that follow an index have no such row. */
    private void onlyWhereTheUserDecides() throws Exception {
        Watchlists lists = desk.context().watchlists();
        if (lists.find("index").isEmpty()) {
            lists.insert(new Watchlist("index", "Index", values.subList(0, 3), new IndexWatchlistLink("XX000000IDX1", "Demo-Index", Instant.EPOCH, Instant.EPOCH)), 0);
        }
        SmartList filled = WatchDesk.of(desk.context()).automatic().visible().getFirst();
        for (String id : List.of("index", ID, filled.id(), ID)) {
            await(id + " is offered", () -> onFx(() -> {
                window.applySettings(window.settings().withWatchlist(id));
                return ((javafx.scene.control.ComboBox<?>) window.node().lookup("#watchlist-choice")).getValue() instanceof ListChoice shown && shown.id().equals(id);
            }));
            assertEquals(id.equals(ID), onFx(() -> adderNode().isVisible()), id);
        }
    }

    // ── The window ─────────────────────────────────────────────

    private void open(View view) throws Exception {
        Watchlists lists = desk.context().watchlists();
        if (lists.find(ID).isEmpty()) lists.insert(new Watchlist(ID, "Meine", List.of()), 0);
        WatchlistSettings settings = WatchOrder.OWN.in(WatchlistSettings.defaults()).withView(view).withWatchlist(ID);
        onFx(() -> {
            window = new WatchWindow(desk.context(), desk.workspace(), settings, changed -> Platform.runLater(() -> window.applySettings(changed)));
            stage = new Stage();
            stage.setScene(new Scene((Parent) window.node(), 640, 620));
            Theme.METAL.apply(stage.getScene());
            stage.setAlwaysOnTop(true);
            stage.setX(0);
            stage.setY(0);
            stage.show();
            stage.requestFocus();
            return null;
        });
    }

    private void put(List<WatchlistEntry> entries) throws Exception {
        desk.context().watchlists().update(ID, list -> list.withEntries(entries));
        await("the rows are there", () -> onFx(() -> entries.isEmpty() || cell(entries.getFirst().instrumentName()) != null));
        Thread.sleep(150);
    }

    private String name(int value) {
        return values.get(value).instrumentName();
    }

    private List<String> names() {
        return desk.context().watchlists().find(ID).orElseThrow().entries().stream().map(WatchlistEntry::instrumentName).toList();
    }

    private Node view() {
        Node table = window.node().lookup("#watchlist-entries");
        return table != null ? table : window.node().lookup("#watchlist-lines");
    }

    private TextField field() {
        return (TextField) window.node().lookup("#watchlist-add");
    }

    private WatchFooter footer() {
        return (WatchFooter) window.node().lookup(".watch-footer");
    }

    private Node adderNode() {
        return window.node().lookup(".watch-adder");
    }

    private Bounds adder() throws Exception {
        return onFx(() -> adderNode().localToScreen(adderNode().getLayoutBounds()));
    }

    private boolean hits() throws Exception {
        return onFx(() -> Window.getWindows().stream().anyMatch(each -> each instanceof Popup popup && popup.isShowing() && popup.getScene().getRoot().lookup(".search-hit") != null));
    }

    private static ContextMenu menu() {
        return Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).filter(ContextMenu::isShowing).findFirst().orElse(null);
    }

    /** The row of a value on screen, or the title of a group; null when it is not there. */
    private IndexedCell<?> cell(String wanted) {
        for (IndexedCell<?> cell : cells()) {
            WatchRow row = (WatchRow) cell.getItem();
            if ((row.isHead() ? row.group() : row.entry().instrumentName()).equals(wanted)) return cell;
        }
        return null;
    }

    private List<IndexedCell<?>> cells() {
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

    private List<String> marked() {
        return cells().stream().filter(IndexedCell::isSelected).map(cell -> ((WatchRow) cell.getItem()).entry().instrumentName()).toList();
    }

    private double bottom(int entry) throws Exception {
        return bottom(names().get(entry));
    }

    private double bottom(String name) throws Exception {
        return onFx(() -> {
            IndexedCell<?> cell = cell(name);
            return cell == null ? Double.NaN : cell.localToScreen(0, cell.getHeight()).getY();
        });
    }

    // ── Hands ──────────────────────────────────────────────────

    private void click(double x, double y) throws Exception {
        onFx(() -> {
            robot.mouseMove(x, y);
            robot.mouseClick(MouseButton.PRIMARY);
            return null;
        });
        Thread.sleep(80);
    }

    private void press(KeyCode key) throws Exception {
        onFx(() -> {
            robot.keyPress(key);
            robot.keyRelease(key);
            return null;
        });
        Thread.sleep(80);
    }

    private void press(WatchWindow window, KeyCode key) {
        robot.keyPress(KeyCode.CONTROL);
        robot.keyPress(key);
        robot.keyRelease(key);
        robot.keyRelease(KeyCode.CONTROL);
    }

    private void type(String text) throws Exception {
        for (char one : text.toCharArray()) {
            KeyCode key = one == ' ' ? KeyCode.SPACE : KeyCode.getKeyCode(String.valueOf(one).toUpperCase());
            onFx(() -> {
                robot.keyPress(key);
                robot.keyRelease(key);
                return null;
            });
            Thread.sleep(25);
        }
    }
}
