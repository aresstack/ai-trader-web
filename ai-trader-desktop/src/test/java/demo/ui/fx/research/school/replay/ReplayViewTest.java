package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.analysis.replay.PatternCases;
import com.aresstack.aitrader.application.replay.CaseFinder;
import com.aresstack.aitrader.application.replay.InventedCourses;
import com.aresstack.aitrader.application.replay.ReplayDesk;
import com.aresstack.aitrader.application.replay.ReplayLibrary;
import com.aresstack.aitrader.application.replay.RoundMaker;
import com.aresstack.aitrader.domain.replay.ReplayCosts;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The exercises on old prices as a user plays them: tiles, keys, a line dragged with the mouse, ten cases and what they say. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ReplayViewTest {
    @TempDir Path folder;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicInteger finished = new AtomicInteger();
    private ReplayDesk desk;
    private ReplayExercises exercises;
    private ReplayView view;
    private Stage stage;

    /** The exercises on invented courses; the same cases in every run. */
    private void start(double width, double height, Theme theme) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test of this JVM started the toolkit.
        }
        ReplayLibrary none = new ReplayLibrary() {
            @Override public List<Entry> entries() {
                return List.of();
            }

            @Override public Optional<ReplayCourse> course(Entry entry) {
                return Optional.empty();
            }
        };
        List<CaseFinder> finders = new ArrayList<>(CaseFinder.basic());
        finders.add(new PatternCases());
        ReplayFiles files = new ReplayFiles(folder);
        onFx(() -> {
            ThemeManager.get().preview(theme);
            desk = new ReplayDesk(new RoundMaker(none, new InventedCourses(ReplayCast.bundled()), finders, new Random(5)), files,
                    () -> ReplayCosts.USUAL.withAmount(2_000), Clock.systemUTC(), worker, Platform::runLater);
            exercises = new ReplayExercises(desk, files, worker, () -> { });
            stage = new Stage();
            Scene scene = new Scene(new StackPane(), width, height);
            ThemeManager.get().style(scene);
            stage.setScene(scene);
            stage.show();
            return null;
        });
    }

    private void open(String exercise, int cases) throws Exception {
        onFx(() -> {
            if (view != null) view.close();
            view = (ReplayView) exercises.open(exercise, cases, null, null, finished::incrementAndGet);
            ((StackPane) stage.getScene().getRoot()).getChildren().setAll(view.node());
            return null;
        });
        await("the results are read", () -> onFx(desk::loaded));
        if (exercise != null) awaitCase();
    }

    private void awaitCase() throws Exception {
        await("a case", () -> onFx(() -> desk.table().snapshot() != null && !desk.table().snapshot().over()));
        onFx(() -> null);
    }

    /** Until the picture of a finished case stands still, and a moment longer: a second click right then is no "Weiter". */
    private void awaitEnd() throws Exception {
        await("the days run to the end", () -> onFx(() -> view.still() && view.picture().until() == desk.table().snapshot().days()));
        Thread.sleep(500);
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            if (view != null) view.close();
            if (stage != null) stage.close();
            desk.close();
            return null;
        });
        worker.shutdown();
    }

    private ReplaySnapshot seen() throws Exception {
        return onFx(() -> desk.table().snapshot());
    }

    private void press(KeyCode key) throws Exception {
        onFx(() -> {
            Event.fireEvent(view.node(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, false, false, false));
            return null;
        });
    }

    private void type(String key) throws Exception {
        onFx(() -> {
            Event.fireEvent(view.node(), new KeyEvent(KeyEvent.KEY_TYPED, key, key, KeyCode.UNDEFINED, false, false, false, false));
            return null;
        });
    }

    private List<Labeled> labels() throws Exception {
        return onFx(() -> {
            List<Labeled> found = new ArrayList<>();
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            collect(view.node(), found);
            return found;
        });
    }

    private static void collect(Node node, List<Labeled> found) {
        if (!node.isVisible()) return;
        if (node instanceof Labeled labeled) found.add(labeled);
        if (node instanceof Parent parent) parent.getChildrenUnmodifiable().forEach(child -> collect(child, found));
    }

    private boolean says(String text) throws Exception {
        for (Labeled label : labels()) if (label.getText() != null && label.getText().contains(text)) return true;
        return false;
    }

    private Button main() {
        return view.side().mainButton();
    }

    @Test void aTileLeadsToACaseThatIsPlayedWithTheKeyboard() throws Exception {
        start(1080, 700, Theme.DARK);
        open(null, 0);
        assertTrue(says("Name und Datum sind verdeckt"), "whoever is new is told once what this is");
        onFx(() -> {
            view.startPage().tile(ReplayExercise.FALLING_KNIFE).fire();
            return null;
        });
        awaitCase();
        assertEquals("Kaufen", onFx(() -> main().getText()));
        assertTrue(says("Fall 1 von 10"));
        type("k");
        assertEquals("Verkaufen", onFx(() -> main().getText()));
        for (int i = 0; i < 3; i++) press(KeyCode.SPACE);
        assertEquals(3, seen().today());
        assertTrue(says("Tag 3 von 40"));
        type("v");
        assertTrue(seen().over());
        String name = seen().reveal().name();
        assertTrue(says(name) && says(seen().reveal().verdict()), "sold today, so there is nothing to wait for");
        awaitEnd();
        press(KeyCode.ENTER);
        awaitCase();
        assertFalse(says(name));
        assertTrue(says("Fall 2 von 10"));
        onFx(() -> null);
        worker.submit(() -> { }).get();
        assertEquals(1, new ReplayFiles(folder).load().size(), "the result is kept");
        // The welcome was for the first time only.
        open(null, 0);
        onFx(() -> {
            desk.open(null);
            return null;
        });
        assertFalse(says("Name und Datum sind verdeckt"));
    }

    @Test void aStopIsDraggedAndNothingIsToldBeforeThePictureGetsThere() throws Exception {
        start(1080, 700, Theme.METAL);
        open(ReplayExercise.STOP.id(), 0);
        double before = seen().stop();
        await("the line of the stop", () -> onFx(() -> view.picture().area(ReplayChart.Place.STOP).isPresent()));
        Bounds tag = onFx(() -> view.picture().localToScreen(view.picture().area(ReplayChart.Place.STOP).orElseThrow()));
        Point2D at = new Point2D(tag.getCenterX(), tag.getCenterY());
        Robot robot = onFx(Robot::new);
        for (Runnable step : List.<Runnable>of(() -> robot.mouseMove(at), () -> robot.mousePress(MouseButton.PRIMARY), () -> robot.mouseMove(at.add(0, -14)),
                () -> robot.mouseMove(at.add(0, -30)), () -> robot.mouseRelease(MouseButton.PRIMARY))) {
            onFx(() -> {
                step.run();
                return null;
            });
            Thread.sleep(60);
        }
        await("the stop follows the mouse", () -> seen().stop() > before + 0.3);
        onFx(() -> {
            main().fire();
            return null;
        });
        ReplaySnapshot played = seen();
        assertTrue(played.over(), "with the stop in place the days run by themselves");
        if (played.reveal().result().exitDay() > 1) {
            assertTrue(onFx(() -> main().isDisabled()));
            assertFalse(says(played.reveal().verdict()) || says(played.reveal().name()), "not before the picture has come to that day");
        }
        awaitEnd();
        assertTrue(says(played.reveal().verdict()) && says(played.reveal().name()));
        assertFalse(onFx(() -> main().isDisabled()));
    }

    @Test void tenCasesEndWithWhatTheySayAndEveryOneCanBeSeenAgain() throws Exception {
        start(1080, 700, Theme.DARK);
        open(ReplayExercise.TREND.id(), 0);
        for (int i = 0; i < 9; i++) {
            awaitCase();
            type("" + (1 + i % 3));
            assertTrue(seen().over());
            onFx(() -> {
                desk.next();
                return null;
            });
        }
        awaitCase();
        assertTrue(says("Fall 10 von 10"));
        type("2");
        String last = seen().reveal().name();
        awaitEnd();
        assertEquals("Auswertung", onFx(() -> main().getText()));
        press(KeyCode.ENTER);
        long right = onFx(() -> desk.table().played().stream().filter(record -> record.result().right()).count());
        assertTrue(says(right + " von 10 richtig"));
        assertTrue(says(last));
        // The last one again, and back.
        onFx(() -> {
            List<Node> cases = new ArrayList<>(view.node().lookupAll(".replay-case"));
            Node chosen = cases.get(cases.size() - 1);
            chosen.getOnMouseClicked().handle(null);
            return null;
        });
        assertTrue(says("Fall 10 von 10") && says(last));
        onFx(() -> {
            main().fire();
            return null;
        });
        assertTrue(says(right + " von 10 richtig"));
        press(KeyCode.ENTER);
        awaitCase();
        assertEquals(2, onFx(() -> desk.table().round()));
    }

    @Test void aLessonPlaysItsCasesAndGoesOn() throws Exception {
        start(900, 600, Theme.METAL);
        open(ReplayExercise.TREND.id(), 2);
        assertTrue(says("Fall 1 von 2"));
        for (int i = 0; i < 2; i++) {
            awaitCase();
            type("1");
            awaitEnd();
            assertEquals("Weiter", onFx(() -> main().getText()));
            press(KeyCode.ENTER);
        }
        assertEquals(1, finished.get());
        onFx(() -> {
            view.close();
            return null;
        });
        assertNull(onFx(() -> desk.table().exercise()), "the exercises begin at their start page afterwards");
    }

    @Test void aCaseLeftInTheMiddleIsThereAgain() throws Exception {
        start(900, 600, Theme.DARK);
        open(null, 0);
        onFx(() -> {
            exercises.choose(ReplayExercise.BREAKOUT.id());
            return null;
        });
        awaitCase();
        press(KeyCode.SPACE);
        List<?> bars = seen().bars();
        open(null, 0);
        assertTrue(says("Tag 1 von 40"));
        assertEquals(bars, seen().bars());
    }

    /** Pictures for looking at, and nothing that cannot be read in any of them. */
    @Test void everythingCanBeReadInEverySize() throws Exception {
        start(1080, 700, Theme.DARK);
        for (Theme theme : Theme.values()) {
            for (double[] size : new double[][] {{1080, 700}, {700, 470}, {520, 560}}) {
                onFx(() -> {
                    ThemeManager.get().preview(theme);
                    stage.setWidth(size[0]);
                    stage.setHeight(size[1]);
                    return null;
                });
                String name = "replay-" + theme.name().toLowerCase(Locale.ROOT) + "-" + (int) size[0] + "-";
                open(ReplayExercise.FALLING_KNIFE.id(), 0);
                shot(name + "1-asked");
                onFx(() -> {
                    desk.buy();
                    for (int i = 0; i < 5; i++) desk.day();
                    return null;
                });
                shot(name + "2-held");
                if (!seen().over()) type("v");
                awaitEnd();
                shot(name + "3-over");
                onFx(() -> {
                    desk.next();
                    desk.open(null);
                    return null;
                });
                shot(name + "4-start");
            }
        }
    }

    private void shot(String name) throws Exception {
        Thread.sleep(200);
        onFx(() -> {
            UiPreview.write(stage.getScene().getRoot(), name + ".png");
            return null;
        });
        for (Labeled label : labels()) {
            if (label.getText() == null || label.getText().isEmpty() || label.isWrapText() || label.getContentDisplay() == ContentDisplay.GRAPHIC_ONLY) continue;
            onFx(() -> {
                assertTrue(label.getWidth() + 1 >= label.prefWidth(-1), () -> name + ": cut off: " + label.getText());
                return null;
            });
        }
    }
}
