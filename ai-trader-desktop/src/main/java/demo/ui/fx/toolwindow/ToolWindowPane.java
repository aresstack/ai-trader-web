package demo.ui.fx.toolwindow;

import demo.ui.fx.ui.FittedContent;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.PanelHeader;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;

/**
 * Header plus content of one open tool window. The content node belongs to the panel instance
 * and is only parented here; it moves along when the panel changes its place.
 */
final class ToolWindowPane extends BorderPane {
    private final ToolWindow tool;
    private final Node content;

    ToolWindowPane(ToolWindow tool, Node content, Runnable onHide, Runnable onFloat) {
        this.tool = tool;
        this.content = content;
        getStyleClass().add("tool-window");
        PanelHeader header = new PanelHeader(tool.title());
        header.getStyleClass().add("tool-header");
        if (tool.options() != null) header.setOptions(tool.options());
        if (onFloat != null) {
            IconButton floating = new IconButton(Icons.UNDOCK, "Als Fenster in die Mitte");
            floating.setOnAction(event -> onFloat.run());
            header.addButton(floating, PanelHeader.Stays.WITH_ROOM);
        }
        IconButton hide = new IconButton(Icons.MINIMIZE, "Ausblenden");
        hide.setOnAction(event -> onHide.run());
        header.addButton(hide, PanelHeader.Stays.ALWAYS);
        ToolHeader own = tool.header() == null ? null : tool.header().get();
        if (own != null) {
            header.titleProperty().bind(own.title());
            header.setTitleLead(own.lead());
            header.setTitleCard(own.card());
            header.setContent(own.centre(), own.beside(), own.controls());
        }
        setTop(header);
        setCenter(new FittedContent(content));
        // The column decides the width. A content that asks for more must not push the window
        // out of its column, where it would lie over its neighbours.
        setMinWidth(0);
        setMinHeight(ToolWindowLayout.MIN_TOOL_HEIGHT);
    }

    ToolWindow tool() {
        return tool;
    }

    Node content() {
        return content;
    }

    /** Give the content back so another container can take it without a stale parent. */
    void release() {
        if (getCenter() instanceof FittedContent fitted) fitted.release();
        setCenter(null);
    }
}
