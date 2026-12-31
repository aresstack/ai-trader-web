package demo.ui.fx.shell;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import demo.ui.fx.UiPreview;
import demo.ui.fx.header.FxMarketFacts;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The search in the title bar: small until the user presses on it, growing to the left without moving anything
 * else, as wide as the user dragged it; and a title bar that keeps clock and window buttons in every width.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TitleBarSearchTest {
    @TempDir Path home;

    private final Preferences store = Preferences.userRoot().node("aitrader-test-title-bar-" + System.nanoTime());
    private final SearchFieldWidth widths = new SearchFieldWidth(store);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Perspectives perspectives;
    private TitleBar bar;
    private GlobalSearch search;
    private TextField field;
    private Region box;
    private Node grip;
    private VBox panels;
    private Stage stage;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), null, null, List::of);
        perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        perspectives.load();
        ListingPreference first = ListingPreference.first();
        WorkspaceCommandBus bus = new WorkspaceCommandBus(perspectives, overview, first, null, null, worker);
        fx(() -> {
            DesktopContext context = new DesktopContext(overview, null, null, null, null, null, first, worker);
            FxPerspectives tabs = new FxPerspectives(perspectives, bus);
            search = new GlobalSearch(context, tabs, widths);
            bar = new TitleBar(button("icon-button"), new PerspectiveTabs(tabs), search,
                    new FxMarketFacts(() -> null, overview, null, worker), clock(), button("win-btn"), button("win-btn"), button("win-btn"));
            panels = new VBox(new Button("Erstes Fenster"), new Button("Zweites Fenster"));
            // The order of the main window: the title bar is the first part of it.
            BorderPane root = new BorderPane();
            root.setTop(bar);
            root.setCenter(panels);
            stage = new Stage();
            stage.setScene(new Scene(root, 1900, 300));
            demo.ui.fx.theme.ThemeManager.get().style(stage.getScene());
            stage.show();
            field = (TextField) bar.lookup("#global-search");
            box = (Region) field.getParent();
            grip = search.getChildrenUnmodifiable().getLast();
            return null;
        });
        rest();
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            stage.close();
            return null;
        });
        perspectives.close();
        worker.shutdownNow();
        store.removeNode();
    }

    @Test void itStartsSmallWithoutTheFocus() throws Exception {
        assertSame(bar, fx(() -> stage.getScene().getFocusOwner()), "the bar takes the focus JavaFX hands out at the start");
        assertEquals(SearchFieldWidth.DEFAULT_RESTING, width(), 1);
        double tabs = fx(() -> place(bar.lookup(".perspective-tab")).getMinX());
        assertTrue(tabs < 60, "the tabs begin on the left: " + tabs);
        assertTrue(fx(() -> place(box).getMinX()) > 900, "the search stands on the right");
    }

    @Test void aPressGrowsItToTheLeftAndNothingElseMoves() throws Exception {
        List<Double> before = fx(this::others);
        double right = fx(() -> place(box).getMaxX());
        fire(field, MouseEvent.MOUSE_PRESSED, 0, 1);
        rest();
        assertEquals(SearchFieldWidth.DEFAULT_RESTING, width(), 1, "nothing slides away under the pressed mouse");
        fire(field, MouseEvent.MOUSE_RELEASED, 0, 1);
        rest();
        assertEquals(SearchFieldWidth.DEFAULT_GROWN, width(), 1);
        assertEquals(right, fx(() -> place(box).getMaxX()), 0.01);
        assertEquals(before, fx(this::others), "tabs, figures, clock and buttons stay where they are");
        assertTrue(fx(() -> box.getPseudoClassStates().toString()).contains("contains-focus") || !fx(stage::isFocused), "the use shows");
        fx(() -> { UiPreview.write(bar, "title-bar-search-grown.png"); return null; });

        // The bar itself takes a press without taking the focus; the use ends all the same.
        fire(bar, MouseEvent.MOUSE_PRESSED, 0, 1);
        rest();
        assertEquals(SearchFieldWidth.DEFAULT_RESTING, width(), 1);
        assertNotSame(field, fx(() -> stage.getScene().getFocusOwner()));

        fx(() -> { search.activate(); return null; });
        rest();
        assertEquals(SearchFieldWidth.DEFAULT_GROWN, width(), 1, "the shortcut begins its use as well");
        assertEquals(before, fx(this::others));
    }

    @Test void aFocusThatIsHandedOnNeverOpensIt() throws Exception {
        for (Node window : List.copyOf(panels.getChildren())) {
            fx(() -> { window.requestFocus(); return null; });
            rest();
            fx(() -> panels.getChildren().remove(window));
            rest();
            assertNotSame(field, fx(() -> stage.getScene().getFocusOwner()), "after the focused window closed");
            assertEquals(SearchFieldWidth.DEFAULT_RESTING, width(), 1);
        }
    }

    @Test void theLeftEdgeIsDraggedAndTheWidthIsKept() throws Exception {
        assertEquals(Cursor.H_RESIZE, fx(() -> grip.getCursor()));
        drag(-90);
        assertEquals(270, width(), 1);
        assertEquals(270, new SearchFieldWidth(store).resting(), 1, "kept for the next start");
        fx(() -> { search.activate(); return null; });
        rest();
        drag(-60);
        assertEquals(480, width(), 1, "in use it is the other width that is dragged");
        assertEquals(480, new SearchFieldWidth(store).grown(), 1);
        drag(2000);
        assertEquals(270, width(), 1, "in use it does not get smaller than at rest");
        fire(bar, MouseEvent.MOUSE_PRESSED, 0, 1);
        rest();
        List<Double> tabs = fx(this::others);
        drag(-5000);
        double widest = width();
        assertTrue(widest > 480 && widest < fx(() -> bar.getWidth()) / 2, "as far as the tabs let it: " + widest);
        assertEquals(tabs.getLast(), fx(this::others).getLast(), "clock and buttons stay");
        drag(5000);
        assertEquals(SearchFieldWidth.LEAST, width(), 1);
        fire(grip, MouseEvent.MOUSE_CLICKED, 0, 2);
        rest();
        assertEquals(SearchFieldWidth.DEFAULT_RESTING, width(), 1, "a double click brings the default back");
        assertEquals(SearchFieldWidth.DEFAULT_RESTING, new SearchFieldWidth(store).resting(), 1);
    }

    @Test void withoutGrowingTheWidthIsFixed() throws Exception {
        fx(() -> { widths.setGrows(false); search.activate(); return null; });
        rest();
        assertSame(field, fx(() -> stage.getScene().getFocusOwner()));
        assertEquals(SearchFieldWidth.DEFAULT_RESTING, width(), 1);
        drag(-40);
        assertEquals(220, width(), 1);
        fx(() -> { widths.setGrows(true); return null; });
        rest();
        assertEquals(SearchFieldWidth.DEFAULT_GROWN, width(), 1, "the setting holds at once");
    }

    @Test void clockAndButtonsStayInEveryWidth() throws Exception {
        fx(() -> { widths.setResting(300); return null; });
        double fromTheRight = 0;
        double shown = 0;
        for (int window = 1900; window >= 700; window -= 100) {
            int width = window;
            fx(() -> { stage.setWidth(width); return null; });
            rest();
            List<double[]> parts = fx(this::parts);
            double bars = fx(() -> bar.getWidth());
            double end = 0;
            for (double[] part : parts) {
                assertTrue(part[0] >= end - 0.5, "nothing overlaps at " + width + ": " + part[0] + " after " + end);
                end = part[1];
            }
            assertTrue(end <= bars, "the last button lies inside at " + width);
            if (fromTheRight == 0) fromTheRight = bars - end;
            assertEquals(fromTheRight, bars - end, 0.01, "the buttons hold on to the right edge at " + width);
            shown = width();
            assertTrue(shown <= 300.01 && shown >= SearchFieldWidth.LEAST - 0.01, "the search at " + width + ": " + shown);
        }
        assertTrue(shown < 300, "a narrow window shows less of the search");
        fx(() -> { stage.setWidth(1900); return null; });
        rest();
        assertEquals(300, width(), 1, "the chosen width comes back with the room");
    }

    /** From, to of everything visible in the bar, from left to right; tabs as far as they are not cut off. */
    private List<double[]> parts() {
        List<double[]> parts = new ArrayList<>();
        for (Node node : bar.getChildrenUnmodifiable()) {
            if (!node.isVisible() || !node.isManaged()) continue;
            Bounds place = node.localToParent(node.getClip() == null ? node.getLayoutBounds() : node.getClip().getLayoutBounds());
            parts.add(new double[]{place.getMinX(), place.getMaxX()});
        }
        return parts;
    }

    /** Where every tab, figure and button begins. */
    private List<Double> others() {
        List<Double> places = new ArrayList<>();
        for (Node tab : bar.lookupAll(".perspective-tab")) places.add(place(tab).getMinX());
        for (Node node : bar.getChildrenUnmodifiable()) if (node.isManaged() && node != search) places.add(place(node).getMinX());
        return places;
    }

    private void drag(double by) throws Exception {
        fire(grip, MouseEvent.MOUSE_PRESSED, 0, 1);
        for (int step = 1; step <= 4; step++) fire(grip, MouseEvent.MOUSE_DRAGGED, by * step / 4, 1);
        fire(grip, MouseEvent.MOUSE_RELEASED, by, 1);
        rest();
    }

    /** A mouse event in the middle of the node, moved by some pixels from where the node was at the start. */
    private void fire(Node node, EventType<MouseEvent> type, double by, int clicks) throws Exception {
        fx(() -> {
            if (type != MouseEvent.MOUSE_DRAGGED && by == 0) from = node.localToScreen(node.getLayoutBounds()).getCenterX();
            double y = node.localToScreen(node.getLayoutBounds()).getCenterY();
            boolean down = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
            Event.fireEvent(node, new MouseEvent(type, 0, 0, from + by, y, MouseButton.PRIMARY, clicks,
                    false, false, false, false, down, false, false, false, false, by == 0, null));
            return null;
        });
    }

    private double from;

    private double width() throws Exception {
        return fx(() -> box.getWidth());
    }

    private static Bounds place(Node node) {
        return node.localToScene(node.getLayoutBounds());
    }

    private static Button button(String style) {
        Button button = new Button();
        button.getStyleClass().add(style);
        button.setFocusTraversable(false);
        return button;
    }

    private static Region clock() {
        Region clock = new Region();
        clock.setPrefSize(38, 38);
        return clock;
    }

    /** Longer than the field takes to grow. */
    private static void rest() throws Exception {
        Thread.sleep(350);
        fx(() -> null);
    }

    private static <T> T fx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
