package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.advisors.Advisor;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The advisor's figure in a window: it appears, stands in front of what lies behind, moves in a conversation only. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvisorFigureTest {
    private static final Color BEHIND = Color.web("#7a3f12");

    private Advisor politics;
    private AdvisorFigure figure;
    private StackPane frame;
    private Stage stage;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        politics = Advisor.staff().stream().filter(a -> a.id().equals(Advisor.POLITICS)).findFirst().orElseThrow();
        fx(() -> {
            figure = new AdvisorFigure(politics);
            frame = new StackPane(figure);
            frame.setStyle("-fx-background-color: #7a3f12;");
            stage = new Stage();
            stage.setScene(new Scene(frame, 400, 500));
            stage.show();
            return null;
        });
        // The first picture, at rest; a machine without OpenGL never gets one and shows the portrait instead.
        for (int i = 0; i < 100 && !fx(() -> figure.showing().get()); i++) Thread.sleep(100);
        assumeTrue(fx(() -> figure.showing().get()), "this machine cannot draw the figure");
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            figure.dispose();
            stage.close();
            return null;
        });
    }

    /** The engine starts once per program, so it is ended once, after the last test. */
    @org.junit.jupiter.api.AfterAll static void endEngine() {
        AdvisorFigure.shutdown();
    }

    @Test void standsInFrontOfWhatLiesBehindIt() throws Exception {
        WritableImage seen = snapshot();
        assertEquals(BEHIND, seen.getPixelReader().getColor(6, 6), "the corner shows the ground behind");
        assertNotEquals(BEHIND, seen.getPixelReader().getColor(200, 200), "the face covers it");
        assertNotEquals(BEHIND, seen.getPixelReader().getColor(200, 492), "the figure stands on the lower edge");
        fx(() -> { UiPreview.write(frame, "advisor-figure-rest.png"); return null; });
    }

    @Test void atRestNothingIsDrawnAnyMore() throws Exception {
        Thread.sleep(1500);
        WritableImage first = snapshot();
        Thread.sleep(1200);
        assertTrue(same(first, snapshot()), "the figure stands still");
        assertTrue(fx(() -> figure.resting()), "and the drawing has stopped");
    }

    @Test void movesInAConversationAndComesToRestAfterIt() throws Exception {
        Thread.sleep(1500);
        WritableImage rest = snapshot();
        fx(() -> { figure.mood(AdvisorPresence.Mood.THINKING); return null; });
        Thread.sleep(1800);
        WritableImage thinking = snapshot();
        assertFalse(same(rest, thinking), "the head has turned aside");
        fx(() -> { UiPreview.write(frame, "advisor-figure-thinking.png"); return null; });

        fx(() -> {
            figure.mood(AdvisorPresence.Mood.SPEAKING);
            // Two seconds of a voice, as the speech library hands them over when they begin to play.
            short[] voiced = new short[32000];
            for (int i = 0; i < voiced.length; i++) voiced[i] = (short) (Math.sin(2 * Math.PI * 180 * i / 16000.0) * 12000);
            figure.sounds("Mama kam am Abend. Papa war da.",
                    new com.aresstack.aitrader.application.advisors.AdvisorVoice.Sound(16000, voiced));
            return null;
        });
        boolean mouthMoved = false;
        WritableImage before = snapshot();
        for (int i = 0; i < 25; i++) {
            Thread.sleep(80);
            WritableImage now = snapshot();
            if (!same(before, now)) mouthMoved = true;
            if (i == 9) fx(() -> { UiPreview.write(frame, "advisor-figure-speaking.png"); return null; });
            before = now;
        }
        assertTrue(mouthMoved);

        fx(() -> { figure.mood(AdvisorPresence.Mood.REST); return null; });
        Thread.sleep(4000);
        assertTrue(fx(() -> figure.resting()), "after the conversation the drawing stops again");
        assertTrue(same(rest, snapshot()), "and the figure stands as before");
    }

    @Test void fitsAnySize() throws Exception {
        fx(() -> { stage.setWidth(700); stage.setHeight(260); return null; });
        // The window takes its new size and the figure its new place some frames later; a loaded machine needs longer
        // than a fixed wait allows, so the test looks until the figure stands in the middle of the lower edge.
        WritableImage wide = snapshot();
        for (int i = 0; i < 100 && (wide.getWidth() < 600 || BEHIND.equals(
                wide.getPixelReader().getColor((int) wide.getWidth() / 2, (int) wide.getHeight() - 8))); i++) {
            Thread.sleep(100);
            wide = snapshot();
        }
        assertEquals(BEHIND, wide.getPixelReader().getColor(40, (int) wide.getHeight() / 2), "room left and right");
        assertNotEquals(BEHIND, wide.getPixelReader().getColor((int) wide.getWidth() / 2, (int) wide.getHeight() - 8));
        fx(() -> { UiPreview.write(frame, "advisor-figure-small.png"); return null; });
    }

    @Test void everyAdvisorHasAFigureAndTheOnesHeldBackKeepTheirPortrait() {
        String before = System.getProperty("aitrader.advisor.figure.without");
        try {
            // Asked for without exception, every advisor has a figure.
            System.setProperty("aitrader.advisor.figure.without", "");
            AdvisorFigure.install();
            for (Advisor advisor : Advisor.staff()) {
                assertNotNull(AdvisorPresence.of(advisor), advisor.id());
            }
            // A figure that is held back leaves its advisor with the portrait.
            System.setProperty("aitrader.advisor.figure.without", "forschung");
            AdvisorFigure.install();
            for (Advisor advisor : Advisor.staff()) {
                assertEquals(!advisor.id().equals("forschung"), AdvisorPresence.of(advisor) != null, advisor.id());
            }
        } finally {
            if (before == null) System.clearProperty("aitrader.advisor.figure.without");
            else System.setProperty("aitrader.advisor.figure.without", before);
            AdvisorPresence.install(null);
        }
    }

    @Test void standsInTheMiddleOfTheConversationDuringACallAndThePortraitOtherwise() throws Exception {
        AdvisorFigure.install();
        // An ear that hears nothing until the receiver is put down.
        com.aresstack.aitrader.application.advisors.AdvisorVoice voice = new com.aresstack.aitrader.application.advisors.AdvisorVoice() {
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
        javafx.scene.layout.Region[] view = new javafx.scene.layout.Region[1];
        demo.ui.fx.tool.AssistantTool[] tool = new demo.ui.fx.tool.AssistantTool[1];
        Stage[] window = new Stage[1];
        try {
            fx(() -> {
                var desk = new com.aresstack.aitrader.application.advisors.AdvisorDesk(Advisor.staff(),
                        java.time.Clock.systemUTC());
                tool[0] = new demo.ui.fx.tool.AssistantTool(desk,
                        new com.aresstack.aitrader.application.advisors.AdvisorReplies(desk, null, null), () -> null, () -> voice);
                view[0] = (javafx.scene.layout.Region) tool[0].node();
                Scene scene = new Scene(new StackPane(view[0]), 460, 640);
                scene.getStylesheets().setAll(
                        AdvisorFigure.class.getResource("/demo/ui/fx/aitrader.css").toExternalForm(),
                        AdvisorFigure.class.getResource("/demo/ui/fx/theme-dark.css").toExternalForm());
                window[0] = new Stage();
                window[0].setScene(scene);
                window[0].show();
                desk.ask(Advisor.POLITICS, "Was bedeutet der neue Zoll für die Autobauer?");
                desk.say(Advisor.POLITICS, "Kurzfristig drückt der Zoll auf die Margen der Exporteure. "
                        + "Wie lange er bleibt, ist offen.");
                return null;
            });
            // Outside a call the advisor is its portrait: no figure is made.
            Thread.sleep(300);
            assertTrue(fx(() -> view[0].lookupAll("*").stream().noneMatch(AdvisorFigure.class::isInstance)),
                    "no figure before the call");
            // The receiver is picked up: the figure takes the portrait's place.
            fx(() -> { ((javafx.scene.control.Button) tool[0].titleControls().get(0)).fire(); return null; });
            AdvisorFigure[] inView = new AdvisorFigure[1];
            for (int i = 0; i < 100 && inView[0] == null; i++) {
                Thread.sleep(100);
                inView[0] = fx(() -> view[0].lookupAll("*").stream().filter(AdvisorFigure.class::isInstance)
                        .map(AdvisorFigure.class::cast).filter(each -> each.showing().get()).findFirst().orElse(null));
            }
            assertNotNull(inView[0], "the call shows the drawn figure");
            assertTrue(fx(() -> inView[0].isVisible()));
            Thread.sleep(300);
            fx(() -> { UiPreview.write(view[0], "advisor-figure-in-conversation.png"); return null; });
            // The receiver is put down: the portrait is back.
            fx(() -> { ((javafx.scene.control.Button) tool[0].titleControls().get(0)).fire(); return null; });
            boolean gone = false;
            for (int i = 0; i < 100 && !gone; i++) {
                Thread.sleep(100);
                gone = fx(() -> view[0].lookupAll("*").stream().noneMatch(AdvisorFigure.class::isInstance));
            }
            assertTrue(gone, "no figure after the call");
            voice.stopListening();
            fx(() -> { UiPreview.write(view[0], "advisor-portrait-after-call.png"); return null; });
        } finally {
            AdvisorPresence.install(null);
            fx(() -> {
                if (tool[0] != null) tool[0].close();
                if (window[0] != null) window[0].close();
                return null;
            });
        }
    }

    private WritableImage snapshot() throws Exception {
        return fx(() -> frame.snapshot(null, null));
    }

    private static boolean same(WritableImage one, WritableImage other) {
        if (one.getWidth() != other.getWidth() || one.getHeight() != other.getHeight()) return false;
        int differing = 0;
        for (int y = 0; y < one.getHeight(); y += 2) {
            for (int x = 0; x < one.getWidth(); x += 2) {
                if (one.getPixelReader().getArgb(x, y) != other.getPixelReader().getArgb(x, y)) differing++;
            }
        }
        return differing < 20;
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
