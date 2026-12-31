package demo.ui.fx.shell;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.scene.Node;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds the windows of a perspective one after another, one with every frame. A window takes its time, the first of its
 * kind most of all. All of them in one go would leave the user in front of a program that stands still; this way the desk
 * is there at once, its windows fill in a moment, and in between the program listens to the mouse.
 *
 * <p>Whoever needs a window whose turn has not come yet asks for it with {@link #now} and gets it at once. While the
 * perspective is in the background nothing is built.
 */
final class WindowQueue {
    /** What comes first: what the user sees in the middle, then the side columns, at last what nobody sees yet. */
    enum Turn { MIDDLE, SIDE, HIDDEN }

    private record Waiting(String id, Turn turn, Runnable build) { }

    private final List<Waiting> waiting = new ArrayList<>();
    private Node desk;
    private boolean running;
    /** A window is on its way through the event queue; the next one waits for the frame that shows it. */
    private boolean building;
    private Runnable afterwards;

    private final AnimationTimer frames = new AnimationTimer() {
        @Override public void handle(long now) {
            if (building) return;
            building = true;
            // Not within the frame itself: a window that opens a dialog or waits for something could not do so there.
            Platform.runLater(() -> {
                building = false;
                if (running && !waiting.isEmpty()) build(waiting.getFirst());
            });
        }
    };

    /** The desk the windows belong to; they are built while it is on the screen. */
    void follow(Node desk) {
        this.desk = desk;
        desk.sceneProperty().addListener((observable, before, now) -> goOn());
        goOn();
    }

    /** Lets a window wait for its turn. A window that waits already keeps its place in the queue. */
    void add(String id, Turn turn, Runnable build) {
        int known = indexOf(id);
        if (known >= 0) {
            waiting.set(known, new Waiting(id, waiting.get(known).turn(), build));
            return;
        }
        int at = 0;
        while (at < waiting.size() && waiting.get(at).turn().compareTo(turn) <= 0) at++;
        waiting.add(at, new Waiting(id, turn, build));
        goOn();
    }

    boolean contains(String id) {
        return indexOf(id) >= 0;
    }

    /** Builds this window now if it still waits. */
    void now(String id) {
        int at = indexOf(id);
        if (at >= 0) build(waiting.get(at));
    }

    /** Builds everything that still waits. */
    void all() {
        while (!waiting.isEmpty()) build(waiting.getFirst());
    }

    /** The window is not wanted any more. */
    void drop(String id) {
        waiting.removeIf(each -> each.id().equals(id));
        goOn();
    }

    void clear() {
        waiting.clear();
        goOn();
    }

    /** Runs this once nothing waits any more. */
    void afterwards(Runnable then) {
        afterwards = then;
        done();
    }

    private void done() {
        if (!waiting.isEmpty() || afterwards == null) return;
        Platform.runLater(afterwards);
        afterwards = null;
    }

    private void build(Waiting next) {
        // Out of the queue first: whoever asks for the window while it is being built must not begin it a second time.
        waiting.remove(next);
        goOn();
        try {
            next.build().run();
        } catch (RuntimeException | Error failure) {
            // One window that cannot be built does not take the others with it.
            Thread current = Thread.currentThread();
            current.getUncaughtExceptionHandler().uncaughtException(current, failure);
        }
        if (waiting.isEmpty()) StartStep.CONTENT.reached();
        done();
    }

    private int indexOf(String id) {
        for (int i = 0; i < waiting.size(); i++) if (waiting.get(i).id().equals(id)) return i;
        return -1;
    }

    /** An idle timer would ask JavaFX for frames nobody needs. */
    private void goOn() {
        boolean wanted = !waiting.isEmpty() && desk != null && desk.getScene() != null;
        if (wanted == running) return;
        running = wanted;
        if (running) frames.start();
        else frames.stop();
    }
}
