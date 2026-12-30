package demo.ui.fx.world;

import demo.ui.fx.world.NewsTicker.Item;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** The headlines along the top of the window: when they run, when they stand, and what a click does. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class NewsTickerTest {
    private final List<String> opened = new CopyOnWriteArrayList<>();
    private final List<String> coming = new CopyOnWriteArrayList<>();
    private NewsTicker ticker;
    private Stage stage;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        fx(() -> {
            ticker = new NewsTicker(opened::add, items -> items.forEach(item -> coming.add(item.key())));
            BorderPane root = new BorderPane();
            root.setTop(ticker);
            stage = new Stage();
            stage.setScene(new Scene(root, 600, 200));
            stage.show();
            return null;
        });
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            ticker.close();
            stage.close();
            return null;
        });
    }

    private static List<Item> items(int from, int count) {
        return IntStream.range(from, from + count).mapToObj(number -> new Item("k" + number, "07:1" + number % 10, "China",
                "Schlagzeile Nummer " + number + " mit einigen Worten", "Quelle " + number)).toList();
    }

    @Test void whatFitsStandsStillAndEveryHeadlineIsThereOnce() throws Exception {
        show("a", items(1, 1));
        Thread.sleep(400);
        assertEquals(List.of("Schlagzeile Nummer 1 mit einigen Worten"), fx(ticker::shown));
        assertFalse(fx(ticker::moves));
        assertEquals(0, fx(ticker::shifted));
    }

    @Test void moreThanFitsRunsOneAfterTheOtherAndStopsUnderTheMouse() throws Exception {
        show("a", items(1, 6));
        double early = await(() -> ticker.shifted() > 0 ? ticker.shifted() : null);
        double later = await(() -> ticker.shifted() > early + 5 ? ticker.shifted() : null);
        assertTrue(later > early);
        List<String> shown = fx(ticker::shown);
        assertEquals(shown.size(), new HashSet<>(shown).size(), "no headline twice at the same time: " + shown);
        assertTrue(coming.contains("k6"), "what comes next is told in time: " + coming);

        mouse(ticker, MouseEvent.MOUSE_ENTERED);
        double held = fx(ticker::shifted);
        Thread.sleep(300);
        assertEquals(held, fx(ticker::shifted), "it stands while the mouse is on it");
        mouse(ticker, MouseEvent.MOUSE_EXITED);
        await(() -> ticker.shifted() != held ? true : null);
    }

    @Test void newHeadlinesJoinWithoutTakingAwayWhatIsBeingRead() throws Exception {
        show("a", items(1, 6));
        await(() -> ticker.shifted() > 3 ? true : null);
        List<String> before = fx(ticker::shown);
        List<Item> more = new ArrayList<>(items(7, 1));
        more.addAll(items(1, 6));
        show("a", more);
        assertEquals(before, fx(ticker::shown).subList(0, before.size()), "what stands there stays");
        assertTrue(coming.contains("k7"), "and the new one comes next: " + coming);
        // Another country is another question: its headlines are there at once.
        show("b", items(20, 6));
        assertEquals("Schlagzeile Nummer 20 mit einigen Worten", await(() -> ticker.shown().isEmpty() ? null : ticker.shown().get(0)));
    }

    @Test void aClickOpensAndWithoutHeadlinesItSaysSo() throws Exception {
        show("a", items(1, 6));
        await(() -> ticker.shown().isEmpty() ? null : true);
        fx(() -> {
            ticker.click(0);
            return null;
        });
        assertEquals(List.of("k1"), opened);
        show("b", List.of());
        assertTrue(fx(ticker::shown).isEmpty());
        assertEquals("Keine Meldungen zu dieser Auswahl", fx(ticker::quiet));
    }

    @Test void nothingRunsBehindAnotherWindowOfTheProgram() throws Exception {
        fx(() -> {
            // As on the desk: two windows of the program in one area, the second one over the first.
            Pane area = new Pane();
            ((BorderPane) stage.getScene().getRoot()).setTop(null);
            demo.ui.fx.window.DockWidget below = new demo.ui.fx.window.DockWidget("Weltlage", new StackPane(ticker));
            demo.ui.fx.window.DockWidget above = new demo.ui.fx.window.DockWidget("Chart", new StackPane());
            area.getChildren().addAll(below, above);
            below.resizeRelocate(0, 0, 500, 160);
            above.resizeRelocate(0, 0, 590, 190);
            above.setVisible(false);
            ((BorderPane) stage.getScene().getRoot()).setCenter(area);
            return null;
        });
        show("a", items(1, 6));
        await(() -> ticker.shifted() > 3 ? true : null);
        fx(() -> {
            ((Pane) ((BorderPane) stage.getScene().getRoot()).getCenter()).getChildren().get(1).setVisible(true);
            return null;
        });
        // It looks once a second whether somebody can see it.
        Thread.sleep(1300);
        double covered = fx(ticker::shifted);
        Thread.sleep(300);
        assertEquals(covered, fx(ticker::shifted), "covered");
        fx(() -> {
            ((Pane) ((BorderPane) stage.getScene().getRoot()).getCenter()).getChildren().get(1).setVisible(false);
            return null;
        });
        await(() -> ticker.shifted() != covered ? true : null);
    }

    private void show(String subject, List<Item> items) throws Exception {
        fx(() -> {
            ticker.show(subject, items, "Keine Meldungen zu dieser Auswahl");
            return null;
        });
    }

    private static void mouse(Node target, EventType<MouseEvent> type) throws Exception {
        fx(() -> {
            Event.fireEvent(target, new MouseEvent(type, 3, 3, 3, 3, MouseButton.NONE, 0,
                    false, false, false, false, false, false, false, false, false, false, null));
            return null;
        });
    }

    /** Waits until there is an answer. */
    private static <T> T await(Callable<T> question) throws Exception {
        for (int round = 0; round < 100; round++) {
            T answer = fx(question);
            if (answer != null) return answer;
            Thread.sleep(50);
        }
        return fail("no answer within five seconds");
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
