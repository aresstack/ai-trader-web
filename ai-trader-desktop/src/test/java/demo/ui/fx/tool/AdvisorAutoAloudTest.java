package demo.ui.fx.tool;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorModel;
import com.aresstack.aitrader.application.advisors.AdvisorReplies;
import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import demo.ui.fx.assistant.AdvisorHabits;
import demo.ui.fx.toolwindow.Icons;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.SVGPath;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * In the conversation a new answer is read aloud by itself, until the user pauses that advisor with the round
 * button top right; every advisor keeps its own pause and its own view.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorAutoAloudTest {
    private final List<String> spoken = new CopyOnWriteArrayList<>();
    private final AdvisorVoice voice = new AdvisorVoice() {
        @Override public String listen() { return ""; }
        @Override public Speaking speak() { return speak(""); }
        @Override public Speaking speak(String name) {
            spoken.add("<" + name + ">");
            return new Speaking() {
                @Override public void say(String piece) { spoken.add(piece); }
                @Override public void finish() { spoken.add("<finished>"); }
                @Override public void breakOff() { spoken.add("<broken off>"); }
            };
        }
    };
    private AssistantTool tool;
    private AdvisorDesk desk;
    private AdvisorReplies replies;
    private Region content;
    private Pane root;

    @Test void newAnswersAreReadAloudUntilTheUserPausesThatAdvisor() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        // The model writes its answer in pieces; the details behind the line are not for the ear.
        AdvisorModel model = (request, pieces, cancelled) -> {
            for (String piece : List.of("Der Zoll drückt ", "auf die Margen.", "\n---\n", "## Zahlen\n\nViele.")) {
                pieces.accept(piece);
                pause(60);
            }
            return "Der Zoll drückt auf die Margen.\n---\n## Zahlen\n\nViele.";
        };
        onFx(() -> {
            desk = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());
            replies = new AdvisorReplies(desk, model, null);
            tool = new AssistantTool(desk, replies, () -> null, () -> voice);
            content = (Region) tool.node();
            root = new Pane(content) {
                @Override protected void layoutChildren() { }
            };
            Stage stage = new Stage();
            Scene scene = new Scene(root, 412, 520);
            scene.getStylesheets().setAll(
                    AssistantTool.class.getResource("/demo/ui/fx/aitrader.css").toExternalForm(),
                    AssistantTool.class.getResource("/demo/ui/fx/theme-dark.css").toExternalForm());
            stage.setScene(scene);
            stage.show();
            size();
            assertTrue(button().isVisible());
            assertEquals(Icons.PAUSE, icon(), "reading aloud is on from the start");
            return null;
        });

        // An answer that arrives in one piece, as from outside the application, is read with the advisor's voice.
        onFx(() -> desk.say(Advisor.POLITICS, "Guten Morgen.\n---\nEinzelheiten"));
        settle();
        assertEquals(List.of("<" + voiceOf(Advisor.POLITICS) + ">", "Guten Morgen.", "<finished>"), heard());

        // An answer that is being written is spoken while it appears, without its details.
        spoken.clear();
        answer(Advisor.POLITICS);
        assertEquals("Der Zoll drückt auf die Margen.", String.join("", said()).strip(), spoken.toString());
        assertTrue(spoken.contains("<finished>"), spoken.toString());

        // Pause: silent from now on, for this advisor only.
        spoken.clear();
        onFx(() -> {
            button().fire();
            assertEquals(Icons.PLAY, icon());
            assertFalse(tool.readsAloud());
            snapshot("advisor-auto-aloud-paused");
            return null;
        });
        answer(Advisor.POLITICS);
        assertTrue(spoken.isEmpty(), spoken.toString());
        onFx(() -> {
            tool.show(Advisor.TRADE);
            assertEquals(Icons.PAUSE, icon(), "the other advisor still reads aloud");
            return null;
        });
        answer(Advisor.TRADE);
        assertEquals("<" + voiceOf(Advisor.TRADE) + ">", spoken.get(0), spoken.toString());

        // Its view belongs to the advisor too; in the text view nothing is read by itself and the button is gone.
        spoken.clear();
        onFx(() -> {
            tool.setReading(true);
            assertFalse(button().isVisible());
            return null;
        });
        answer(Advisor.TRADE);
        assertTrue(spoken.isEmpty(), spoken.toString());
        onFx(() -> {
            tool.show(Advisor.POLITICS);
            assertFalse(tool.reading(), "the politics advisor is still met in person");
            assertTrue(button().isVisible());
            // Play again: what was said is not repeated, the next answer is read.
            button().fire();
            assertEquals(Icons.PAUSE, icon());
            size();
            snapshot("advisor-auto-aloud-on");
            return null;
        });
        settle();
        assertTrue(spoken.isEmpty(), spoken.toString());
        answer(Advisor.POLITICS);
        assertEquals("Der Zoll drückt auf die Margen.", String.join("", said()).strip(), spoken.toString());

        // Pausing in the middle of an answer breaks it off at once.
        spoken.clear();
        onFx(() -> {
            desk.say(Advisor.POLITICS, "Ein langer Satz.");
            button().fire();
            return null;
        });
        settle();
        assertFalse(spoken.contains("<finished>"), spoken.toString());

        onFx(() -> {
            tool.show(Advisor.TRADE);
            assertTrue(tool.reading(), "the trading advisor is still read");
            tool.close();
            ((Stage) root.getScene().getWindow()).close();
            return null;
        });
    }

    @Test void everyAdvisorKeepsItsOwnHabitsAndStartsFromTheFormerCommonView() throws Exception {
        Preferences node = Preferences.userRoot().node("aitrader-test-habits-" + System.nanoTime());
        try {
            node.putBoolean("assistant.reading", true);
            AdvisorHabits habits = AdvisorHabits.kept(node);
            assertTrue(habits.reading("politics"), "the view chosen for all is where each advisor starts");
            assertTrue(habits.aloud("politics"), "read aloud unless paused");
            habits.setReading("politics", false);
            habits.setAloud("politics", false);
            AdvisorHabits again = AdvisorHabits.kept(node);
            assertFalse(again.reading("politics"));
            assertFalse(again.aloud("politics"));
            assertTrue(again.reading("trading"));
            assertTrue(again.aloud("trading"));
        } finally {
            node.removeNode();
        }
    }

    /** The advisor in front answers a question with the model, as after sending one. */
    private void answer(String advisorId) throws Exception {
        onFx(() -> {
            tool.show(advisorId);
            return null;
        });
        desk.ask(advisorId, "Und nun?");
        replies.answer(advisorId, () -> false);
        settle();
    }

    private String voiceOf(String advisorId) {
        return desk.advisor(advisorId).map(Advisor::voice).orElse("");
    }

    /** What was said, without the marks. */
    private List<String> said() {
        return spoken.stream().filter(piece -> !piece.startsWith("<")).toList();
    }

    private List<String> heard() {
        return List.copyOf(spoken);
    }

    private Button button() {
        return (Button) content.lookup("#advisor-auto-aloud");
    }

    private String icon() {
        Node shape = button().getGraphic().lookup(".icon");
        return ((SVGPath) shape).getContent();
    }

    private void size() {
        content.resizeRelocate(0, 0, 412, 520);
        root.applyCss();
        content.layout();
        content.layout();
    }

    private void snapshot(String name) throws Exception {
        File directory = new File("build/ui-preview");
        directory.mkdirs();
        javafx.scene.SnapshotParameters parameters = new javafx.scene.SnapshotParameters();
        parameters.setTransform(javafx.scene.transform.Transform.scale(2, 2));
        parameters.setFill(javafx.scene.paint.Color.web("#252930"));
        WritableImage image = content.snapshot(parameters, null);
        int width = (int) image.getWidth(), height = (int) image.getHeight();
        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) copy.setRGB(x, y, image.getPixelReader().getArgb(x, y));
        }
        ImageIO.write(copy, "png", new File(directory, name + ".png"));
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Lets the reader's thread and the UI thread finish what is under way. */
    private static void settle() throws Exception {
        for (int round = 0; round < 3; round++) {
            Thread.sleep(120);
            onFx(() -> null);
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
