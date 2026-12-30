package demo.ui.fx.ui;

import com.aresstack.aitrader.application.port.Subscription;
import javafx.beans.InvalidationListener;
import javafx.scene.Node;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Whether anybody can see a node. A perspective in the background is not in the window at all; a tab that is not chosen and
 * a folded part stay in it, so that switching takes no time, but they are hidden. Whatever draws or moves there by itself
 * costs time with every frame, although nobody sees it: a chart that is hidden draws when it is seen again, and an animation
 * stands still.
 */
public final class OnScreen implements Subscription {
    private final Node node;
    private final Consumer<Boolean> told;
    private final InvalidationListener change = ignored -> look();
    /** The node and everything around it, as it was looked at last. */
    private final List<Node> way = new ArrayList<>();
    private boolean seen;
    private boolean closed;

    private OnScreen(Node node, Consumer<Boolean> told) {
        this.node = node;
        this.told = told;
        node.sceneProperty().addListener(change);
        follow();
        seen = seen(node);
    }

    /** True while the node or something around it is switched off. A node outside of any window is not hidden by that alone. */
    public static boolean hidden(Node node) {
        for (Node each = node; each != null; each = each.getParent()) if (!each.isVisible()) return true;
        return false;
    }

    /** True while the node is part of a window and nothing hides it. */
    public static boolean seen(Node node) {
        return node.getScene() != null && !hidden(node);
    }

    /**
     * Tells each time the node comes into view or goes out of it, not what it is now. It follows the node to wherever it is
     * moved. Ends with {@link #close()} or together with the node.
     */
    public static OnScreen follow(Node node, Consumer<Boolean> told) {
        return new OnScreen(node, told);
    }

    private void look() {
        if (closed) return;
        follow();
        boolean now = seen(node);
        if (now == seen) return;
        seen = now;
        told.accept(now);
    }

    /** Listens to everything that can hide the node; only what changed on the way is touched. */
    private void follow() {
        List<Node> now = new ArrayList<>();
        for (Node each = node; each != null; each = each.getParent()) now.add(each);
        if (now.equals(way)) return;
        for (Node each : way) if (!now.contains(each)) leave(each);
        for (Node each : now) {
            if (way.contains(each)) continue;
            each.visibleProperty().addListener(change);
            each.parentProperty().addListener(change);
        }
        way.clear();
        way.addAll(now);
    }

    private void leave(Node each) {
        each.visibleProperty().removeListener(change);
        each.parentProperty().removeListener(change);
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        node.sceneProperty().removeListener(change);
        way.forEach(this::leave);
        way.clear();
    }
}
