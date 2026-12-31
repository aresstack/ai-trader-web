package demo.ui.fx.toolwindow;

import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * A registrable tool window: identity, title, line icon and lazily created content.
 *
 * @param icon    SVG path data drawn as a stroked line icon on a 24x24 grid
 * @param options menu items for the header's options button; null when the window has none
 * @param header  asked when the window is shown: what the content puts into the title bar, or null for the
 *                plain title; the supplier itself may be null
 */
public record ToolWindow(String id, String title, String icon, ToolPlacement defaultPlacement,
                         Supplier<Node> content, Supplier<List<MenuItem>> options, Supplier<ToolHeader> header) {
    public ToolWindow {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(icon, "icon");
        Objects.requireNonNull(defaultPlacement, "defaultPlacement");
        Objects.requireNonNull(content, "content");
    }

    public ToolWindow(String id, String title, String icon, ToolPlacement defaultPlacement, Supplier<Node> content) {
        this(id, title, icon, defaultPlacement, content, null, null);
    }

    public ToolWindow(String id, String title, String icon, ToolPlacement defaultPlacement, Supplier<Node> content,
                      Supplier<List<MenuItem>> options) {
        this(id, title, icon, defaultPlacement, content, options, null);
    }

    ToolWindow named(String title, String icon) {
        return new ToolWindow(id, title, icon, defaultPlacement, content, options, header);
    }
}
