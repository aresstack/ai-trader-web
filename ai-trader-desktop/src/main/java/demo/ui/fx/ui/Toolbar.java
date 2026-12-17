package demo.ui.fx.ui;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** One toolbar row: fixed height, vertically centred controls, uniform gaps. */
public class Toolbar extends HBox {
    public Toolbar(Node... children) {
        super(Ui.GAP, children);
        getStyleClass().add("toolbar");
        setAlignment(Pos.CENTER_LEFT);
        setMinHeight(Ui.TOOLBAR_HEIGHT);
        setPrefHeight(Ui.TOOLBAR_HEIGHT);
        setMaxHeight(Ui.TOOLBAR_HEIGHT);
    }

    /** Push the following controls to the right edge. */
    public Toolbar spacer() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        getChildren().add(spacer);
        return this;
    }

    /** Let one control take the remaining width, e.g. a search field. */
    public Toolbar grow(Node child) {
        HBox.setHgrow(child, Priority.ALWAYS);
        if (child instanceof Region region) region.setMaxWidth(Double.MAX_VALUE);
        return this;
    }

    public Toolbar separator() {
        getChildren().add(new ToolbarSeparator());
        return this;
    }
}
