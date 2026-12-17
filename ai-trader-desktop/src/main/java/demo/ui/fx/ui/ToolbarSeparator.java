package demo.ui.fx.ui;

import javafx.scene.layout.Region;

/** Thin vertical rule between toolbar groups. */
public final class ToolbarSeparator extends Region {
    public ToolbarSeparator() {
        getStyleClass().add("toolbar-separator");
        setMinSize(1, Ui.CONTROL_HEIGHT - 8);
        setPrefSize(1, Ui.CONTROL_HEIGHT - 8);
        setMaxSize(1, Ui.CONTROL_HEIGHT - 8);
    }
}
