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
import com.aresstack.aitrader.domain.replay.ReplayRecord;
import com.aresstack.aitrader.domain.replay.ReplayResult;
import com.aresstack.aitrader.domain.replay.ReplayReveal;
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
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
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
import java.time.Instant;
import java.time.LocalDate;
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
    /** What is left for the exercise among other windows, down to a school docked at the side of a screen of 1366 by 768. */
    private static final double[][] SMALL = {{1080, 700}, {740, 370}, {700, 470}, {520, 560}, {415, 365}};
    /** What goes into every case, in euros. */
    private double amount = 2_000;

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
                    () -> ReplayCosts.USUAL.withAmount(amount), Clock.systemUTC(), worker, Platform::runLater);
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
        List<String> figures = figures();
        assertTrue(says("Aktie") && says("Schein"), "what a warrant would do stands beside the share");
        for (Runnable step : List.<Runnable>of(() -> robot.mouseMove(at), () -> robot.mousePress(MouseButton.PRIMARY), () -> robot.mouseMove(at.add(0, -14)),
                () -> robot.mouseMove(at.add(0, -30)))) {
            onFx(() -> {
                step.run();
                return null;
            });
            Thread.sleep(60);
        }
        await("the figures follow the line while the mouse holds it", () -> !figures().equals(figures));
        assertEquals(before, seen().stop(), 1e-9, "and nothing is changed yet");
        List<String> held = figures();
        onFx(() -> {
            robot.mouseRelease(MouseButton.PRIMARY);
            return null;
        });
        await("the stop follows the mouse", () -> seen().stop() > before + 0.3);
        assertEquals(held, figures(), "they were right before it was let go");
        onFx(() -> {
            main().fire();
            return null;
        });
        ReplaySnapshot played = seen();
        assertTrue(played.over(), "with the stop in place the days run by themselves");
        if (played.reveal().result().exitDay() > 1) {
            assertFalse(says(played.reveal().verdict()) || says(played.reveal().name()), "not before the picture has come to that day");
        }
        awaitEnd();
        assertTrue(says(played.reveal().verdict()) && says(played.reveal().name()));
        // Somebody who never buys warrants is not told about them.
        onFx(() -> {
            view.side().setWarrants(false);
            desk.next();
            return null;
        });
        awaitCase();
        assertFalse(says("Schein"));
        assertTrue(says("Stopp"));
    }

    /** What the grid beside the picture says right now. */
    private List<String> figures() throws Exception {
        return onFx(() -> view.node().lookupAll(".replay-figures .figure").stream().map(node -> ((Labeled) node).getText()).toList());
    }

    @Test void oneOfThreeWarrantsIsTakenAndTheRaceTellsWhichOneFits() throws Exception {
        start(1080, 700, Theme.METAL);
        open(ReplayExercise.WARRANT.id(), 0);
        ReplaySnapshot asked = seen();
        assertTrue(says("Welcher Schein passt?") && says("Restlaufzeit") && says("Omega"));
        assertEquals(3, onFx(() -> view.node().lookupAll(".replay-offer").size()));
        type("k");
        press(KeyCode.SPACE);
        type("d");
        assertFalse(seen().over(), "there is no share to buy and no day to wait for");
        assertTrue(onFx(() -> view.picture().area(ReplayChart.Place.STRIKES).isPresent()), "the strikes lie in the picture");
        ReplayOffers offers = onFx(() -> (ReplayOffers) view.node().lookup(".replay-offers"));
        onFx(() -> {
            offers.column("b").fire();
            return null;
        });
        ReplaySnapshot played = seen();
        ReplayReveal reveal = played.reveal();
        assertEquals("b", played.chosen());
        assertEquals(asked.offers(), played.offers());
        assertFalse(says(reveal.verdict()) || says(reveal.name()), "first the race");
        assertEquals(0, flaws());
        await("the lines run", () -> onFx(() -> view.picture().until() > 2));
        // The rest of the way at once; a second press just after it is no "Weiter".
        Thread.sleep(500);
        onFx(() -> {
            main().fire();
            main().fire();
            return null;
        });
        assertSame(reveal, seen().reveal());
        assertEquals(played.days(), onFx(() -> view.picture().until()));
        assertTrue(says(reveal.verdict()) && says(reveal.name()));
        assertTrue(flaws() >= 2, "what spoke against the two others stands out");
        awaitEnd();
        type("a");
        press(KeyCode.ENTER);
        awaitCase();
        type("c");
        assertEquals("c", seen().chosen(), "the letter of a column takes it, too");
    }

    private long flaws() throws Exception {
        return onFx(() -> view.node().lookupAll(".replay-offer-figure").stream()
                .filter(node -> node.getPseudoClassStates().contains(javafx.css.PseudoClass.getPseudoClass("flaw"))).count());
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
        for (double[] size : SMALL) {
            size(size);
            shot("replay-dark-" + (int) size[0] + "-7-round");
            assertTrue(onFx(() -> {
                Node next = view.node().lookupAll(".replay-main").stream().filter(node -> node.getScene() != null && node != main() && node.isVisible()).findFirst().orElseThrow();
                return view.node().sceneToLocal(next.localToScene(next.getLayoutBounds())).getMaxY() < size[1];
            }), "one sees at once how to go on");
        }
        size(SMALL[0]);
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

    /** Nine cases of the falling knife, most of them sold too early. */
    private static List<ReplayRecord> soldTooEarly() {
        List<ReplayRecord> records = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            double after = i < 7 ? 9 : -3;
            records.add(new ReplayRecord(ReplayExercise.FALLING_KNIFE, 1, Instant.parse("2026-03-02T19:30:00Z").plusSeconds(60 * i), "DEMO-ALT-" + i, "Erfundene Werke " + i,
                    LocalDate.of(2019, 5, 6).plusDays(i), new ReplayResult(ReplayResult.Ending.SOLD, 6, 1, 0, 100, 3, 106.3, 11, 2, true, 0.5, 7, after, 2, false)));
        }
        return records;
    }

    @Test void aWeaknessLeadsToTheExerciseThatHelps() throws Exception {
        new ReplayFiles(folder).save(soldTooEarly());
        start(1080, 700, Theme.DARK);
        open(null, 0);
        assertTrue(says("Du verkaufst oft zu früh: Nach 7 von 9 Verkäufen stieg der Kurs weiter"));
        assertFalse(says("Lektion"), "there is no school here that could give one");
        shot("replay-weakness-start");
        link("Üben");
        awaitCase();
        assertEquals(ReplayExercise.SELLING, seen().exercise());

        // The page after ten cases leads there as well, and leaves out what "Weiter" does anyway.
        open(ReplayExercise.FALLING_KNIFE.id(), 0);
        assertTrue(says("Fall 10 von 10"));
        type("ü");
        awaitEnd();
        press(KeyCode.ENTER);
        assertTrue(says("von 10 richtig") && says("Du verkaufst oft zu früh"));
        shot("replay-weakness-round");
        link("Üben");
        awaitCase();
        assertEquals(ReplayExercise.SELLING, seen().exercise());
    }

    /** Presses a link on the page. */
    private void link(String text) throws Exception {
        onFx(() -> {
            view.node().lookupAll(".replay-links .hyperlink").stream().map(Hyperlink.class::cast).filter(link -> link.getText().equals(text)).findFirst()
                    .orElseThrow(() -> new AssertionError("no link " + text)).fire();
            return null;
        });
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

    @Test void whatAnAdvisorStartsIsSeenAtOnce() throws Exception {
        // Whoever has switched the turnover off does not find it there again.
        new ReplayFiles(folder).save(new ReplayFiles.Look(List.of(), true));
        start(900, 600, Theme.DARK);
        open(ReplayExercise.TREND.id(), 0);
        await("the user's own look", () -> onFx(() -> !view.picture().chart().showVolume()));
        type("1");
        awaitEnd();
        press(KeyCode.ENTER);
        awaitCase();
        // While the user looks at the first case once more an advisor starts another exercise.
        onFx(() -> {
            view.node().lookupAll(".place").stream().filter(place -> place.getOnMouseClicked() != null).findFirst().orElseThrow().getOnMouseClicked().handle(null);
            return null;
        });
        assertTrue(onFx(() -> view.picture().seen().over()));
        onFx(() -> {
            exercises.choose(ReplayExercise.STOP.id());
            return null;
        });
        await("the new exercise", () -> onFx(() -> view.picture().seen() != null && view.picture().seen().exercise() == ReplayExercise.STOP));
        assertEquals("Kaufen", onFx(() -> main().getText()));
    }

    /** Pictures for looking at, and nothing that cannot be read in any of them. */
    @Test void everythingCanBeReadInEverySize() throws Exception {
        // Results of four and five digits: the longest anybody is likely to see.
        amount = 40_000;
        start(1080, 700, Theme.DARK);
        for (Theme theme : Theme.values()) {
            // What fits in one theme fits in the other; the second one is only looked at.
            onFx(() -> {
                ThemeManager.get().preview(theme);
                return null;
            });
            for (double[] size : theme.dark() ? SMALL : new double[][] {{1080, 700}}) {
                size(size);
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
                    return null;
                });
                open(ReplayExercise.WARRANT.id(), 0);
                shot(name + "4-warrants");
                type("1");
                awaitEnd();
                shot(name + "5-raced");
                onFx(() -> {
                    desk.next();
                    desk.open(null);
                    return null;
                });
                shot(name + "6-start");
            }
        }
    }

    /** The screen answers later than the stage: only then is what the window shows laid out for its new size. */
    private void size(double[] size) throws Exception {
        onFx(() -> {
            stage.setWidth(size[0]);
            stage.setHeight(size[1]);
            return null;
        });
        await("the window has its size", () -> onFx(() -> Math.abs(stage.getScene().getWidth() - size[0]) < 50 && Math.abs(stage.getScene().getHeight() - size[1]) < 50));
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
                for (Node around = label.getParent(); around != null; around = around.getParent()) {
                    if (!(around instanceof ScrollPane) && around != view.node()) continue;
                    double end = around.sceneToLocal(label.localToScene(label.getLayoutBounds())).getMaxX();
                    double room = around.getLayoutBounds().getWidth();
                    assertTrue(end <= room + 1, () -> name + ": reaches out of its place: " + label.getText());
                    break;
                }
                return null;
            });
        }
    }
}
