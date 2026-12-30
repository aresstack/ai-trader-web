package demo.ui.fx.ui;

import javafx.beans.property.StringProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

/**
 * Header strip shared by tool windows and panel windows: bold title on the left ({@link WindowTitle}),
 * panel-specific actions in the middle, window controls on the right. Same height and padding everywhere.
 */
public class PanelHeader extends HBox {
    private final WindowTitle title;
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
        title = new WindowTitle(text);
        actions.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(actions, Priority.ALWAYS);
        controls.setAlignment(Pos.CENTER_RIGHT);
        panelControls.setAlignment(Pos.CENTER_RIGHT);
        getChildren().addAll(title, actions, panelControls, controls);
    }

    /** The label with the window's name, without what stands before it. */
    public Label titleLabel() {
        return title.name();
    }

    public void setTitle(String text) {
        title.nameProperty().set(text);
    }

    /** The window's name, for one that changes with what the window shows. */
    public StringProperty titleProperty() {
        return title.nameProperty();
    }

    /** What stands before the name in a window that shows an instrument, see {@link WindowTitle}. */
    public void setTitleLead(Node lead) {
        title.setLead(lead);
    }

    /** What opens below the name while the mouse rests on it, see {@link WindowTitle#setCard}. */
    public void setTitleCard(java.util.function.Supplier<? extends Node> card) {
        title.setCard(card);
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
