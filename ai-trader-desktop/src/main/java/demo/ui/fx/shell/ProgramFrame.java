package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.WindowPlacement;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.AppIcon;
import demo.ui.fx.window.NativeWindows;
import demo.ui.fx.workspace.JsonWindowPlacementStore;
import javafx.animation.AnimationTimer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.WindowEvent;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;

/**
 * The window of the program apart from everything in it: where it stands, that it can be moved, resized and maximized, and
 * that it finds its place again after a restart. It is there from the first moment of a start, still empty but in the
 * colours of the theme, so that the user sees at once that the program is coming. What belongs into it follows with
 * {@link #fill}.
 */
public final class ProgramFrame {
    private static final double RESIZE_MARGIN = 6;
    private static final double LEAST_WIDTH = 760, LEAST_HEIGHT = 480;
    /** After so many frames the first one is on the screen for certain. */
    private static final int PAINTED = 4;

    private final Stage stage;
    private final Scene scene;
    private final JsonWindowPlacementStore placements;
    private double dragOffsetX, dragOffsetY;
    private double resizeStartX, resizeStartY, resizeStartW, resizeStartH, resizeStartStageX, resizeStartStageY;
    private String resizeEdge = "";
    private double restoreX, restoreY, restoreW, restoreH;
    private boolean maximized;
    private boolean nativeDrag, shrinking;

    private ProgramFrame(Stage stage, Path placement) {
        this.stage = stage;
        placements = placement == null ? null : new JsonWindowPlacementStore(placement);
        Rectangle2D visual = Screen.getPrimary().getVisualBounds();
        scene = new Scene(new Bare(), Math.min(1500, visual.getWidth() * 0.92), Math.min(900, visual.getHeight() * 0.92));
    }

    /**
     * Shows the empty window where the user left it.
     *
     * @param placement the file that keeps the place, which is kept up to date from now on; null for a window that
     *                  remembers none
     */
    public static ProgramFrame open(Stage stage, Path placement) {
        ProgramFrame frame = new ProgramFrame(stage, placement);
        frame.show();
        return frame;
    }

    private void show() {
        stage.initStyle(StageStyle.UNDECORATED);
        ThemeManager.get().colour(scene);
        stage.setTitle("AiTrader");
        stage.setScene(scene);
        WindowPlacement placement = storedPlacement();
        if (placement == null) {
            Rectangle2D visual = Screen.getPrimary().getVisualBounds();
            stage.setX(visual.getMinX() + (visual.getWidth() - scene.getWidth()) / 2);
            stage.setY(visual.getMinY() + (visual.getHeight() - scene.getHeight()) / 2);
        } else {
            stage.setX(placement.x());
            stage.setY(placement.y());
            stage.setWidth(placement.width());
            stage.setHeight(placement.height());
        }
        stage.show();
        if (placement != null && placement.maximized()) toggleMaximize();
        followPlacement();
        // On Windows the undecorated stage becomes a standard window for Snap and FancyZones; the look stays.
        NativeWindows.attach(stage);
    }

    public Stage stage() {
        return stage;
    }

    public Scene scene() {
        return scene;
    }

    /** Puts the program into the window. */
    public void fill(Region content) {
        resizeAtTheEdges(content);
        scene.setRoot(content);
    }

    /**
     * Goes on as soon as the empty window is on the screen. Whatever takes its time before that leaves the user in front of
     * a hole where the window should be.
     */
    public void whenPainted(Runnable next) {
        new AnimationTimer() {
            private int frames;

            @Override public void handle(long now) {
                // JavaFX paints on a thread of its own and waits for it only when something has changed since. So something
                // changes in every one of these frames, and the picture before has reached the screen when they are over.
                if (++frames < PAINTED && scene.getRoot() instanceof Bare bare) {
                    bare.opening.setOpacity(frames % 2 == 0 ? 1 : 0.99);
                    return;
                }
                stop();
                Platform.runLater(next);
            }
        }.start();
    }

    // ── Moving and maximizing ──────────────────────────────────

    /**
     * Moves the window by this bar; a double click on it maximizes the window.
     *
     * @param free whether what lies under the mouse belongs to the bar itself, not to something with a use of its own
     */
    public void moveBy(Region bar, Predicate<Node> free) {
        bar.setOnMousePressed(event -> {
            nativeDrag = false;
            if (on(event, free)) {
                dragOffsetX = event.getScreenX() - stage.getX();
                dragOffsetY = event.getScreenY() - stage.getY();
            }
        });
        bar.setOnMouseDragged(event -> {
            if (!on(event, free) || nativeDrag) return;
            event.consume();
            if (maximized) {
                // It becomes smaller and stays in the user's hand, at the same share of its bar.
                dragOffsetX *= restoreW / stage.getWidth();
                toggleMaximize();
                shrinking = true;
                afterNextPicture(() -> shrinking = false);
            }
            // The first drag event hands the move to Windows: its own loop runs until the button is released,
            // so Snap and FancyZones see a regular drag. Clicks and double-clicks never reach this point.
            // Windows moves the window it knows, and JavaFX tells it of another size only with the next picture.
            if (!shrinking && event.isPrimaryButtonDown() && NativeWindows.handle(stage).isPresent()) {
                nativeDrag = true;
                NativeWindows.beginMove(stage);
                return;
            }
            stage.setX(event.getScreenX() - dragOffsetX);
            stage.setY(event.getScreenY() - dragOffsetY);
        });
        bar.setOnMouseReleased(event -> nativeDrag = false);
        bar.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && on(event, free)) toggleMaximize();
        });
    }

    private void afterNextPicture(Runnable next) {
        scene.addPostLayoutPulseListener(new Runnable() {
            @Override public void run() {
                scene.removePostLayoutPulseListener(this);
                next.run();
            }
        });
        Platform.requestNextPulse();
    }

    private static boolean on(MouseEvent event, Predicate<Node> free) {
        return !(event.getTarget() instanceof Node node) || free.test(node);
    }

    public void toggleMaximize() {
        if (maximized) {
            stage.setX(restoreX);
            stage.setY(restoreY);
            stage.setWidth(restoreW);
            stage.setHeight(restoreH);
            maximized = false;
        } else {
            restoreX = stage.getX();
            restoreY = stage.getY();
            restoreW = stage.getWidth();
            restoreH = stage.getHeight();
            // The screen the window is on, not always the primary one.
            Rectangle2D bounds = Screen.getScreensForRectangle(restoreX, restoreY, restoreW, restoreH).stream().findFirst()
                    .orElse(Screen.getPrimary()).getVisualBounds();
            stage.setX(bounds.getMinX());
            stage.setY(bounds.getMinY());
            stage.setWidth(bounds.getWidth());
            stage.setHeight(bounds.getHeight());
            maximized = true;
        }
    }

    // ── The place of last time ─────────────────────────────────

    /** The place of last time, or null when there is none or today's screens no longer show it. */
    private WindowPlacement storedPlacement() {
        if (placements == null) return null;
        List<WindowPlacement.Area> screens = Screen.getScreens().stream().map(Screen::getVisualBounds)
                .map(area -> new WindowPlacement.Area(area.getMinX(), area.getMinY(), area.getWidth(), area.getHeight())).toList();
        return placements.load().flatMap(stored -> stored.onScreens(screens)).orElse(null);
    }

    /** Write the place a moment after the window stopped moving, and once more when it closes. */
    private void followPlacement() {
        if (placements == null) return;
        PauseTransition quiet = new PauseTransition(Duration.millis(400));
        quiet.setOnFinished(event -> savePlacement());
        ChangeListener<Object> moved = (observable, before, now) -> quiet.playFromStart();
        stage.xProperty().addListener(moved);
        stage.yProperty().addListener(moved);
        stage.widthProperty().addListener(moved);
        stage.heightProperty().addListener(moved);
        stage.addEventHandler(WindowEvent.WINDOW_HIDING, event -> {
            quiet.stop();
            savePlacement();
        });
    }

    private void savePlacement() {
        // A minimized window reports a place far outside every screen; that is not where the user put it.
        if (stage.isIconified()) return;
        WindowPlacement now = maximized ? new WindowPlacement(restoreX, restoreY, restoreW, restoreH, true)
                : new WindowPlacement(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight(), false);
        if (now.width() < WindowPlacement.MIN_WIDTH || now.height() < WindowPlacement.MIN_HEIGHT) return;
        placements.save(now);
    }

    // ── Resizing ───────────────────────────────────────────────

    private void resizeAtTheEdges(Region root) {
        root.setOnMouseMoved(event -> root.setCursor(switch (edge(event, root)) {
            case "N", "S" -> Cursor.N_RESIZE;
            case "E", "W" -> Cursor.E_RESIZE;
            case "NE", "SW" -> Cursor.NE_RESIZE;
            case "NW", "SE" -> Cursor.NW_RESIZE;
            default -> Cursor.DEFAULT;
        }));
        root.setOnMousePressed(event -> {
            resizeEdge = edge(event, root);
            if (!resizeEdge.isEmpty()) {
                resizeStartX = event.getScreenX();
                resizeStartY = event.getScreenY();
                resizeStartW = stage.getWidth();
                resizeStartH = stage.getHeight();
                resizeStartStageX = stage.getX();
                resizeStartStageY = stage.getY();
            }
        });
        root.setOnMouseDragged(event -> {
            if (resizeEdge.isEmpty()) return;
            double dx = event.getScreenX() - resizeStartX;
            double dy = event.getScreenY() - resizeStartY;
            if (resizeEdge.contains("E")) stage.setWidth(Math.max(LEAST_WIDTH, resizeStartW + dx));
            if (resizeEdge.contains("S")) stage.setHeight(Math.max(LEAST_HEIGHT, resizeStartH + dy));
            if (resizeEdge.contains("W")) {
                double width = Math.max(LEAST_WIDTH, resizeStartW - dx);
                if (width > LEAST_WIDTH) stage.setX(resizeStartStageX + dx);
                stage.setWidth(width);
            }
            if (resizeEdge.contains("N")) {
                double height = Math.max(LEAST_HEIGHT, resizeStartH - dy);
                if (height > LEAST_HEIGHT) stage.setY(resizeStartStageY + dy);
                stage.setHeight(height);
            }
        });
        root.setOnMouseReleased(event -> resizeEdge = "");
    }

    private static String edge(MouseEvent event, Region root) {
        StringBuilder edge = new StringBuilder();
        if (event.getY() < RESIZE_MARGIN) edge.append("N");
        if (event.getY() > root.getHeight() - RESIZE_MARGIN) edge.append("S");
        if (event.getX() < RESIZE_MARGIN) edge.append("W");
        if (event.getX() > root.getWidth() - RESIZE_MARGIN) edge.append("E");
        return edge.toString();
    }

    /**
     * The window before anything is in it: title bar, desk and status bar as empty strips where they will be, and in the
     * middle what is about to open. Without any control on purpose; the first one makes JavaFX read its whole style sheet,
     * which is time the user would wait.
     */
    private static final class Bare extends Pane {
        private static final double TITLE = 45, STATUS = 24, ICON = 96, GAP = 14;
        private final Region title = strip("-fx-background-color: -at-chrome; -fx-border-color: transparent transparent -at-chrome-border transparent;");
        private final Region status = strip("-fx-background-color: -at-status; -fx-border-color: -at-chrome-border transparent transparent transparent;");
        private final ImageView icon = new ImageView();
        private final Text opening = new Text("AiTrader wird geöffnet …");

        private Bare() {
            setStyle("-fx-background-color: -at-bg;");
            // Read for the task bar already; the largest one stays sharp on any screen.
            if (!AppIcon.images().isEmpty()) icon.setImage(AppIcon.images().getLast());
            icon.setFitWidth(ICON);
            icon.setPreserveRatio(true);
            icon.setSmooth(true);
            opening.setStyle("-fx-fill: -at-text-muted; -fx-font-size: 13px;");
            getChildren().addAll(title, status, icon, opening);
        }

        private static Region strip(String style) {
            Region strip = new Region();
            strip.setStyle(style);
            return strip;
        }

        @Override protected void layoutChildren() {
            double width = getWidth(), height = getHeight(), line = opening.getLayoutBounds().getHeight();
            title.resizeRelocate(0, 0, width, TITLE);
            status.resizeRelocate(0, height - STATUS, width, STATUS);
            double top = Math.round(TITLE + (height - TITLE - STATUS - ICON - GAP - line) / 2);
            icon.relocate(Math.round((width - ICON) / 2), top);
            opening.relocate(Math.round((width - opening.getLayoutBounds().getWidth()) / 2), top + ICON + GAP);
        }
    }
}
