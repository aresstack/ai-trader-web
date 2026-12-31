package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.adapter.demo.app.DemoEtfs;
import com.aresstack.aitrader.analysis.research.sectors.Period;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout.Box;
import demo.ui.fx.Theme;
import demo.ui.fx.research.screener.DemoMarkets;
import demo.ui.fx.research.screener.ViewMemory;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.event.EventType;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.robot.Robot;
import javafx.stage.Screen;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The market map as somebody uses it, on the invented American market. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class MapViewTest {
    private final List<MapView> open = new ArrayList<>();
    private DemoMarkets demo;
    private FxWorkspace workspace;
    private SectorDesk desk;
    private Stage stage;

    @BeforeAll static void startFx() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void stopFx() {
        Platform.exit();
    }

    @AfterEach void tidy() throws Exception {
        for (MapView view : open) fx(() -> {
            view.close();
            return null;
        });
        if (stage != null) fx(() -> {
            stage.hide();
            return null;
        });
        if (demo != null) demo.close();
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!fx(condition)) {
            assertTrue(System.nanoTime() < until, "waited in vain for " + what);
            Thread.sleep(25);
        }
    }

    private MapView view(Path folder) throws Exception {
        demo = DemoMarkets.open(DemoMarkets.EVENING);
        workspace = fx(() -> demo.workspace(folder.resolve("desk.json")));
        desk = new SectorDesk(demo.desk(), DemoEtfs.sectorFunds(), demo.worker, kind -> null, isin -> java.util.Optional.empty());
        return window("window");
    }

    private MapView window(String panelId) throws Exception {
        ViewMemory memory = demo.services.find(ViewMemory.class).orElseThrow();
        memory.window(panelId).put("market", DemoMarkets.US);
        MapView view = fx(() -> {
            MapView created = new MapView(demo.context, workspace, desk, memory, panelId);
            Scene scene = new Scene(created, 920, 540);
            Theme.METAL.apply(scene);
            if (stage == null) stage = new Stage();
            stage.setScene(scene);
            stage.setX(0);
            stage.setY(0);
            stage.show();
            // The pointer of the screen itself stays out of the way of the events the tests send.
            Rectangle2D screen = Screen.getPrimary().getBounds();
            new Robot().mouseMove(screen.getMaxX() - 1, screen.getMaxY() - 1);
            return created;
        });
        open.add(view);
        await("the map", () -> view.map() != null && view.canvas().layoutOfTiles() != null && !view.canvas().layoutOfTiles().boxes().isEmpty());
        return view;
    }

    private static List<Box> tiles(MapView view) {
        return view.canvas().layoutOfTiles().boxes().stream().filter(box -> !box.frame()).toList();
    }

    private static Box caption(MapView view, String name) {
        return view.canvas().layoutOfTiles().boxes().stream().filter(box -> box.frame() && box.cell().name().equals(name)).findFirst().orElseThrow();
    }

    /** The mouse at this point of the map, with or without a click. */
    private static void mouse(MapView view, EventType<MouseEvent> type, double x, double y) {
        mouse(view, type, x, y, 1);
    }

    private static void mouse(MapView view, EventType<MouseEvent> type, double x, double y, int clicks) {
        var screen = view.canvas().localToScreen(x, y);
        var scene = view.canvas().localToScene(x, y);
        view.canvas().fireEvent(new MouseEvent(type, scene.getX(), scene.getY(), screen.getX(), screen.getY(), MouseButton.PRIMARY, clicks, false, false, false, false,
                false, false, false, false, false, true, null));
    }

    private static void mouse(MapView view, EventType<MouseEvent> type, com.aresstack.aitrader.analysis.research.sectors.map.Treemap.Rect area) {
        mouse(view, type, area.x() + area.width() / 2, area.y() + area.height() / 2);
    }

    /** Chooses an entry of a drop-down as a click does. */
    private static void pick(ChoiceMenu<?> menu, String label) {
        menu.getItems().stream().filter(item -> label.equals(item.getText())).findFirst().orElseThrow(() -> new AssertionError(label + " in " + menu.getId())).fire();
    }

    private static List<String> texts(Node node) {
        List<String> texts = new ArrayList<>();
        if (!node.isVisible()) return texts;
        if (node instanceof Label label && label.getText() != null && !label.getText().isBlank()) texts.add(label.getText());
        if (node instanceof Parent parent) parent.getChildrenUnmodifiable().forEach(child -> texts.addAll(texts(child)));
        return texts;
    }

    @Test void itOpensFullOfTilesTheLargerTheMoreACompanyIsWorth(@TempDir Path folder) throws Exception {
        MapView view = view(folder);
        fx(() -> {
            List<Box> tiles = tiles(view);
            assertEquals(view.map().tree().market().stocks().size(), tiles.stream().mapToInt(tile -> tile.cell().stocks().size()).sum(), "every share is on the map");
            for (Box one : tiles) for (Box other : tiles) {
                if (one.cell().weight() > other.cell().weight() * 1.5) assertTrue(one.bounds().area() > other.bounds().area() * 1.2, one.cell().name() + " and " + other.cell().name());
            }
            assertEquals(Period.DAY, view.period().value());
            assertEquals(HeatMap.Size.VALUE, view.size().value());
            assertFalse(view.path().isVisible(), "the whole market needs no way back");
            return null;
        });
    }

    @Test void theMouseOverATileShowsItsChartAndADoubleClickOpensTheLargeOne(@TempDir Path folder) throws Exception {
        MapView view = view(folder);
        Box tile = fx(() -> tiles(view).getFirst());
        fx(() -> {
            mouse(view, MouseEvent.MOUSE_MOVED, tile.bounds());
            return null;
        });
        await("the preview", () -> view.preview().showing());
        // Newer prices arrive while the mouse rests on the tile: the card stays.
        HeatMap before = fx(view::map);
        fx(() -> {
            pick(view.period(), Period.WEEK.label());
            return null;
        });
        await("the newer map", () -> view.map() != before);
        assertTrue(fx(() -> view.preview().showing()));
        List<String> card = fx(() -> texts(view.preview().content()));
        assertTrue(card.contains(tile.cell().name()), card.toString());
        assertTrue(card.contains("Demo-US-Index") && card.contains("3 Monate"), card.toString());
        assertTrue(card.stream().anyMatch(text -> text.startsWith("Börsenwert ")), card.toString());
        // The card goes when the mouse has left the map.
        fx(() -> {
            mouse(view, MouseEvent.MOUSE_EXITED, -5, -5);
            return null;
        });
        await("the preview to go", () -> !view.preview().showing());
        fx(() -> {
            mouse(view, MouseEvent.MOUSE_MOVED, tile.bounds());
            mouse(view, MouseEvent.MOUSE_CLICKED, tile.bounds());
            assertTrue(view.preview().showing(), "one click brings the card at once");
            return null;
        });
        Thread.sleep(400);
        assertEquals("", fx(() -> DemoMarkets.picked(workspace)), "and marks the tile only");
        fx(() -> {
            mouse(view, MouseEvent.MOUSE_CLICKED, tile.bounds().x() + tile.bounds().width() / 2, tile.bounds().y() + tile.bounds().height() / 2, 2);
            return null;
        });
        await("the share in all linked windows", () -> tile.cell().row().stock().orElseThrow().isin().equals(DemoMarkets.picked(workspace)));
    }

    @Test void aClickOnASectorFillsTheWindowWithItAndEscapeLeadsBack(@TempDir Path folder) throws Exception {
        MapView view = view(folder);
        fx(() -> {
            mouse(view, MouseEvent.MOUSE_CLICKED, caption(view, "Technologie").caption());
            assertEquals("TECHNOLOGY", view.zoom());
            assertTrue(view.path().isVisible() && texts(view.path()).contains("Technologie"));
            assertTrue(tiles(view).stream().allMatch(tile -> tile.cell().stocks().getFirst().sector().orElseThrow().label().equals("Technologie")));
            mouse(view, MouseEvent.MOUSE_CLICKED, caption(view, "Halbleiter").caption());
            assertEquals("TECHNOLOGY/Halbleiter", view.zoom());
            assertTrue(texts(view.path()).contains("Technologie › Halbleiter"));
            escape(view);
            assertEquals("TECHNOLOGY", view.zoom());
            escape(view);
            assertNull(view.zoom());
            assertFalse(view.path().isVisible());
            return null;
        });
    }

    private static void escape(MapView view) {
        view.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
    }

    @Test void periodAndSizeAreChosenFromListsAndStayWithTheWindow(@TempDir Path folder) throws Exception {
        MapView view = view(folder);
        HeatMap day = fx(view::map);
        fx(() -> {
            pick(view.period(), Period.MONTH.label());
            pick(view.size(), HeatMap.Size.TURNOVER.label());
            return null;
        });
        await("the map of a month", () -> view.map() != day && view.map().period() == Period.MONTH && view.map().size() == HeatMap.Size.TURNOVER);
        fx(() -> {
            assertNotEquals(day.frame("TECHNOLOGY").orElseThrow().change(), view.map().frame("TECHNOLOGY").orElseThrow().change());
            return null;
        });
        MapView again = window("window");
        await("the choices of before", () -> again.map().period() == Period.MONTH && again.map().size() == HeatMap.Size.TURNOVER);
    }

    @Test void theListOfTheSectorsLeadsToTheMap(@TempDir Path folder) throws Exception {
        MapView view = view(folder);
        fx(() -> {
            view.look(new SectorDesk.Request(DemoMarkets.US, "ENERGY"));
            return null;
        });
        // The map may not hold every company yet; the wish is kept until its sector is there.
        await("the sector that was asked for", () -> "ENERGY".equals(view.zoom()));
        await("another sector", () -> view.map().tree().find("FINANCIALS").filter(row -> !row.stocks().isEmpty()).isPresent());
        fx(() -> {
            // A share is shown within its sector.
            String share = view.map().tree().find("FINANCIALS").orElseThrow().stocks().getFirst().isin();
            view.look(new SectorDesk.Request(DemoMarkets.US, share));
            return null;
        });
        await("the sector of the share", () -> "FINANCIALS".equals(view.zoom()));
        fx(() -> {
            view.look(new SectorDesk.Request(DemoMarkets.US, ""));
            assertNull(view.zoom());
            return null;
        });
    }
}
