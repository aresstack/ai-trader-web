package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.school.Schooling;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.chart.DrawingLayer;
import demo.ui.fx.present.Narrator;
import demo.ui.fx.present.Stagehand;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** Lessons given in the whole program in demo mode, steered with their bar and card as a user does. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LessonInProgramTest {
    @TempDir static Path home;
    private static DemoDesk desk;
    /** Sentences with these words stand until the test lets them go; all others are read in no time. */
    private static final Set<String> HELD = ConcurrentHashMap.newKeySet();

    @BeforeAll static void open() throws Exception {
        System.setProperty("aitrader.speech", "off");
        desk = DemoDesk.open(home);
        player().reading(text -> {
            long since = System.currentTimeMillis();
            return new Narrator.Saying() {
                @Override public boolean over() {
                    return System.currentTimeMillis() - since > 150 && HELD.stream().noneMatch(text::contains);
                }

                @Override public void stop() {
                }
            };
        });
    }

    @AfterEach void endLesson() throws Exception {
        HELD.clear();
        player().running().ifPresent(LessonRun::end);
        await("the lesson is over", () -> player().running().isEmpty());
    }

    @AfterAll static void close() throws Exception {
        if (desk != null) desk.close();
    }

    private static School school() {
        return (School) SchoolHelp.desk().orElseThrow();
    }

    private static LessonPlayer player() throws Exception {
        return (LessonPlayer) onFx(() -> school().player().get());
    }

    private static Node node(String id) throws Exception {
        return onFx(() -> desk.stage().getScene().getRoot().lookup("#" + id));
    }

    private static void press(String id) throws Exception {
        await(id + " is there", () -> node(id) != null);
        onFx(() -> {
            ((ButtonBase) desk.stage().getScene().getRoot().lookup("#" + id)).fire();
            return null;
        });
    }

    /** What the card beside the frame says; empty while there is none. */
    private static String card() throws Exception {
        return onFx(() -> {
            Node text = desk.stage().getScene().getRoot().lookup("#step-card .step-text");
            return text == null ? "" : ((Label) text).getText();
        });
    }

    private static List<String> perspectives() {
        return Stagehand.get().perspectives();
    }

    @Test void theFirstTourFromItsOpeningToTheEnd() throws Exception {
        Stagehand hands = Stagehand.get();
        String mine = hands.open("chart", "Demo Bank AG");
        List<String> before = perspectives();
        HELD.addAll(List.of("Jede Kerze steht", "Hilfslinien"));

        onFx(() -> {
            school().start("programm/erste-schritte");
            return null;
        });
        await("the candle is explained", () -> card().startsWith("Jede Kerze"));
        assertTrue(perspectives().contains("Trading-Schule"));
        assertFalse(hands.isOpen(mine), "the user's windows are elsewhere");
        await("it is drawn", () -> onFx(() -> !passing().isEmpty()));
        desk.shot("lesson-draw.png");
        HELD.remove("Jede Kerze steht");
        await("the volume is shown", () -> card().contains("Hilfslinien"));
        HELD.remove("Hilfslinien");

        await("it is the user's turn", () -> card().startsWith("Jetzt du") && player().running().orElseThrow().status().step() == 5);
        press("lesson-help");
        await("the hint is there", () -> onFx(() -> desk.stage().getScene().getRoot().lookupAll("#step-card .article-note").stream()
                .anyMatch(note -> ((Label) note).getText().contains("ein einfacher Klick") || ((Label) note).getText().contains("Ein einfacher Klick"))));
        desk.shot("lesson-task.png");
        System.err.println("DEBUG before " + hands.window("watchlist") + " " + hands.selected("watchlist", ""));
        System.err.println("DEBUG said " + hands.select("watchlist", "2", ""));
        for (int i = 0; i < 6; i++) {
            Thread.sleep(300);
            System.err.println("DEBUG after " + hands.window("watchlist") + " " + hands.selected(hands.window("watchlist").orElseThrow(), "") + " " + player().running().map(LessonRun::status));
        }
        await("it was noticed", () -> !card().startsWith("Jetzt du"));

        await("the question is asked", () -> onFx(() -> desk.stage().getScene().getRoot().lookupAll("#step-card .answer").size() == 3));
        desk.shot("lesson-question.png");
        HELD.add("Genau. Fallen");
        onFx(() -> {
            desk.stage().getScene().getRoot().lookupAll("#step-card .answer").stream().map(ButtonBase.class::cast)
                    .filter(answer -> answer.getAccessibleText().equals("In der Marktübersicht")).findFirst().orElseThrow().fire();
            return null;
        });
        Thread.sleep(400);
        desk.shot("lesson-answer.png");
        HELD.clear();

        await("the sentence to remember", () -> card().startsWith("Zum Merken"));
        Schooling schooling = school().schooling();
        assertEquals(Schooling.Standing.DONE, schooling.standing(schooling.library().lesson("programm/erste-schritte").orElseThrow()));
        await("the next lesson is offered", () -> node("lesson-next") != null);
        desk.shot("lesson-end.png");
        press("lesson-done");
        await("the lesson is over", () -> player().running().isEmpty());

        assertEquals(before, perspectives());
        assertTrue(hands.isOpen(mine), "back where the user was");
        await("the bar is gone", () -> onFx(() -> !player().bar().isVisible()));
        assertEquals("", card());
        desk.shot("lesson-after.png");
    }

    /** The drawings of the lesson in the charts on screen. */
    private static List<?> passing() {
        return Stagehand.get().window("chart").flatMap(Stagehand.get()::chart).map(HistoricalChartView::drawings).map(DrawingLayer::drawings)
                .orElse(List.of()).stream().filter(DrawingLayer::passing).toList();
    }
}
