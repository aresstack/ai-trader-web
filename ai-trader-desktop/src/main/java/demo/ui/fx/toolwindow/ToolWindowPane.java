package demo.ui.fx.toolwindow;

import demo.ui.fx.ui.FittedContent;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.PanelHeader;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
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
        // Only panels that have options get the button; an empty menu would be a dead control.
        if (tool.options() != null && !tool.options().get().isEmpty()) {
            IconButton options = new IconButton(Icons.MORE, "Optionen");
            ContextMenu menu = new ContextMenu();
            options.setOnAction(event -> {
                menu.getItems().setAll(tool.options().get());
                menu.show(options, Side.BOTTOM, 0, 0);
            });
            header.addControl(options);
        }
        if (onFloat != null) {
            IconButton floating = new IconButton(Icons.UNDOCK, "Als Fenster in die Mitte");
            floating.setOnAction(event -> onFloat.run());
            header.addControl(floating);
        }
        IconButton hide = new IconButton(Icons.MINIMIZE, "Ausblenden");
        hide.setOnAction(event -> onHide.run());
        header.addControl(hide);
        ToolHeader own = tool.header() == null ? null : tool.header().get();
        if (own != null) {
            header.titleLabel().textProperty().bind(own.title());
            header.setTitleLead(own.lead());
            header.setTitleCard(own.card());
            if (own.centre() != null) header.setCentre(own.centre(), own.beside(), own.controls());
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
