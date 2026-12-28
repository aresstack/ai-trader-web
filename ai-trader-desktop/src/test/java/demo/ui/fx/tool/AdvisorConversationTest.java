package demo.ui.fx.tool;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import demo.ui.fx.assistant.AdvisorPresence;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The conversation: the advisor stands large in the window and what it said last is in a bubble below its face;
 * the details are read in the text view, which only the user switches to and from.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorConversationTest {
    private static final String ANSWER = "Kurzfristig drückt der Zoll auf die Margen der Exporteure, am stärksten "
            + "bei den Herstellern mit viel Geschäft in den USA. Wie lange er bleibt, ist offen. Die Zahlen dazu "
            + "stehen in den Einzelheiten.\n---\n## Anteil des US-Geschäfts\n\n| Hersteller | Anteil | Marge |\n"
            + "|---|---|---|\n| Alpha | 31 % | 6,2 % |\n| Beta | 12 % | 8,9 % |\n\n- Zulieferer trifft es später.\n\n"
            + "## Glossar\n\n**Marge**: Anteil des Umsatzes, der als Gewinn bleibt.";

    private AssistantTool tool;
    private AdvisorDesk desk;
    private Pane root;
    private Region content;
    private final List<String> moods = new ArrayList<>();

    @Test void theAdvisorSpeaksInABubbleAndDetailsAreReadOnDemand() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        onFx(() -> {
            desk = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());
            tool = new AssistantTool(desk);
            content = (Region) tool.node();
            root = new Pane(content) {
                @Override protected void layoutChildren() {
                    // The test sets the size itself.
                }
            };
            Stage stage = new Stage();
            Scene scene = new Scene(root, 412, 520);
            scene.getStylesheets().setAll(
                    AssistantTool.class.getResource("/demo/ui/fx/aitrader.css").toExternalForm(),
                    AssistantTool.class.getResource("/demo/ui/fx/theme-dark.css").toExternalForm());
            stage.setScene(scene);
            stage.show();
            size(412, 520);
            assertFalse(root.lookup("#advisor-speech").isVisible(), "nothing said yet, no bubble");
            snapshot("advisor-scene-empty");
            desk.ask(Advisor.POLITICS, "Was bedeutet der neue Zoll für die Autobauer?");
            desk.say(Advisor.POLITICS, ANSWER);
            return null;
        });
        onFx(() -> null);
        onFx(() -> {
            size(412, 520);
            Label words = (Label) root.lookup("#advisor-words");
            assertTrue(words.getText().startsWith("Kurzfristig") && !words.getText().contains("Glossar"),
                    "the bubble holds what is said, not the details");
            assertTrue(root.lookup("#advisor-more").isVisible());
            assertFaceIsFree();
            assertFalse(tool.reading());
            snapshot("advisor-scene-politics");

            // The text view: chosen by the user, with the details, and it stays for the next advisor.
            ((javafx.scene.control.Button) root.lookup("#advisor-reading")).fire();
            size(412, 520);
            assertTrue(tool.reading());
            assertFalse(root.lookup("#advisor-speech").isVisible());
            assertNotNull(root.lookup(".advisor-details-table"));
            assertTrue(root.lookup(".advisor-scroll").isVisible());
            snapshot("advisor-scene-text-view");
            return null;
        });
        onFx(() -> {
            snapshot("advisor-scene-text-view");
            desk.say(Advisor.TRADE, "Im Moment bietet sich nichts auf. Ich würde abwarten.");
            return null;
        });
        onFx(() -> null);
        onFx(() -> {
            assertTrue(tool.reading(), "an answer does not switch the view");
            ((javafx.scene.control.Button) root.lookup("#advisor-reading")).fire();
            size(300, 430); // narrow, as beside a chart
            assertFaceIsFree();
            snapshot("advisor-scene-narrow");
            size(412, 150); // very low: the figure gives way, the words stay
            assertFalse(root.lookup("#advisor-figure").isVisible());
            assertTrue(root.lookup("#advisor-speech").isVisible());
            snapshot("advisor-scene-low");
            return null;
        });
        for (String id : List.of(Advisor.TRADE, Advisor.RESEARCH)) {
            onFx(() -> {
                desk.say(Advisor.RESEARCH, "Das kann ich dir bauen. Sag mir, welche Auswertung du zuerst brauchst.");
                return null;
            });
            onFx(() -> null);
            onFx(() -> {
                tool.show(id);
                size(412, 520);
                assertFaceIsFree();
                snapshot("advisor-scene-" + id);
                return null;
            });
        }

        // A moving figure takes the portrait's place and is told what the advisor is doing.
        onFx(() -> {
            tool.close();
            ReadOnlyBooleanWrapper showing = new ReadOnlyBooleanWrapper(true);
            Region moving = new Region();
            moving.setId("moving-figure");
            AdvisorPresence.install(advisor -> !advisor.id().equals(Advisor.POLITICS) ? null : new AdvisorPresence() {
                @Override public Node node() { return moving; }
                @Override public javafx.beans.property.ReadOnlyBooleanProperty showing() { return showing.getReadOnlyProperty(); }
                @Override public void mood(Mood mood) { moods.add(mood.name()); }
                @Override public void says(String piece) { moods.add("says " + piece); }
                @Override public void dispose() { moods.add("disposed"); }
            });
            try {
                AssistantTool withFigure = new AssistantTool(new AdvisorDesk(Advisor.staff(), Clock.systemUTC()));
                Region node = (Region) withFigure.node();
                assertNotNull(node.lookup("#moving-figure"));
                assertTrue(node.lookup("#moving-figure").isVisible());
                showing.set(false);
                assertFalse(node.lookup("#moving-figure").isVisible(), "nothing to show: the portrait is back");
                withFigure.close();
                assertTrue(moods.contains("disposed"), moods.toString());
            } finally {
                AdvisorPresence.install(null);
            }
            ((Stage) root.getScene().getWindow()).close();
            return null;
        });
    }

    /** The bubble covers the lower third of the figure at most. */
    private void assertFaceIsFree() {
        Node figure = root.lookup("#advisor-figure");
        Node bubble = root.lookup("#advisor-speech");
        if (!figure.isVisible() || !bubble.isVisible()) return;
        Bounds body = figure.localToScene(figure.getLayoutBounds());
        Bounds words = bubble.localToScene(bubble.getLayoutBounds());
        assertTrue(words.getMinY() >= body.getMinY() + body.getHeight() * 0.66,
                "bubble at " + words.getMinY() + ", figure " + body.getMinY() + " to " + body.getMaxY());
    }

    private void size(double width, double height) {
        content.resizeRelocate(0, 0, width, height);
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

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
