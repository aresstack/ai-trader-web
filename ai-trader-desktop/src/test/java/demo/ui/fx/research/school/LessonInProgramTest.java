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
import java.util.function.Function;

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
        List<String> text = onCard(".step-text", node -> ((Label) node).getText());
        return text.isEmpty() ? "" : text.get(0);
    }

    /** Something of everything on the card with this style class. Looked up in the card: over the whole window it takes minutes. */
    private static <T> List<T> onCard(String styleClass, Function<Node, T> what) throws Exception {
        return onFx(() -> {
            Node card = desk.stage().getScene().getRoot().lookup("#step-card");
            return card == null ? List.of() : card.lookupAll(styleClass).stream().map(what).toList();
        });
    }

    private static void answer(String choice) throws Exception {
        List<ButtonBase> answers = onCard(".answer", ButtonBase.class::cast);
        onFx(() -> {
            answers.stream().filter(answer -> choice.equals(answer.getAccessibleText())).findFirst().orElseThrow().fire();
            return null;
        });
    }

    /** Whether the lesson watches what the user does. */
    private static boolean looking() throws Exception {
        LessonRun.Turn turn = player().running().map(LessonRun::turn).orElse(null);
        return turn != null && turn.part.watch() != null && turn.part.watch().looking();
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

        await("it is the user's turn", () -> card().startsWith("Jetzt du") && looking());
        assertEquals(5, player().running().orElseThrow().status().step());
        press("lesson-help");
        await("the hint is there", () -> onCard(".article-note", note -> ((Label) note).getText()).stream().anyMatch(note -> note.contains("inf") && note.contains("Klick")));
        desk.shot("lesson-task.png");
        hands.select("watchlist", "2", "");
        await("it was noticed", () -> !card().startsWith("Jetzt du"));

        await("the question is asked", () -> onCard(".answer", node -> node).size() == 3);
        desk.shot("lesson-question.png");
        HELD.add("Genau. Fallen");
        answer("In der Marktübersicht");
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
