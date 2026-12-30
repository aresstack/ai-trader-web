package demo.ui.fx.present;

import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import javafx.util.Duration;

import java.util.function.Supplier;

/**
 * The frame an advisor draws around what it is talking about, the same in every window: one at a time, it
 * follows its target while the window scrolls or moves, and it goes when the advisor points at something else
 * or the user presses a mouse button anywhere in that window. While a tour runs, the frame stays when the user
 * clicks: they may be doing what the tour asked for.
 */
public final class Spotlight {
    private static final Spotlight INSTANCE = new Spotlight();

    private final Region frame = new Region();
    private final Timeline pulse;
    /** After every layout of the window: the target is where it will be drawn, so the frame never trails it. */
    private final Runnable follow = this::place;
    private final EventHandler<MouseEvent> userClicked = event -> dismiss();
    /** A window that is gone lays out nothing any more, so it says itself that there is nothing left to point at. */
    private final EventHandler<WindowEvent> windowGone = event -> clear();
    private Node target;
    private Supplier<Bounds> area;
    private Pane layer;
    private Scene scene;
    private Window window;
    private Runnable onEnd;
    private boolean held;

    private Spotlight() {
        frame.setManaged(false);
        frame.setMouseTransparent(true);
        frame.setId("advisor-spotlight");
        AdvisorMark.of(frame);
        // Amber reads on the dark and on the light theme, and nothing else in the application uses it for a frame.
        frame.setStyle("-fx-border-color: #f5a623; -fx-border-width: 2; -fx-border-radius: 5;"
                + " -fx-background-color: rgba(245,166,35,0.10); -fx-background-radius: 5;"
                + " -fx-effect: dropshadow(gaussian, rgba(245,166,35,0.75), 14, 0.25, 0, 0);");
        // Three breaths draw the eye, then the frame stands still.
        pulse = new Timeline(new KeyFrame(Duration.ZERO, new KeyValue(frame.opacityProperty(), 1.0)),
                new KeyFrame(Duration.millis(380), new KeyValue(frame.opacityProperty(), 0.35)),
                new KeyFrame(Duration.millis(760), new KeyValue(frame.opacityProperty(), 1.0)));
        pulse.setCycleCount(3);
    }

    public static Spotlight get() {
        return INSTANCE;
    }

    /**
     * Frames an area of a node.
     *
     * @param area  in the node's own coordinates, asked every frame; null hides the frame for that frame
     * @param onEnd called once when this frame goes, however it goes; may be null
     */
    public void show(Node node, Supplier<Bounds> area, Runnable onEnd) {
        clear();
        if (node == null || node.getScene() == null) {
            if (onEnd != null) onEnd.run();
            return;
        }
        Pane top = null;
        for (Parent parent = node.getParent(); parent != null; parent = parent.getParent()) {
            if (parent instanceof Pane pane) top = pane;
        }
        if (top == null) {
            if (onEnd != null) onEnd.run();
            return;
        }
        target = node;
        this.area = area;
        this.onEnd = onEnd;
        layer = top;
        scene = node.getScene();
        frame.setVisible(false);
        layer.getChildren().add(frame);
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, userClicked);
        scene.addPostLayoutPulseListener(follow);
        window = scene.getWindow();
        if (window != null) window.addEventHandler(WindowEvent.WINDOW_HIDDEN, windowGone);
        place();
        pulse.playFromStart();
    }

    /** From now on, or no longer, a click of the user leaves the frame where it is. */
    void hold(boolean on) {
        held = on;
    }

    /** The user clicked, or closed the menu that was opened for them. */
    void dismiss() {
        if (!held) clear();
    }

    /** Whether a frame is up. */
    public boolean showing() {
        return target != null;
    }

    /** The frame's place in its scene, or null when none is visible; for tests and for what a tool reports. */
    public Bounds bounds() {
        return target == null || !frame.isVisible() ? null : frame.localToScene(frame.getLayoutBounds());
    }

    /** What is pointed at, and where in its scene it lies whether or not it can be seen there; null without a target. */
    public Node target() {
        return target;
    }

    public Bounds wanted() {
        if (target == null) return null;
        Bounds local = area.get();
        return local == null ? null : target.localToScene(local);
    }

    public void clear() {
        if (target == null) return;
        scene.removePostLayoutPulseListener(follow);
        pulse.stop();
        frame.setOpacity(1);
        layer.getChildren().remove(frame);
        scene.removeEventFilter(MouseEvent.MOUSE_PRESSED, userClicked);
        if (window != null) window.removeEventHandler(WindowEvent.WINDOW_HIDDEN, windowGone);
        window = null;
        Runnable end = onEnd;
        target = null;
        area = null;
        layer = null;
        scene = null;
        onEnd = null;
        if (end != null) end.run();
    }

    /** Puts the frame where its target is now; the window does that itself after every layout. */
    public void place() {
        if (target == null) return;
        if (target.getScene() != scene) {
            // The window was closed or moved to another stage: nothing is left to point at.
            clear();
            return;
        }
        Bounds local = shown(target) ? area.get() : null;
        if (local == null || local.getWidth() <= 0 || local.getHeight() <= 0) {
            frame.setVisible(false);
            return;
        }
        // Only what is on screen is framed: a table wider than its window ends where the window does.
        Bounds seen = target.localToScene(local);
        for (Parent parent = target.getParent(); parent != null && parent != layer; parent = parent.getParent()) {
            if (!(parent instanceof Region region) || scrolls(region)) continue;
            Bounds box = region.localToScene(region.getLayoutBounds());
            double left = Math.max(seen.getMinX(), box.getMinX());
            double top = Math.max(seen.getMinY(), box.getMinY());
            double right = Math.min(seen.getMaxX(), box.getMaxX());
            double bottom = Math.min(seen.getMaxY(), box.getMaxY());
            if (right - left < 4 || bottom - top < 4) {
                frame.setVisible(false);
                return;
            }
            seen = new javafx.geometry.BoundingBox(left, top, right - left, bottom - top);
        }
        Bounds here = layer.sceneToLocal(seen);
        frame.resizeRelocate(here.getMinX() - 3, here.getMinY() - 3, here.getWidth() + 6, here.getHeight() + 6);
        var children = layer.getChildren();
        if (children.get(children.size() - 1) != frame) frame.toFront();
        frame.setVisible(true);
    }

    /** The pane a ScrollPane moves its content with: only as large as the view, so scrolled content hangs out of it and is still seen. */
    private static boolean scrolls(Region region) {
        return region.getParent() != null && region.getParent().getStyleClass().contains("viewport");
    }

    private static boolean shown(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (!at.isVisible()) return false;
        }
        return true;
    }
}
