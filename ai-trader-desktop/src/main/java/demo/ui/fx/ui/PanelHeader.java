package demo.ui.fx.ui;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/**
 * Header strip shared by tool windows and panel windows: bold title on the left, panel-specific
 * actions in the middle, window controls on the right. Same height and padding everywhere.
 */
public class PanelHeader extends HBox {
    private final Label title = new Label();
    private final HBox actions = new HBox(Ui.GAP / 2);
    private final HBox panelControls = new HBox(2);
    private final HBox controls = new HBox(2);

    public PanelHeader(String text) {
        super(4);
        getStyleClass().add("panel-header");
        setAlignment(Pos.CENTER_LEFT);
        setMinHeight(Ui.HEADER_HEIGHT);
        setPrefHeight(Ui.HEADER_HEIGHT);
        setMaxHeight(Ui.HEADER_HEIGHT);
        title.setText(text);
        title.getStyleClass().add("title");
        title.setMinWidth(Region.USE_PREF_SIZE);
        actions.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(actions, Priority.ALWAYS);
        controls.setAlignment(Pos.CENTER_RIGHT);
        panelControls.setAlignment(Pos.CENTER_RIGHT);
        getChildren().addAll(title, actions, panelControls, controls);
    }

    public Label titleLabel() {
        return title;
    }

    public void setTitle(String text) {
        title.setText(text);
    }

    /** Left-aligned area next to the title for panel-specific controls. */
    public HBox actions() {
        return actions;
    }

    /** Right-aligned area for window controls such as hide, maximize, undock, close. */
    public HBox controls() {
        return controls;
    }

    /**
     * Puts a node of the panel into the middle of the bar, see {@link HeaderCentre}, the panel's main action
     * directly beside the title and its other buttons before the window buttons, set apart by a line.
     */
    public void setCentre(Node centre, java.util.List<Node> besideTitle, java.util.List<Node> ownControls) {
        actions.getChildren().setAll(besideTitle);
        panelControls.getChildren().setAll(ownControls);
        if (!ownControls.isEmpty()) panelControls.getChildren().add(HeaderCentre.separator());
        HeaderCentre.install(this, title, actions, centre, ownControls.isEmpty() ? null : panelControls, controls);
    }

    public PanelHeader addControl(Node control) {
        controls.getChildren().add(control);
        return this;
    }
}
