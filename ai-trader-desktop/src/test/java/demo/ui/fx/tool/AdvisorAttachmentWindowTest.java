package demo.ui.fx.tool;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.advisors.AdvisorDesk;
import com.aresstack.aitrader.application.advisors.AdvisorMessage;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.assistant.Suggestions;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Something attached to a question lies at the input field, and the empty field offers questions that fit it or
 * the window worked in last. Driven with the real mouse and keyboard: a click on an offered question must
 * neither make it vanish nor change it before it is asked.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorAttachmentWindowTest {
    private static final AdvisorAttachment PATTERN = new AdvisorAttachment(Suggestions.CHART_PATTERN, "Doppelboden",
            "Fenster chart-3 (Chart) · SAP SE · WKN 716460 · Zeitraum 1T · Intervall 1 Minute\n"
                    + "Doppelboden (Double Bottom) · bestätigt · 82% Übereinstimmung mit der Lehrbuchform · steigend\n"
                    + "Muster-Id double_bottom:12:57");

    private AssistantTool tool;
    private AdvisorDesk desk;
    private Stage stage;
    private Robot robot;

    @Test void attachmentsAndOfferedQuestions() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        AdvisorComposer composer = AdvisorComposer.get();
        onFx(() -> {
            composer.clear();
            composer.setViews(id -> id.equals("chart-3")
                    ? Optional.of(new AdvisorComposer.View("chart-3", PanelKind.CHART, "SAP SE"))
                    : id.equals("order-1") ? Optional.of(new AdvisorComposer.View("order-1", PanelKind.ORDER, null)) : Optional.empty());
            desk = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());
            tool = new AssistantTool(desk);
            stage = new Stage();
            Scene scene = new Scene((javafx.scene.Parent) tool.node(), 420, 520);
            scene.getStylesheets().setAll(
                    AssistantTool.class.getResource("/demo/ui/fx/aitrader.css").toExternalForm(),
                    AssistantTool.class.getResource("/demo/ui/fx/theme-dark.css").toExternalForm());
            stage.setScene(scene);
            stage.setX(40);
            stage.setY(40);
            stage.show();
            robot = new Robot();
            return null;
        });
        settle();
        onFx(() -> {
            // Nothing attached, no window worked in: nothing is offered, the prompt names the advisor.
            assertEquals(List.of(), tool.offered());
            assertFalse(field().getPromptText().isEmpty());
            assertFalse(tool.node().lookup("#advisor-attachments").isVisible());
            // The user works in a chart: the empty field offers what one asks about a chart.
            composer.worksIn("chart-3", PanelKind.CHART);
            assertEquals(List.of("Chart erklären", "Muster zeigen"), tool.offered());
            assertEquals("", field().getPromptText(), "the prompt would stand under the tags");
            return null;
        });
        settle();
        snapshot("advisor-tags-chart");

        // A real click into the field: this window has the focus now, the offer stays as it was.
        click(field(), 12);
        onFx(() -> {
            assertTrue(field().isFocused());
            assertEquals(List.of("Chart erklären", "Muster zeigen"), tool.offered());
            // The advisor window itself never counts as the window worked in.
            composer.worksIn("assistant-1", PanelKind.ASSISTANT);
            assertEquals(List.of("Chart erklären", "Muster zeigen"), tool.offered());
            return null;
        });
        // Typing takes the tags away, emptying the field brings them back.
        type(KeyCode.A);
        onFx(() -> {
            assertEquals("a", field().getText());
            assertEquals(List.of(), tool.offered());
            return null;
        });
        type(KeyCode.BACK_SPACE);
        onFx(() -> {
            assertEquals(List.of("Chart erklären", "Muster zeigen"), tool.offered());
            return null;
        });

        // A real click on a tag asks its question, and the advisor learns which window is meant.
        click(tag("Chart erklären"), -1);
        onFx(() -> {
            List<AdvisorMessage> said = desk.conversation(Advisor.staff().get(0).id());
            assertEquals(2, said.size(), "the question, and the advisor without a model saying so");
            AdvisorAttachment.Message asked = AdvisorAttachment.parse(said.get(0).text());
            assertTrue(asked.text().startsWith("Erklär mir diesen Chart"), asked.text());
            assertEquals(1, asked.attachments().size());
            assertEquals("Fenster", asked.attachments().get(0).kind());
            assertEquals("Chart SAP SE", asked.attachments().get(0).title());
            assertTrue(asked.attachments().get(0).details().contains("chart-3"));
            // The field is empty again and offers the same.
            assertEquals(List.of("Chart erklären", "Muster zeigen"), tool.offered());
            return null;
        });

        // A pattern is attached: it lies at the field, and its questions come before those of the window.
        onFx(() -> {
            composer.attach(PATTERN);
            composer.attach(PATTERN);
            return null;
        });
        settle();
        onFx(() -> {
            assertEquals(1, composer.attached().size(), "the same thing is attached once");
            assertTrue(tool.node().lookup("#advisor-attachments").isVisible());
            assertNotNull(tool.node().lookup(".advisor-attachment"));
            assertEquals(List.of("Erklären", "Wie verlässlich?", "Worauf achten?"), tool.offered());
            assertTrue(field().isFocused(), "the question can be typed right away");
            return null;
        });
        snapshot("advisor-attachment-pattern");
        // While the microphone would listen or text stands there, the tags are gone; here: text.
        type(KeyCode.W);
        onFx(() -> {
            assertEquals(List.of(), tool.offered());
            return null;
        });
        snapshot("advisor-attachment-typing");
        type(KeyCode.BACK_SPACE);
        click(tag("Erklären"), -1);
        onFx(() -> {
            List<AdvisorMessage> said = desk.conversation(Advisor.staff().get(0).id());
            AdvisorAttachment.Message asked = AdvisorAttachment.parse(said.get(said.size() - 1).text());
            assertTrue(asked.text().startsWith("Erklär mir dieses Muster"), asked.text());
            assertEquals(List.of(PATTERN), asked.attachments());
            assertTrue(composer.attached().isEmpty(), "sent with the question");
            assertFalse(tool.node().lookup("#advisor-attachments").isVisible());
            // In the written conversation the attachment is a tag, not its text.
            tool.setReading(true);
            return null;
        });
        settle();
        onFx(() -> {
            assertNotNull(tool.node().lookup(".chat-bubble .advisor-attachment"));
            for (Node label : tool.node().lookupAll(".chat-bubble .label")) {
                assertFalse(((javafx.scene.control.Label) label).getText().contains("⟦"), "no raw block in a bubble");
            }
            return null;
        });
        snapshot("advisor-attachment-sent");

        // An attachment is taken away with its cross; Enter with an attachment alone asks about it.
        onFx(() -> {
            composer.attach(PATTERN);
            return null;
        });
        settle();
        click(tool.node().lookup(".advisor-attachment-remove"), -1);
        onFx(() -> {
            assertTrue(composer.attached().isEmpty());
            composer.attach(PATTERN);
            return null;
        });
        settle();
        click(field(), 12);
        type(KeyCode.ENTER);
        onFx(() -> {
            List<AdvisorMessage> said = desk.conversation(Advisor.staff().get(0).id());
            AdvisorAttachment.Message asked = AdvisorAttachment.parse(said.get(said.size() - 1).text());
            assertEquals("", asked.text());
            assertEquals(List.of(PATTERN), asked.attachments());
            // A window with nothing obvious to ask offers nothing; a closed one neither.
            composer.worksIn("order-1", PanelKind.ORDER);
            assertEquals(List.of(), tool.offered());
            composer.worksIn("chart-3", PanelKind.CHART);
            composer.closed("chart-3");
            assertEquals(List.of(), tool.offered());
            // In a narrow window only whole tags are shown.
            composer.attach(PATTERN);
            stage.setWidth(250);
            return null;
        });
        settle();
        onFx(() -> {
            assertEquals(3, tool.offered().size());
            long shown = tool.node().lookupAll(".advisor-tag").stream().filter(Node::isVisible).count();
            assertTrue(shown >= 1 && shown < 3, "tags that fit: " + shown);
            for (Node tag : tool.node().lookupAll(".advisor-tag")) {
                if (!tag.isVisible()) continue;
                Bounds bounds = tag.localToScene(tag.getBoundsInLocal());
                Bounds room = field().localToScene(field().getBoundsInLocal());
                assertTrue(bounds.getMinX() >= room.getMinX() - 1 && bounds.getMaxX() <= room.getMaxX() + 1, "inside the field");
            }
            return null;
        });
        snapshot("advisor-attachment-narrow");
        onFx(() -> {
            composer.clear();
            tool.close();
            stage.close();
            assertNull(null);
            return null;
        });
    }

    private TextField field() {
        return (TextField) tool.node().lookup(".text-field");
    }

    private Node tag(String label) throws Exception {
        return onFx(() -> tool.node().lookupAll(".advisor-tag").stream()
                .filter(node -> ((javafx.scene.control.Button) node).getText().equals(label)).findFirst().orElseThrow());
    }

    /** Presses and releases the real mouse on a node: in its middle, or so far from its left edge. */
    private void click(Node node, double fromLeft) throws Exception {
        onFx(() -> {
            Bounds bounds = node.localToScreen(node.getBoundsInLocal());
            robot.mouseMove(fromLeft < 0 ? bounds.getCenterX() : bounds.getMinX() + fromLeft, bounds.getCenterY());
            return null;
        });
        settle();
        onFx(() -> {
            robot.mousePress(MouseButton.PRIMARY);
            return null;
        });
        settle();
        onFx(() -> {
            robot.mouseRelease(MouseButton.PRIMARY);
            return null;
        });
        settle();
    }

    private void type(KeyCode key) throws Exception {
        onFx(() -> {
            robot.keyType(key);
            return null;
        });
        settle();
    }

    private void settle() throws Exception {
        for (int pass = 0; pass < 3; pass++) {
            Thread.sleep(60);
            onFx(() -> null);
        }
    }

    private void snapshot(String name) throws Exception {
        onFx(() -> {
            File directory = new File("build/ui-preview");
            directory.mkdirs();
            javafx.scene.SnapshotParameters parameters = new javafx.scene.SnapshotParameters();
            parameters.setTransform(javafx.scene.transform.Transform.scale(2, 2));
            parameters.setFill(javafx.scene.paint.Color.web("#252930"));
            WritableImage image = tool.node().snapshot(parameters, null);
            int width = (int) image.getWidth(), height = (int) image.getHeight();
            BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) copy.setRGB(x, y, image.getPixelReader().getArgb(x, y));
            }
            ImageIO.write(copy, "png", new File(directory, name + ".png"));
            return null;
        });
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
