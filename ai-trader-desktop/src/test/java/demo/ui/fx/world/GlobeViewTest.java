package demo.ui.fx.world;

import com.aresstack.aitrader.application.world.MarketCentres;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.SubScene;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Instant;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The globe in a small window: drawn inside it, names clear of the panel, and turning only as far as the hand moves. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class GlobeViewTest {
    /** A Monday at 15:00 UTC: Europe and America trade, so open places with rings and bold names are on screen. */
    private static final Instant NOW = Instant.parse("2026-12-14T15:00:00Z");

    static {
        // The software pipeline of a virtual Linux display has no 3D scene; Mesa's OpenGL has one where it is
        // installed. Each interactive test class runs in its own JVM, so this reaches no other test.
        if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux")
                && System.getProperty("prism.order") == null) {
            System.setProperty("prism.order", "es2,sw");
            System.setProperty("prism.forceGPU", "true");
        }
    }

    private GlobeView globe;
    private StackPane frame;
    private Stage stage;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        fx(() -> {
            globe = new GlobeView(MarketCentres.major(), () -> NOW, Runnable::run);
            frame = new StackPane(globe);
            stage = new Stage();
            stage.setScene(new Scene(frame, 330, 700));
            stage.show();
            return null;
        });
        settle();
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            globe.close();
            stage.close();
            return null;
        });
    }

    @Test void nothingIsDrawnOutsideTheWindow() throws Exception {
        Bounds clip = fx(() -> globe.getClip().getBoundsInLocal());
        assertEquals(330, clip.getWidth(), 0.5);
        assertEquals(700, clip.getHeight(), 0.5);
        fx(() -> {
            UiPreview.write(frame, "world-narrow.png");
            return null;
        });
        assumeTrue(fx(globe::threeD), "no 3D scene on this machine");
        assertTrue(fx(globe::haloRadius) * 2 <= 330, "the rim of light fits the narrow side: " + fx(globe::haloRadius));
        fx(() -> {
            stage.setWidth(900);
            stage.setHeight(260);
            return null;
        });
        settle();
        double flat = fx(() -> Math.min(globe.getWidth(), globe.getHeight()));
        assertTrue(fx(globe::haloRadius) * 2 <= flat, "the rim of light fits the flat side: " + fx(globe::haloRadius));
        fx(() -> {
            UiPreview.write(frame, "world-flat-window.png");
            return null;
        });
    }

    @Test void namesKeepClearOfThePanelAndOfTheEdges() throws Exception {
        assumeTrue(fx(globe::threeD), "no 3D scene on this machine");
        // New York and Toronto lie under the panel at the top left when America faces the camera.
        fx(() -> {
            globe.flyTo(25, -82);
            return null;
        });
        Thread.sleep(900);
        settle();
        fx(() -> {
            Bounds panel = globe.lookup(".globe-hud").getBoundsInParent();
            int shown = 0;
            for (Node label : globe.lookupAll(".globe-label")) {
                if (!label.isVisible()) continue;
                shown++;
                Bounds bounds = label.getBoundsInParent();
                assertFalse(bounds.intersects(panel), "a name lies under the panel: " + bounds);
                assertTrue(bounds.getMinX() >= 0 && bounds.getMaxX() <= globe.getWidth() && bounds.getMinY() >= 0
                        && bounds.getMaxY() <= globe.getHeight(), "a name is cut off at the edge: " + bounds);
            }
            assertTrue(shown > 0, "some trading place is named");
            UiPreview.write(frame, "world-narrow-america.png");
            return null;
        });
    }

    @Test void theGlobeFollowsTheHandAndNothingElse() throws Exception {
        assumeTrue(fx(globe::threeD), "no 3D scene on this machine");
        SubScene scene = fx(() -> (SubScene) globe.getChildren().stream().filter(SubScene.class::isInstance).findFirst().orElseThrow());
        double[] start = fx(globe::turn);

        // A drag whose press went elsewhere (the window frame took it) turns nothing.
        fx(() -> {
            mouse(scene, MouseEvent.MOUSE_DRAGGED, 400, 300);
            return null;
        });
        assertArrayEquals(start, fx(globe::turn), 0, "a drag without a press on the globe");

        // A press on the window's resize edge belongs to the window.
        fx(() -> {
            frame.setCursor(Cursor.E_RESIZE);
            mouse(scene, MouseEvent.MOUSE_PRESSED, 320, 300);
            mouse(scene, MouseEvent.MOUSE_DRAGGED, 250, 300);
            mouse(scene, MouseEvent.MOUSE_RELEASED, 250, 300);
            frame.setCursor(null);
            return null;
        });
        assertArrayEquals(start, fx(globe::turn), 0, "resizing the window");

        // An ordinary drag turns the globe; the window shrinking under the pointer meanwhile adds no jump.
        fx(() -> {
            mouse(scene, MouseEvent.MOUSE_PRESSED, 160, 300);
            mouse(scene, MouseEvent.MOUSE_DRAGGED, 190, 300);
            return null;
        });
        double[] turned = fx(globe::turn);
        assertNotEquals(start[0], turned[0], "the drag turned the globe");
        fx(() -> {
            stage.setWidth(260);
            stage.setHeight(420);
            return null;
        });
        settle();
        fx(() -> {
            // The pointer has not moved on screen.
            mouse(scene, MouseEvent.MOUSE_DRAGGED, 190, 300);
            mouse(scene, MouseEvent.MOUSE_RELEASED, 190, 300);
            return null;
        });
        assertArrayEquals(turned, fx(globe::turn), 1e-9, "the pointer stood still while the window changed");
    }

    private static void mouse(Node target, EventType<MouseEvent> type, double screenX, double screenY) {
        boolean down = type != MouseEvent.MOUSE_RELEASED;
        Event.fireEvent(target, new MouseEvent(type, screenX, screenY, screenX, screenY, MouseButton.PRIMARY, 1,
                false, false, false, false, down, false, false, false, false, false, null));
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }

    private static void settle() throws Exception {
        for (int pulse = 0; pulse < 4; pulse++) {
            Thread.sleep(60);
            fx(() -> null);
        }
    }
}
