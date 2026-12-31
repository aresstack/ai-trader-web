package demo.ui.fx.present;

import demo.ui.fx.window.DockWidget;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.event.EventHandler;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import javafx.util.Duration;

import java.util.List;
import java.util.function.Supplier;

/**
 * The frame an advisor draws around what it is talking about, the same in every window: one at a time, it
 * follows its target while the window scrolls or moves, and it goes when the advisor points at something else
 * or the user presses a mouse button anywhere in that window. What is scrolled out comes into sight for it, until the
 * user scrolls. While another window lies over the target, the frame is not to be seen either. While a tour runs, the
 * frame stays when the user clicks: they may be doing what the tour asked for.
 */
public final class Spotlight {
    private static final Spotlight INSTANCE = new Spotlight();
    /** So often a window is scrolled for one frame at most, in case it scrolls back by itself every time. */
    private static final int PATIENCE = 12;

    private final Region frame = new Region();
    private final Timeline pulse;
    /** After every layout of the window: the target is where it will be drawn, so the frame never trails it. */
    private final Runnable follow = this::place;
    private final EventHandler<MouseEvent> userClicked = event -> {
        scrolls = 0;
        dismiss();
    };
    /** Whoever scrolls or types wants to see something else now, so the window stays where they put it. */
    private final EventHandler<InputEvent> userMoved = event -> scrolls = 0;
    /** A window that is gone lays out nothing any more, so it says itself that there is nothing left to point at. */
    private final EventHandler<WindowEvent> windowGone = event -> clear();
    private Node target;
    private Supplier<Bounds> area;
    private Pane layer;
    private Scene scene;
    private Window window;
    private Runnable onEnd;
    private boolean held;
    /** Whether the next frame waits to be seen until the words to it are there. */
    private boolean veiled;
    /** How often the window may still be scrolled to where the target is; it can move while its window is still being filled. */
    private int scrolls;
    private double rolled;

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
        scrolls = PATIENCE;
        rolled = 0;
        frame.setVisible(false);
        layer.getChildren().add(frame);
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, userClicked);
        scene.addEventFilter(ScrollEvent.SCROLL, userMoved);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, userMoved);
        scene.addPostLayoutPulseListener(follow);
        window = scene.getWindow();
        if (window != null) window.addEventHandler(WindowEvent.WINDOW_HIDDEN, windowGone);
        place();
        if (veiled) frame.setOpacity(0);
        else pulse.playFromStart();
    }

    /** From now on, or no longer, a click of the user leaves the frame where it is. */
    void hold(boolean on) {
        held = on;
    }

    /**
     * While this is on, what is framed next is not seen yet. A window may still have to move for it, and the frame shall come
     * at the same moment as the words to it. The frame that is up now stays until the next one is found.
     */
    void veil(boolean on) {
        veiled = on;
        // One that was up all along needs no second look.
        if (!on && target != null && frame.getOpacity() == 0) pulse.playFromStart();
    }

    boolean veiled() {
        return veiled;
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

    /** How far the window was scrolled down to what is framed, in pixels; negative for up, 0 when it was in sight. */
    double rolled() {
        return target == null ? 0 : rolled;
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
        scene.removeEventFilter(ScrollEvent.SCROLL, userMoved);
        scene.removeEventFilter(KeyEvent.KEY_PRESSED, userMoved);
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
        if (scrolls > 0) {
            double before = target.localToScene(local).getMinY();
            if (InView.bring(target, local)) {
                scrolls--;
                rolled += before - target.localToScene(local).getMinY();
            }
        }
        // Only what is on screen is framed: a table wider than its window ends where the window does, and what lies
        // behind another window has no frame until it is in front again.
        Bounds seen = target.localToScene(local);
        for (Parent parent = target.getParent(); parent != null && parent != layer; parent = parent.getParent()) {
            if (!(parent instanceof Region region) || scrolls(region)) continue;
            Bounds box = region.localToScene(region.getLayoutBounds());
            double end = box.getMaxY() - (region instanceof ScrollPane pane ? InView.covered(pane) : 0);
            seen = part(Math.max(seen.getMinX(), box.getMinX()), Math.max(seen.getMinY(), box.getMinY()),
                    Math.min(seen.getMaxX(), box.getMaxX()), Math.min(seen.getMaxY(), end));
            if (seen != null && region instanceof DockWidget window) seen = uncovered(seen, window);
            if (seen == null) {
                frame.setVisible(false);
                return;
            }
        }
        Bounds here = layer.sceneToLocal(seen);
        frame.resizeRelocate(here.getMinX() - 3, here.getMinY() - 3, here.getWidth() + 6, here.getHeight() + 6);
        var children = layer.getChildren();
        if (children.get(children.size() - 1) != frame) frame.toFront();
        frame.setVisible(true);
    }

    /** An area of the scene; null when it is too small to be seen. */
    private static Bounds part(double left, double top, double right, double bottom) {
        return right - left < 4 || bottom - top < 4 ? null : new BoundingBox(left, top, right - left, bottom - top);
    }

    /** What the windows lying above this one leave of an area in it; null when they hide it. */
    private static Bounds uncovered(Bounds seen, DockWidget window) {
        List<Node> stacked = window.getParent().getChildrenUnmodifiable();
        for (Node above : stacked.subList(stacked.indexOf(window) + 1, stacked.size())) {
            if (!(above instanceof DockWidget) || !above.isVisible()) continue;
            Bounds box = above.localToScene(above.getLayoutBounds());
            if (!box.intersects(seen)) continue;
            boolean across = box.getMinX() <= seen.getMinX() && box.getMaxX() >= seen.getMaxX();
            boolean down = box.getMinY() <= seen.getMinY() && box.getMaxY() >= seen.getMaxY();
            if (across && down) return null;
            // One that takes a whole side away leaves the rest; one that only lies on a corner leaves the frame as it is.
            if (across) {
                seen = box.getMinY() <= seen.getMinY() ? part(seen.getMinX(), box.getMaxY(), seen.getMaxX(), seen.getMaxY())
                        : part(seen.getMinX(), seen.getMinY(), seen.getMaxX(), box.getMinY());
            } else if (down) {
                seen = box.getMinX() <= seen.getMinX() ? part(box.getMaxX(), seen.getMinY(), seen.getMaxX(), seen.getMaxY())
                        : part(seen.getMinX(), seen.getMinY(), box.getMinX(), seen.getMaxY());
            }
            if (seen == null) return null;
        }
        return seen;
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
