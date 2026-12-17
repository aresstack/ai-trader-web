package demo.ui.fx.toolwindow;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** Header plus content of one open tool window; the content node is created once and kept. */
final class ToolWindowPane extends BorderPane {
    private final ToolWindow tool;
    private final Node content;

    ToolWindowPane(ToolWindow tool, Node content, Runnable onHide) {
        this.tool = tool;
        this.content = content;
        getStyleClass().add("tool-window");
        Label title = new Label(tool.title());
        title.getStyleClass().add("tool-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button hide = new Button();
        hide.setGraphic(Icons.of(Icons.MINIMIZE, 14));
        hide.getStyleClass().add("icon-button");
        hide.setTooltip(new Tooltip("Ausblenden"));
        hide.setFocusTraversable(false);
        hide.setOnAction(event -> onHide.run());
        HBox header = new HBox(6, title, spacer, hide);
        header.getStyleClass().add("tool-header");
        header.setAlignment(Pos.CENTER_LEFT);
        setTop(header);
        setCenter(content);
        setMinHeight(ToolWindowLayout.MIN_TOOL_HEIGHT);
    }

    ToolWindow tool() {
        return tool;
    }

    Node content() {
        return content;
    }
}
