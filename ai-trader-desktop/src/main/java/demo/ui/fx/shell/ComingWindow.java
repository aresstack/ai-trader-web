package demo.ui.fx.shell;

import demo.ui.fx.ui.Ui;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

/**
 * The place of a window that is about to be built: its frame and its name, where it will stand. So the desk has its order
 * from the first moment, and nothing jumps when the windows fill one after another.
 */
final class ComingWindow extends Region {
    private final HBox bar;

    ComingWindow(String name) {
        Label title = new Label(name);
        title.getStyleClass().add("title");
        bar = new HBox(title);
        bar.getStyleClass().add("panel-header");
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(0, 8, 0, 8));
        getStyleClass().add("panel-frame");
        getChildren().add(bar);
        setManaged(false);
    }

    @Override protected void layoutChildren() {
        bar.resizeRelocate(0, 0, getWidth(), Ui.HEADER_HEIGHT);
    }
}
