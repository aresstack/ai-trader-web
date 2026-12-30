package demo.ui.fx.toolwindow;

import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

import java.util.List;
import java.util.function.Supplier;

/**
 * What a tool window's content puts into the window's title bar instead of the plain name.
 *
 * @param title    the name in the bar, which may change with what the window shows
 * @param lead     what stands before the name in a window that shows an instrument; null for the name alone
 * @param beside   what stands directly after the name of a window with a centre, e.g. the content's main action
 * @param centre   a node in the middle of the bar that may hang out below it; may be null
 * @param controls the content's own controls; what has no room in the bar is in the window's menu
 * @param card     what opens below the name while the mouse rests on it; gives null for nothing
 */
public record ToolHeader(ObservableValue<String> title, Node lead, List<Node> beside, Node centre, List<Node> controls,
                         Supplier<? extends Node> card) {
    public ToolHeader(ObservableValue<String> title, Node lead, List<Node> beside, Node centre, List<Node> controls) {
        this(title, lead, beside, centre, controls, () -> null);
    }

    /** The header of a window without an instrument. */
    public ToolHeader(ObservableValue<String> title, List<Node> beside, Node centre, List<Node> controls) {
        this(title, null, beside, centre, controls);
    }
}
