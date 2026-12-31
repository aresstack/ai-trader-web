package demo.ui.fx.ui;

import javafx.scene.Node;

/**
 * Does something for a part of the window only while somebody can see that part. Asked for while it stands in a perspective
 * in the background, in a tab that is not chosen or in no window yet, it is done once, in the moment the part comes into
 * view. After the login every window hears dozens of times that something is new; without this all of them write everything
 * anew each time, for nobody, and the window in front has to wait for them.
 */
public final class WhenSeen {
    private final Node node;
    private final Runnable task;
    /** There while the task waits for the node to be seen. */
    private OnScreen unseen;

    public WhenSeen(Node node, Runnable task) {
        this.node = node;
        this.task = task;
    }

    /** At once when the node is on screen, else as soon as it is; asked ten times until then it is still done once. */
    public void run() {
        if (OnScreen.seen(node)) {
            forget();
            task.run();
        } else if (unseen == null) {
            unseen = OnScreen.follow(node, seen -> {
                if (seen) run();
            });
        }
    }

    /** Nothing waits any longer; for a window that closes. */
    public void forget() {
        if (unseen == null) return;
        unseen.close();
        unseen = null;
    }
}
