package demo.ui.fx.toolwindow;

import javafx.beans.value.ObservableValue;
import javafx.scene.Node;

import java.util.List;

/**
 * What a tool window's content puts into the window's title bar instead of the plain name.
 *
 * @param title    the name in the bar, which may change with what the window shows
 * @param beside   what stands directly after the name, e.g. the content's main action
 * @param centre   a node in the middle of the bar that may hang out below it
 * @param controls the content's other buttons, placed before the window buttons
 */
public record ToolHeader(ObservableValue<String> title, List<Node> beside, Node centre, List<Node> controls) {
}
