package demo.ui.fx;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Notes in the diagnostic log where a request to arrange a part of a window got lost. JavaFX does not hand such
 * a request on while the pane above is itself being laid out; when that pane has dealt with the part already,
 * the part waits for a pass that never comes, shows its old state, and every request from an unmanaged node
 * below it stops there as well. Every few seconds
 * the open windows are searched for a visible pane that waits although the pane above it knows nothing of it;
 * one that still waits at the next look is written down once, with its place in the window. So the spot can be
 * read from the log of the user's machine instead of being guessed at.
 */
public final class LayoutWatch {
    private static final Logger LOG = Logger.getLogger(LayoutWatch.class.getName());
    private static final Duration PAUSE = Duration.seconds(4);
    private static final int MOST = 60;
    private static Timeline watch;

    private LayoutWatch() {
    }

    /** Call on the UI thread. */
    public static void start() {
        if (watch != null) return;
        Set<Node> before = new HashSet<>();
        Set<String> told = new HashSet<>();
        watch = new Timeline(new KeyFrame(PAUSE, event -> {
            List<Parent> now = new ArrayList<>();
            for (Window window : Window.getWindows()) {
                Scene scene = window.getScene();
                if (window.isShowing() && scene != null && scene.getRoot() != null) now.addAll(waiting(scene.getRoot()));
            }
            for (Parent pane : now) {
                if (!before.contains(pane) || told.size() >= MOST) continue;
                String place = place(pane);
                if (told.add(place)) LOG.info("Layout request lost: " + place + " waits to be arranged, the pane above it does not know.");
            }
            before.clear();
            before.addAll(now);
        }));
        watch.setCycleCount(Timeline.INDEFINITE);
        watch.play();
    }

    /**
     * The visible panes below the given one that wait for a layout while their parent does not. Only the topmost
     * of a waiting branch is given. Rows and cells of lists and tables are left out: they are arranged by their
     * list as needed and wait as a matter of course.
     */
    static List<Parent> waiting(Parent root) {
        List<Parent> found = new ArrayList<>();
        collect(root, found);
        return found;
    }

    private static void collect(Parent pane, List<Parent> found) {
        for (Node child : pane.getChildrenUnmodifiable()) {
            if (!child.isVisible() || !(child instanceof Parent below) || child instanceof javafx.scene.control.Cell) continue;
            if (below.isNeedsLayout() && !pane.isNeedsLayout()) found.add(below);
            else collect(below, found);
        }
    }

    /** The way from the window down to the pane, by class and style classes; "(frei)" marks an unmanaged node. */
    static String place(Node node) {
        List<String> steps = new ArrayList<>();
        for (Node step = node; step != null; step = step.getParent()) {
            String name = step.getClass().getSimpleName();
            if (name.isEmpty()) name = step.getClass().getName();
            steps.add(0, name + (step.getStyleClass().isEmpty() ? "" : "[" + String.join(" ", step.getStyleClass()) + "]") + (step.isManaged() ? "" : "(frei)"));
        }
        return String.join(" / ", steps);
    }
}
