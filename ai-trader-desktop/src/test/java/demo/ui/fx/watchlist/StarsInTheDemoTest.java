package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.DemoDesk;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A star means the lists on screen or the one standard list, and a value changes its list with one click. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class StarsInTheDemoTest {
    private static final String FIRST = "Demo-Werte", SECOND = "Demo-US-Werte";
    /** The share in the chart; it stands on the first list. */
    private static final String SHARE = "Demo Industrie AG";

    @TempDir Path home;
    private DemoDesk desk;

    @Test void theStarMeansTheListsOnScreenOrTheStandardList() throws Exception {
        try (DemoDesk opened = DemoDesk.open(home)) {
            desk = opened;
            await("the star of the chart", () -> onFx(() -> star().getStyleClass().contains(StarButton.FULL)));
            assertEquals("Aus „Demo-Werte“ entfernen\nRechtsklick zeigt alle Listen.", tip());

            severalListsOnScreen();
            oneStandardList();
            toAnotherListWithOneClick();
        }
    }

    private void severalListsOnScreen() throws Exception {
        String second = desk.run(WorkspaceCommand.OpenPanel.fresh(PanelKind.WATCHLIST));
        await("a second window", () -> onFx(() -> choices().size() == 2));
        assertTrue(onFx(() -> star().getStyleClass().contains(StarButton.FULL)), "the same list twice counts once");
        show(1, SECOND);
        await("on one of the two", () -> onFx(() -> star().getStyleClass().contains(StarButton.PARTLY)));
        assertEquals("Steht auf „Demo-Werte“, nicht auf „Demo-US-Werte“.", tip());

        click();
        await("the lists to choose from", () -> onFx(() -> menu().isPresent()));
        assertEquals(List.of(FIRST + " ja", SECOND + " nein"), ticks());
        assertTrue(on(FIRST), "a click that opens the choice changes nothing yet");
        tick(SECOND);
        await("on both", () -> on(SECOND) && onFx(() -> star().getStyleClass().contains(StarButton.FULL)));
        assertEquals(List.of(FIRST + " ja", SECOND + " ja"), ticks(), "still open for the next tick");
        tick(FIRST);
        tick(SECOND);
        await("on none", () -> !on(FIRST) && !on(SECOND) && onFx(() -> star().getStyleClass().stream().noneMatch(List.of(StarButton.FULL, StarButton.PARTLY)::contains)));
        tick(FIRST);
        await("on the first again", () -> on(FIRST) && ticks().equals(List.of(FIRST + " ja", SECOND + " nein")));
        hideMenu();

        desk.run(new WorkspaceCommand.ClosePanel(second));
        await("only the list still on screen counts", () -> tip().startsWith("Aus „Demo-Werte“ entfernen"));
    }

    private void oneStandardList() throws Exception {
        show(0, SECOND);
        await("the star follows the window", () -> tip().startsWith("Zu „Demo-US-Werte“ hinzufügen"));
        choose("Als Standard festlegen");
        await("the star means it", () -> tip().equals("Zur Standardliste „Demo-US-Werte“ hinzufügen\nSteht schon auf „Demo-Werte“.\nRechtsklick zeigt alle Listen."));
        assertTrue(Files.readString(home.resolve("research").resolve("watchlist").resolve("standard.json")).contains(list(SECOND).id()), "kept for the next start");
        assertTrue(onFx(() -> choices().getFirst().getItems().stream().filter(ListChoice::standard).map(ListChoice::name).toList().equals(List.of(SECOND))), "marked in the choice");

        // Out of sight it still counts, and a click needs no choice.
        show(0, FIRST);
        await("the first list in the window", () -> onFx(() -> lines().getItems().stream().anyMatch(row -> row.toString().equals(SHARE))));
        click();
        await("onto the standard list", () -> on(SECOND) && onFx(() -> star().getStyleClass().contains(StarButton.FULL)));
        assertFalse(onFx(() -> menu().isPresent()));
        click();
        await("off it again", () -> !on(SECOND));
        assertTrue(on(FIRST), "the list on screen is left alone");
        onFx(() -> {
            star().fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 5, 5, 5, 5, false, null));
            return null;
        });
        await("all lists by the right button", () -> onFx(() -> menu().isPresent()));
        assertEquals(List.of(SECOND + " nein", FIRST + " ja"), ticks(), "the standard list first");
        hideMenu();

        // Another list takes its place, and then none is standard any more.
        choose("Als Standard festlegen");
        await("the first is standard", () -> tip().startsWith("Aus der Standardliste „Demo-Werte“ entfernen"));
        choose("Nicht mehr Standard");
        await("none is", () -> tip().startsWith("Aus „Demo-Werte“ entfernen"));
    }

    private void toAnotherListWithOneClick() throws Exception {
        WatchlistEntry before = entry(FIRST).orElseThrow();
        List<String> order = names(FIRST);
        onFx(() -> {
            ListView<WatchRow> lines = lines();
            WatchRow row = lines.getItems().stream().filter(each -> each.toString().equals(SHARE)).findFirst().orElseThrow();
            lines.scrollTo(row);
            lines.layout();
            Node cell = lines.lookupAll(".list-cell").stream().filter(node -> node instanceof ListCell<?> each && each.getItem() == row).findFirst().orElseThrow();
            cell.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 5, 5, 300, 300, false, null));
            return null;
        });
        await("the menu of the row", () -> onFx(() -> menu().isPresent()));
        List<String> entries = onFx(() -> menu().orElseThrow().getItems().stream().map(MenuItem::getText).toList());
        assertEquals(entries.indexOf("Watchlist") + 1, entries.indexOf("Verschieben nach"), "beside the ticks: " + entries);
        onFx(() -> {
            Menu lists = (Menu) menu().orElseThrow().getItems().get(entries.indexOf("Verschieben nach"));
            assertEquals(List.of(SECOND, "Neue Watchlist …"), lists.getItems().stream().map(MenuItem::getText).filter(Objects::nonNull).toList());
            menu().orElseThrow().hide();
            lists.getItems().getFirst().fire();
            return null;
        });
        await("there and no longer here", () -> on(SECOND) && !on(FIRST));
        assertEquals(before.since(), entry(SECOND).orElseThrow().since(), "it is still watched since the same day");
        assertEquals(before.startPrice(), entry(SECOND).orElseThrow().startPrice());

        await("the way back is offered", () -> onFx(() -> desk.stage().getScene().getRoot().lookupAll("#undo-hint .label").stream()
                .anyMatch(node -> node instanceof Label label && label.getText().contains("„" + SHARE + "“ nach „" + SECOND + "“ verschoben"))));
        desk.workspace().execute(new WorkspaceCommand.Undo());
        await("back again", () -> on(FIRST) && !on(SECOND));
        assertEquals(order, names(FIRST), "where it stood");
    }

    // ── What is on screen ──────────────────────────────────────

    private StarButton star() {
        return (StarButton) desk.stage().getScene().lookup(".watchlist-star");
    }

    private String tip() throws Exception {
        return onFx(() -> star().getTooltip().getText());
    }

    private void click() throws Exception {
        onFx(() -> {
            star().fire();
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private List<ComboBox<ListChoice>> choices() {
        return desk.stage().getScene().getRoot().lookupAll("#watchlist-choice").stream().map(node -> (ComboBox<ListChoice>) node).toList();
    }

    private void show(int window, String list) throws Exception {
        onFx(() -> {
            ComboBox<ListChoice> lists = choices().get(window);
            lists.setValue(lists.getItems().stream().filter(each -> each.name().equals(list)).findFirst().orElseThrow());
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private ListView<WatchRow> lines() {
        return (ListView<WatchRow>) desk.stage().getScene().lookup("#watchlist-lines");
    }

    private static Optional<ContextMenu> menu() {
        return Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).filter(ContextMenu::isShowing).findFirst();
    }

    private static void hideMenu() throws Exception {
        onFx(() -> {
            menu().ifPresent(ContextMenu::hide);
            return null;
        });
    }

    /** The lists in the menu below the star, each with whether it is ticked. */
    private static List<String> ticks() throws Exception {
        return onFx(() -> {
            List<String> ticks = new ArrayList<>();
            for (MenuItem item : menu().orElseThrow().getItems()) {
                if (item instanceof CustomMenuItem each && each.getContent() instanceof StackPane line && line.getChildren().getFirst() instanceof CheckBox box) {
                    ticks.add(box.getText() + (box.isSelected() ? " ja" : " nein"));
                }
            }
            return ticks;
        });
    }

    private static void tick(String list) throws Exception {
        onFx(() -> {
            menu().orElseThrow().getItems().stream().filter(item -> list.equals(item.getText())).findFirst().orElseThrow().fire();
            return null;
        });
    }

    /** An entry of the menu behind the three dots. */
    private void choose(String text) throws Exception {
        onFx(() -> {
            ((WatchBar) choices().getFirst().getParent().getParent()).manage().fire();
            return null;
        });
        await("the menu", () -> onFx(() -> menu().isPresent()));
        onFx(() -> {
            MenuItem item = menu().orElseThrow().getItems().stream().filter(each -> text.equals(each.getText())).findFirst().orElseThrow();
            menu().orElseThrow().hide();
            item.fire();
            return null;
        });
    }

    // ── What is kept ───────────────────────────────────────────

    private Watchlist list(String name) {
        return desk.context().watchlists().all().stream().filter(each -> each.name().equals(name)).findFirst().orElseThrow();
    }

    private List<String> names(String list) {
        return list(list).entries().stream().map(WatchlistEntry::instrumentName).toList();
    }

    private Optional<WatchlistEntry> entry(String list) {
        return list(list).entries().stream().filter(entry -> entry.instrumentName().equals(SHARE)).findFirst();
    }

    private boolean on(String list) {
        return entry(list).isPresent();
    }
}
