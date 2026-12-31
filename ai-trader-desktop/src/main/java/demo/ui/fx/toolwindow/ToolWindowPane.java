package demo.ui.fx.toolwindow;

import demo.ui.fx.ui.FittedContent;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.PanelHeader;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;

/**
 * Header plus content of one open tool window. The content node belongs to the panel instance
 * and is only parented here; it moves along when the panel changes its place. Until the content
 * is there the window stands at its place with its plain name.
 */
final class ToolWindowPane extends BorderPane {
    private final ToolWindow tool;
    private final PanelHeader header;
    private Node content;

    ToolWindowPane(ToolWindow tool, Runnable onHide, Runnable onFloat) {
        this.tool = tool;
        getStyleClass().add("tool-window");
        header = new PanelHeader(tool.title());
        header.getStyleClass().add("tool-header");
        if (onFloat != null) {
            IconButton floating = new IconButton(Icons.UNDOCK, "Als Fenster in die Mitte");
            floating.setOnAction(event -> onFloat.run());
            header.addButton(floating, PanelHeader.Stays.WITH_ROOM);
        }
        IconButton hide = new IconButton(Icons.MINIMIZE, "Ausblenden");
        hide.setOnAction(event -> onHide.run());
        header.addButton(hide, PanelHeader.Stays.ALWAYS);
        setTop(header);
        // The column decides the width. A content that asks for more must not push the window
        // out of its column, where it would lie over its neighbours.
        setMinWidth(0);
        setMinHeight(ToolWindowLayout.MIN_TOOL_HEIGHT);
    }

    /** Takes the content, and what the tool puts into the bar of its window and into its menu. */
    void fill(Node content) {
        this.content = content;
        // Only now: asking what the menu offers builds the window.
        if (tool.options() != null) header.setOptions(tool.options());
        ToolHeader own = tool.header() == null ? null : tool.header().get();
        if (own != null) {
            header.titleProperty().bind(own.title());
            header.setTitleLead(own.lead());
            header.setTitleCard(own.card());
            header.setContent(own.centre(), own.beside(), own.controls());
        }
        setCenter(new FittedContent(content));
    }

    PanelHeader bar() {
        return header;
    }

    ToolWindow tool() {
        return tool;
    }

    /** Null while the window waits for it. */
    Node content() {
        return content;
    }

    /** Give the content back so another container can take it without a stale parent. */
    void release() {
        if (getCenter() instanceof FittedContent fitted) fitted.release();
        setCenter(null);
    }
}
