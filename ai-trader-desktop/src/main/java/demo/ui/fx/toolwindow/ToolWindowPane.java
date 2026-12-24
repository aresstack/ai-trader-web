package demo.ui.fx.toolwindow;

import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.PanelHeader;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;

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
        setTop(header);
        setCenter(new Fitted(content));
        // The column decides the width. A content that asks for more must not push the window
        // out of its column, where it would lie over its neighbours.
        setMinWidth(0);
        setMinHeight(ToolWindowLayout.MIN_TOOL_HEIGHT);
        // Never claim more width than the column has: a split pane centres an item that is wider than
        // its cell, which slid a wide panel (the news filters) to the left under the central area.
        // With no minimum the pane starts at the column's left edge and the content is cut on the right.
        setMinWidth(0);
    }

    ToolWindow tool() {
        return tool;
    }

    Node content() {
        return content;
    }

    /** Give the content back so another container can take it without a stale parent. */
    void release() {
        if (getCenter() instanceof Fitted fitted) fitted.release();
        setCenter(null);
    }

    /**
     * Gives the content exactly the room the window has, whatever minimum the content asks for,
     * and cuts off what still does not fit.
     */
    private static final class Fitted extends Region {
        private final Node content;

        Fitted(Node content) {
            this.content = content;
            getChildren().add(content);
            Rectangle clip = new Rectangle();
            clip.widthProperty().bind(widthProperty());
            clip.heightProperty().bind(heightProperty());
            setClip(clip);
        }

        void release() {
            getChildren().clear();
        }

        @Override protected double computeMinWidth(double height) {
            return 0;
        }

        @Override protected double computeMinHeight(double width) {
            return 0;
        }

        @Override protected double computePrefWidth(double height) {
            return content.prefWidth(height);
        }

        @Override protected double computePrefHeight(double width) {
            return content.prefHeight(width);
        }

        @Override protected void layoutChildren() {
            if (content.getParent() == this) content.resizeRelocate(0, 0, getWidth(), getHeight());
        }
    }
}
