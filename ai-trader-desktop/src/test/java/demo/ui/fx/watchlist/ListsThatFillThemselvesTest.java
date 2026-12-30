package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.watchlist.StarLists.Look;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.DemoDesk;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The lists beside the user's own: each says something about today without anybody having put a value on it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ListsThatFillThemselvesTest {
    /** A Tuesday, a quarter to eight in Berlin: New York trades and one of the shares reports tonight. */
    private static final String EVENING = "2026-12-29T18:45:00Z";

    @TempDir Path home;
    private DemoDesk desk;

    @SuppressWarnings("unchecked")
    private ListView<WatchRow> lines() {
        return (ListView<WatchRow>) desk.stage().getScene().lookup("#watchlist-lines");
    }

    @SuppressWarnings("unchecked")
    private ComboBox<ListChoice> choice() {
        return (ComboBox<ListChoice>) desk.stage().getScene().lookup("#watchlist-choice");
    }

    private List<String> offered() throws Exception {
        return onFx(() -> choice().getItems().stream().map(ListChoice::name).toList());
    }

    /** As an advisor does it, by the names on screen. */
    private void choose(String name) throws Exception {
        desk.call("view_set", Map.of("panel", "watchlist", "setting", "Watchlist", "value", name));
    }

    private List<WatchRow> rows() throws Exception {
        return onFx(() -> List.copyOf(lines().getItems()));
    }

    private List<String> values() throws Exception {
        return rows().stream().filter(row -> !row.isHead()).map(row -> row.entry().instrumentName()).toList();
    }

    private List<String> groups() throws Exception {
        return rows().stream().filter(WatchRow::isHead).map(WatchRow::group).toList();
    }

    private List<WatchlistEntry> firstList() {
        return desk.context().watchlists().all().getFirst().entries();
    }

    @Test void everyListSaysSomethingAboutTodayAndNoneCanBeSpoilt() throws Exception {
        try (DemoDesk opened = DemoDesk.open(home, EVENING)) {
            desk = opened;
            await("the lists", () -> offered().size() > 5);
            List<String> own = desk.context().watchlists().all().stream().map(Watchlist::name).toList();
            assertEquals(List.of("Mein Depot", "Zuletzt angesehen", "Größte Bewegung", "Zahlen diese Woche", "Ideen und Rücksetzer"),
                    offered().subList(own.size(), offered().size()), "below the user's own lists");

            whatIsHeldAndTheStar();
            whatWasLookedAt();
            whatMoves();
            whatReports();
            whatTheProgramWouldLookAt();
            aListCanBeHidden();
            assertEquals(own, desk.context().watchlists().all().stream().map(Watchlist::name).toList(), "none of them is ever stored among the user's lists");
        }
    }

    private void whatIsHeldAndTheStar() throws Exception {
        choose("Mein Depot");
        int held = desk.services().find(Holdings.class).orElseThrow().all().size();
        assertTrue(held > 2);
        await("everything held", () -> values().size() == held);
        await("a price for each", () -> rows().stream().allMatch(row -> row.value().last().isPresent()));

        // With a standard list a click needs no choice, though no list of the user is on screen.
        Watchlist first = desk.context().watchlists().all().getFirst();
        Stars.of(desk.context()).lists().standard(first.id());
        await("the stars mean the standard list", () -> onFx(() -> rows().getFirst().starProperty().get().tip().contains("Standardliste „" + first.name() + "“")));
        WatchRow row = rows().stream().filter(each -> each.starProperty().get().look() == Look.EMPTY).findFirst().orElseThrow();
        int before = firstList().size();
        onFx(() -> {
            click(star(row));
            return null;
        });
        await("on the user's list", () -> firstList().size() == before + 1 && onFx(() -> row.starProperty().get().look() == Look.FULL));
        assertTrue(firstList().stream().anyMatch(entry -> entry.listing().equals(row.entry().listing())));
        onFx(() -> {
            click(star(row));
            return null;
        });
        await("off again", () -> firstList().size() == before && onFx(() -> row.starProperty().get().look() == Look.EMPTY));
        Stars.of(desk.context()).lists().standard(null);

        // Nobody sells something by pressing a key here.
        onFx(() -> {
            lines().getSelectionModel().clearSelection();
            lines().getSelectionModel().select(row);
            lines().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.DELETE, false, false, false, false));
            return null;
        });
        assertTrue(onFx(() -> ((WatchFooter) desk.stage().getScene().lookup(".watch-footer")).text()).contains("füllt sich selbst"));
        assertEquals(held, values().size());
    }

    private Node star(WatchRow row) {
        return lines().lookupAll(".list-cell").stream().filter(node -> node instanceof ListCell<?> cell && cell.getItem() == row).findFirst().orElseThrow()
                .lookup(".watch-star");
    }

    private static void click(Node node) {
        javafx.geometry.Bounds place = node.localToScreen(node.getBoundsInLocal());
        for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
            node.fireEvent(new MouseEvent(type, 5, 5, place.getMinX() + 5, place.getMinY() + 5, MouseButton.PRIMARY, 1, false, false, false, false,
                    true, false, false, true, false, true, null));
        }
    }

    private void whatWasLookedAt() throws Exception {
        choose("Zuletzt angesehen");
        String focus = onFx(() -> desk.workspace().focusSelection().orElseThrow().instrument().name());
        await("the value in focus", () -> values().contains(focus));
        String file = Files.readString(home.resolve("research").resolve("watchlist").resolve("recent.json"));
        assertTrue(file.contains(focus), "kept for the next start");
    }

    private void whatMoves() throws Exception {
        choose("Größte Bewegung");
        await("the values", () -> values().size() == 20);
        await("in the order of their moves", () -> onFx(() -> {
            List<BigDecimal> moves = lines().getItems().stream().map(row -> row.value().change().map(BigDecimal::abs).orElse(null)).toList();
            if (moves.stream().anyMatch(Objects::isNull)) return false;
            for (int i = 1; i < moves.size(); i++) if (moves.get(i).compareTo(moves.get(i - 1)) > 0) return false;
            return true;
        }));
        assertTrue(rows().stream().allMatch(row -> row.starProperty().get() == null), "they all stand on a list of the user already");
        assertTrue(onFx(() -> WatchLines.atTop(lines())), "it begins with the strongest move, wherever the value in focus stands");
    }

    private void whatReports() throws Exception {
        choose("Zahlen diese Woche");
        await("today", () -> groups().contains("Heute"));
        assertEquals("Heute", groups().getFirst());
        await("the reason on every row", () -> rows().stream().filter(row -> !row.isHead()).anyMatch(row -> row.value().hint()
                .filter(hint -> hint.text().equals("Zahlen heute Abend")).isPresent()));
    }

    private void whatTheProgramWouldLookAt() throws Exception {
        choose("Ideen und Rücksetzer");
        await("ideas and falls", () -> groups().containsAll(List.of("Kaufideen", "Rücksetzer")));
        WatchRow idea = rows().stream().filter(row -> !row.isHead()).findFirst().orElseThrow();
        await("the idea in a word", () -> onFx(() -> idea.value().hint().filter(hint -> hint.text().startsWith("Kaufidee, Ziel")).isPresent()));
        onFx(() -> {
            Node hint = lines().lookupAll(".list-cell").stream().filter(node -> node instanceof ListCell<?> cell && cell.getItem() == idea).findFirst().orElseThrow()
                    .lookup(".watch-hint");
            click(hint);
            return null;
        });
        await("the window with the ideas", () -> onFx(() -> desk.workspace().state().panels().stream().anyMatch(panel -> panel.kind() == PanelKind.IDEAS)));
    }

    private void aListCanBeHidden() throws Exception {
        choose(menuEntry("„Ideen und Rücksetzer“ ausblenden"));
        await("no longer offered", () -> !offered().contains("Ideen und Rücksetzer"));
        assertEquals(desk.context().watchlists().all().getFirst().name(), onFx(() -> choice().getValue().name()), "back to the user's own list");
        CheckMenuItem back = (CheckMenuItem) ((Menu) menuEntry("Automatische Listen")).getItems().stream().filter(item -> item.getText().equals("Ideen und Rücksetzer"))
                .findFirst().orElseThrow();
        assertFalse(back.isSelected());
        choose(back);
        await("offered again", () -> offered().contains("Ideen und Rücksetzer"));
    }

    /** Opens the menu behind the three dots and finds an entry in it. */
    private MenuItem menuEntry(String text) throws Exception {
        onFx(() -> {
            ((WatchBar) choice().getParent().getParent()).manage().fire();
            return null;
        });
        await("the menu", () -> onFx(() -> menu().isPresent()));
        return onFx(() -> menu().orElseThrow().getItems().stream().filter(item -> text.equals(item.getText())).findFirst().orElseThrow());
    }

    private static Optional<ContextMenu> menu() {
        return Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).filter(ContextMenu::isShowing).findFirst();
    }

    private static void choose(MenuItem item) throws Exception {
        onFx(() -> {
            menu().ifPresent(ContextMenu::hide);
            if (item instanceof CheckMenuItem tick) tick.setSelected(!tick.isSelected());
            item.fire();
            return null;
        });
    }
}
