package demo.ui.fx.toolwindow;

import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.PanelHeader;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;

/** Header plus content of one open tool window; the content node is created once and kept. */
final class ToolWindowPane extends BorderPane {
    private final ToolWindow tool;
    private final Node content;

    ToolWindowPane(ToolWindow tool, Node content, Runnable onHide) {
        this.tool = tool;
        this.content = content;
        getStyleClass().add("tool-window");
        PanelHeader header = new PanelHeader(tool.title());
        header.getStyleClass().add("tool-header");
        IconButton hide = new IconButton(Icons.MINIMIZE, "Ausblenden");
        hide.setOnAction(event -> onHide.run());
        header.addControl(hide);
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
