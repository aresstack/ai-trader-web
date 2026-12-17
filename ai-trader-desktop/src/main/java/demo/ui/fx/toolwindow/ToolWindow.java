package demo.ui.fx.toolwindow;

import javafx.scene.Node;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * A registrable tool window: identity, title, line icon and lazily created content.
 *
 * @param icon SVG path data drawn as a stroked line icon on a 24x24 grid
 */
public record ToolWindow(String id, String title, String icon, ToolPlacement defaultPlacement,
                         Supplier<Node> content) {
    public ToolWindow {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(icon, "icon");
        Objects.requireNonNull(defaultPlacement, "defaultPlacement");
        Objects.requireNonNull(content, "content");
    }
}
