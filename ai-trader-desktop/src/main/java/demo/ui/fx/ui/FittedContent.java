package demo.ui.fx.ui;

import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;

/**
 * The content of a window, given exactly the room the window has, whatever minimum it asks for; what
 * still does not fit is cut off at the window's edge instead of being painted over its neighbours.
 *
 * <p>The content belongs to its panel and is only borrowed. {@link #release()} hands it back, so that
 * the next window can take it.
 */
public final class FittedContent extends Region {
    private final Node content;

    public FittedContent(Node content) {
        this.content = content;
        getChildren().add(content);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
    }

    public void release() {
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
