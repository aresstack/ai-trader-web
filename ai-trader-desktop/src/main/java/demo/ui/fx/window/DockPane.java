package demo.ui.fx.window;

import javafx.scene.layout.Pane;

/**
 * A free-form container that hosts {@link DockWidget}s.
 * Widgets are positioned absolutely and can be dragged / resized freely.
 * They snap to the container edges and to each other.
 */
public class DockPane extends Pane {

    public DockPane() {
        setStyle("-fx-background-color: #f4f4f4;");
        // Clip children to bounds so widgets don't bleed out
        clipProperty().bind(javafx.beans.binding.Bindings.createObjectBinding(() -> {
            javafx.scene.shape.Rectangle clip = new javafx.scene.shape.Rectangle(getWidth(), getHeight());
            clip.widthProperty().bind(widthProperty());
            clip.heightProperty().bind(heightProperty());
            return clip;
        }, widthProperty(), heightProperty()));
    }

    /**
     * Adds a widget at a cascaded position (offset from existing widgets).
     */
    public void addWidget(DockWidget widget) {
        double offsetX = 20 + getChildren().size() * 30;
        double offsetY = 10 + getChildren().size() * 30;
        widget.setLayoutX(offsetX);
        widget.setLayoutY(offsetY);
        double w = widget.getPrefWidth() > 0 ? widget.getPrefWidth() : 600;
        double h = widget.getPrefHeight() > 0 ? widget.getPrefHeight() : 450;
        widget.setPrefWidth(w);
        widget.setPrefHeight(h);
        widget.resize(w, h);
        getChildren().add(widget);
        widget.bringToFront();
    }

    public void removeWidget(DockWidget widget) {
        getChildren().remove(widget);
    }
}

