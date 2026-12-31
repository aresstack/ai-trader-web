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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The conversation: the advisor stands large in the window and what it said last is in a bubble below its face;
 * the details are read in the text view, which only the user switches to and from.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorConversationTest {
    private static final String ANSWER = "Kurzfristig drückt der Zoll auf die Margen der Exporteure, am stärksten "
            + "bei den Herstellern mit viel Geschäft in den USA. Wie lange er bleibt, ist offen. Die Zahlen dazu "
            + "stehen in den Einzelheiten.\n---\n## Anteil des US-Geschäfts\n\n| Faktor | Spricht für den DAX | Spricht dagegen |\n"
            + "|---|---|---|\n| Zinsen | Kredite billiger, Aktien attraktiver | Inflation kann Zinsen wieder hochtreiben |\n| Energie | Günstigere Energie entlastet die Industrie | Preise bleiben schwankend |\n\n- Zulieferer trifft es später.\n\n"
            + "## Glossar\n\n**Marge**: Anteil des Umsatzes, der als Gewinn bleibt.";

    private AssistantTool tool;
    private AdvisorDesk desk;
    private Pane root;
    private Region content;
    private java.util.concurrent.CountDownLatch understood;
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
            demo.ui.fx.assistant.MarkedText words = (demo.ui.fx.assistant.MarkedText) root.lookup("#advisor-words");
            assertTrue(words.getText().startsWith("Kurzfristig") && !words.getText().contains("Glossar"),
                    "the bubble holds what is said, not the details");
            assertNull(root.lookup("#advisor-more"), "one switch to the text view, the one beside the input");
            assertTrue(root.lookup("#advisor-reading").getStyleClass().contains("has-details"));
            // The switch sits top left on the advisor's picture, not in the input row, and without a bar.
            Node toText = root.lookup("#advisor-reading");
            Bounds at = toText.localToScene(toText.getLayoutBounds());
            Node picture = root.lookup("#advisor-figure").getParent();
            Bounds on = picture.localToScene(picture.getLayoutBounds());
            assertTrue(at.getMinX() - on.getMinX() < 16 && at.getMinY() - on.getMinY() < 16, at + " on " + on);
            assertNull(root.lookup(".chat-composer").lookup("#advisor-reading"));
            assertFalse(root.lookup("#advisor-top").getStyleClass().contains("says"));
            assertFaceIsFree();
            assertFalse(tool.reading());
            snapshot("advisor-scene-politics");

            // The text view: chosen by the user, with the details, and it stays for the next advisor.
            ((javafx.scene.control.Button) root.lookup("#advisor-reading")).fire();
            size(412, 520);
            assertTrue(tool.reading());
            assertFalse(root.lookup("#advisor-speech").isVisible());
            assertNotNull(root.lookup(".advisor-details-table"));
            assertNotNull(root.lookup(".advisor-answer"));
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
            assertFalse(root.lookup("#advisor-reading").isVisible(), "the way back is the advisor's picture");
            Node picture = root.lookup(".advisor-answer-picture");
            javafx.event.Event.fireEvent(picture, new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                    5, 5, 5, 5, javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, false, false,
                    false, true, false, true, null));
            assertFalse(tool.reading(), "a click on the advisor's picture in an answer brings it back");
            assertTrue(root.lookup("#advisor-reading").isVisible());
            tool.setReading(true);
            javafx.event.Event.fireEvent(tool.headerCentre().lookup("#advisor-card-" + Advisor.POLITICS),
                    new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5,
                            javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, false, false,
                            false, true, false, true, null));
            assertFalse(tool.reading(), "so does a click on the chosen advisor in the title bar");
            assertTrue(root.lookup("#advisor-microphone").getStyleClass().contains("tool-off"), "no voice in this run");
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

        // During a call a moving figure takes the portrait's place and is told what the advisor is doing.
        com.aresstack.aitrader.application.advisors.AdvisorVoice deafUntilHungUp = new com.aresstack.aitrader.application.advisors.AdvisorVoice() {
            private final java.util.concurrent.CountDownLatch hungUp = new java.util.concurrent.CountDownLatch(1);
            @Override public String listen() {
                return listen(text -> { });
            }
            @Override public String listen(java.util.function.Consumer<String> soFar) {
                try {
                    hungUp.await(30, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return "";
            }
            @Override public boolean stopListening() { hungUp.countDown(); return true; }
            @Override public Speaking speak() {
                return new Speaking() {
                    @Override public void say(String piece) { }
                    @Override public void finish() { }
                    @Override public void breakOff() { }
                };
            }
        };
        onFx(() -> {
            tool.close();
            ReadOnlyBooleanWrapper showing = new ReadOnlyBooleanWrapper(true);
            Region moving = new Region();
            moving.setId("moving-figure");
            AdvisorPresence.install(advisor -> !advisor.id().equals(Advisor.POLITICS) ? null : new AdvisorPresence() {
                @Override public Node node() { return moving; }
                @Override public javafx.beans.property.ReadOnlyBooleanProperty showing() { return showing.getReadOnlyProperty(); }
                @Override public void mood(Mood mood) { moods.add(mood.name()); }
                @Override public void sounds(String sentence, com.aresstack.aitrader.application.advisors.AdvisorVoice.Sound sound) { moods.add("sounds " + sentence); }
                @Override public void silent() { moods.add("silent"); }
                @Override public void dispose() { moods.add("disposed"); }
            });
            try {
                AdvisorDesk onThePhone = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());
                AssistantTool withFigure = new AssistantTool(onThePhone,
                        new com.aresstack.aitrader.application.advisors.AdvisorReplies(onThePhone, null, null), () -> null,
                        () -> deafUntilHungUp);
                Region node = (Region) withFigure.node();
                assertNull(node.lookup("#moving-figure"), "outside a call the advisor is its portrait");
                ((javafx.scene.control.Button) withFigure.titleControls().get(0)).fire();
                assertNotNull(node.lookup("#moving-figure"), "on the phone the figure stands there");
                assertTrue(node.lookup("#moving-figure").isVisible());
                showing.set(false);
                assertFalse(node.lookup("#moving-figure").isVisible(), "nothing to show: the portrait is back");
                withFigure.close();
                assertTrue(moods.contains("disposed"), moods.toString());
            } finally {
                AdvisorPresence.install(null);
            }
            return null;
        });

        // On the phone the microphone beside the input mutes the user, and nothing plays or pauses meanwhile.
        List<String> mutes = new java.util.concurrent.CopyOnWriteArrayList<>();
        com.aresstack.aitrader.application.advisors.AdvisorVoice mutable = new com.aresstack.aitrader.application.advisors.AdvisorVoice() {
            private final java.util.concurrent.CountDownLatch hungUp = new java.util.concurrent.CountDownLatch(1);
            @Override public String listen() { return converse(null); }
            @Override public String converse(Hearing hearing) {
                if (hearing != null) hearing.soFar("Wie steht der Dax");
                try {
                    hungUp.await(30, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return "";
            }
            @Override public void mute(boolean muted) { mutes.add("mute:" + muted); }
            @Override public boolean stopListening() { hungUp.countDown(); return true; }
            @Override public Speaking speak() { throw new AssertionError("nothing to say"); }
        };
        AdvisorDesk muting = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());
        AssistantTool[] phoned = new AssistantTool[1];
        onFx(() -> {
            phoned[0] = new AssistantTool(muting,
                    new com.aresstack.aitrader.application.advisors.AdvisorReplies(muting, null, null), () -> null,
                    () -> mutable);
            Region node = (Region) phoned[0].node();
            javafx.scene.control.Button microphone = (javafx.scene.control.Button) node.lookup("#advisor-microphone");
            assertTrue(node.lookup("#advisor-auto-aloud").isVisible());
            ((javafx.scene.control.TextField) node.lookup(".text-field")).setText("getippt");
            ((javafx.scene.control.Button) phoned[0].titleControls().get(0)).fire();
            return null;
        });
        // What the user says on the phone appears where they type, behind what they typed, not in the line above.
        for (int i = 0; i < 100 && !onFx(() -> ((javafx.scene.control.TextField) phoned[0].node().lookup(".text-field"))
                .getText().contains("Dax")); i++) Thread.sleep(20);
        onFx(() -> {
            Region node = (Region) phoned[0].node();
            javafx.scene.control.Button microphone = (javafx.scene.control.Button) node.lookup("#advisor-microphone");
            javafx.scene.control.TextField field = (javafx.scene.control.TextField) node.lookup(".text-field");
            assertEquals("getippt Wie steht der Dax", field.getText());
            assertTrue(field.getStyleClass().contains("dictating"));
            assertFalse(((javafx.scene.control.Labeled) node.lookup("#advisor-call-state")).getText().contains("Dax"));
            assertFalse(node.lookup("#advisor-auto-aloud").isVisible(), "nothing to play or pause on the phone");
            assertFalse(microphone.getStyleClass().contains("tool-off"), "on the phone the microphone mutes");
            assertEquals("Mikrofon stumm schalten: der Berater hört nichts und spricht weiter",
                    microphone.getTooltip().getText());
            microphone.fire();
            assertTrue(microphone.getStyleClass().contains("muted"));
            assertEquals("getippt", field.getText(), "muted, what was being said is gone; what was typed stays");
            assertEquals("Mikrofon wieder einschalten", microphone.getTooltip().getText());
            assertEquals(List.of("mute:true"), mutes);
            microphone.fire();
            assertFalse(microphone.getStyleClass().contains("muted"));
            microphone.fire();
            // Hung up while muted: the next conversation and dictating begin with an open microphone.
            ((javafx.scene.control.Button) phoned[0].titleControls().get(0)).fire();
            return null;
        });
        onFx(() -> {
            Region node = (Region) phoned[0].node();
            assertEquals(List.of("mute:true", "mute:false", "mute:true", "mute:false"), mutes);
            assertFalse(node.lookup("#advisor-microphone").getStyleClass().contains("muted"));
            assertEquals("Frage sprechen statt tippen",
                    ((javafx.scene.control.Button) node.lookup("#advisor-microphone")).getTooltip().getText());
            assertTrue(node.lookup("#advisor-auto-aloud").isVisible(), "after the call it plays and pauses again");
            phoned[0].close();
            return null;
        });

        // Speaking a question into the input field and having an answer read aloud.
        List<String> spoken = new java.util.concurrent.CopyOnWriteArrayList<>();
        com.aresstack.aitrader.application.advisors.AdvisorVoice voice = new com.aresstack.aitrader.application.advisors.AdvisorVoice() {
            private final java.util.concurrent.CountDownLatch stopped = new java.util.concurrent.CountDownLatch(1);
            @Override public String listen() {
                return listen(text -> { });
            }
            @Override public String listen(java.util.function.Consumer<String> soFar) {
                // an ear that tells what it understands so far and only closes when it is told to: the second
                // click has to end the recording
                soFar.accept("wie steht");
                soFar.accept("wie steht der dachs");
                understood.countDown();
                try {
                    if (!stopped.await(60, java.util.concurrent.TimeUnit.SECONDS)) return "";
                } catch (InterruptedException interrupted) {
                    return "";
                }
                return "wie steht der dax";
            }
            @Override public boolean stopListening() { stopped.countDown(); return true; }
            @Override public Speaking speak() {
                return new Speaking() {
                    @Override public void say(String piece) { spoken.add(piece); }
                    @Override public void finish() { spoken.add("<finished>"); }
                    @Override public void breakOff() { spoken.add("<broken off>"); }
                };
            }
        };
        AssistantTool[] speaking = new AssistantTool[1];
        understood = new java.util.concurrent.CountDownLatch(1);
        onFx(() -> {
            AdvisorDesk talk = new AdvisorDesk(Advisor.staff(), Clock.systemUTC());
            speaking[0] = new AssistantTool(talk, new com.aresstack.aitrader.application.advisors.AdvisorReplies(talk, null, null),
                    () -> null, () -> voice);
            talk.say(Advisor.POLITICS, ANSWER);
            return null;
        });
        onFx(() -> null);
        onFx(() -> {
            Region node = (Region) speaking[0].node();
            root.getChildren().setAll(node);
            content = node;
            size(412, 520);
            assertFalse(node.lookup("#advisor-microphone").getStyleClass().contains("tool-off"));
            ((javafx.scene.control.TextField) node.lookup(".text-field")).setText("Kurze Frage:");
            ((javafx.scene.control.Button) node.lookup("#advisor-microphone")).fire();
            return null;
        });
        assertTrue(understood.await(60, java.util.concurrent.TimeUnit.SECONDS));
        onFx(() -> null);
        onFx(() -> {
            Region node = (Region) speaking[0].node();
            javafx.scene.control.TextField field = (javafx.scene.control.TextField) node.lookup(".text-field");
            // while the user still speaks, the field shows what has been understood so far behind what stood there
            assertEquals("Kurze Frage: wie steht der dachs", field.getText());
            assertTrue(field.getStyleClass().contains("dictating"), "shown as a preview that may still change");
            size(412, 520);
            snapshot("advisor-dictation-live");
            // a second click ends the recording: what was spoken is taken over, not thrown away
            ((javafx.scene.control.Button) node.lookup("#advisor-microphone")).fire();
            speaking[0].setReading(true);
            size(412, 520);
            ((javafx.scene.control.Button) node.lookup(".advisor-read-aloud")).fire();
            return null;
        });
        Thread.sleep(500);
        onFx(() -> {
            Region node = (Region) speaking[0].node();
            javafx.scene.control.TextField field = (javafx.scene.control.TextField) node.lookup(".text-field");
            assertEquals("Kurze Frage: wie steht der dax", field.getText(),
                    "the finished text corrects the preview, stands in the input field and is not sent");
            assertFalse(field.getStyleClass().contains("dictating"));
            assertTrue(spoken.get(0).startsWith("Kurzfristig") && !spoken.get(0).contains("Glossar"), spoken.toString());
            assertTrue(spoken.contains("<finished>"), spoken.toString());
            snapshot("advisor-scene-text-view-speaker");
            speaking[0].close();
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
        return task.get(60, TimeUnit.SECONDS);
    }
}
