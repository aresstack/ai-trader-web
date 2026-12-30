package demo.ui.fx.window;

import javafx.scene.layout.Pane;

/**
 * A free-form container that hosts {@link DockWidget}s.
 * Widgets are positioned absolutely and can be dragged / resized freely.
 * They snap to the container edges and to each other.
 */
public class DockPane extends Pane {

    public DockPane() {
        getStyleClass().add("dock-pane");
        // Clip children to bounds so widgets don't bleed out
        clipProperty().bind(javafx.beans.binding.Bindings.createObjectBinding(() -> {
            javafx.scene.shape.Rectangle clip = new javafx.scene.shape.Rectangle(getWidth(), getHeight());
            clip.widthProperty().bind(widthProperty());
            clip.heightProperty().bind(heightProperty());
            return clip;
        }, widthProperty(), heightProperty()));
    }

    /** Adds a widget in front of the others; its host decides where it stands. */
    public void addWidget(DockWidget widget) {
        getChildren().add(widget);
        widget.bringToFront();
    }

    public void removeWidget(DockWidget widget) {
        getChildren().remove(widget);
    }
}

