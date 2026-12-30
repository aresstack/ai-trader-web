package demo.ui.fx.ui;

import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Tells whether a node is to be seen: it hangs in a window, and neither it nor anything around it is hidden. What a perspective
 * in the background shows and what is minimized is hidden that way; the content of a closed window hangs nowhere.
 */
public final class InSight implements AutoCloseable {
    private final Node node;
    private final Consumer<Boolean> told;
    private final List<Node> around = new ArrayList<>();
    private final ChangeListener<Object> changed = (observable, before, now) -> later();
    private boolean seen;
    private boolean looking;
    private boolean closed;

    /** @param told on the FX thread, first when the node comes into sight */
    public InSight(Node node, Consumer<Boolean> told) {
        this.node = node;
        this.told = told;
        node.sceneProperty().addListener(changed);
        later();
    }

    public boolean seen() {
        return seen;
    }

    /** A window that only moves to another place leaves its parent for a moment; nobody has to know. */
    private void later() {
        if (looking || closed) return;
        looking = true;
        Platform.runLater(this::look);
    }

    private void look() {
        looking = false;
        if (closed) return;
        follow();
        boolean now = node.getScene() != null && around.stream().allMatch(Node::isVisible);
        if (now == seen) return;
        seen = now;
        told.accept(now);
    }

    private void follow() {
        List<Node> next = new ArrayList<>();
        for (Node each = node; each != null; each = each.getParent()) next.add(each);
        if (next.equals(around)) return;
        leave();
        around.addAll(next);
        for (Node each : around) {
            each.visibleProperty().addListener(changed);
            each.parentProperty().addListener(changed);
        }
    }

    private void leave() {
        for (Node each : around) {
            each.visibleProperty().removeListener(changed);
            each.parentProperty().removeListener(changed);
        }
        around.clear();
    }

    @Override public void close() {
        closed = true;
        node.sceneProperty().removeListener(changed);
        leave();
    }
}
