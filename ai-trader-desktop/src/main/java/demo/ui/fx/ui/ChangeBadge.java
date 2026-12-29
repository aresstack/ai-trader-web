package demo.ui.fx.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Circle;
import javafx.scene.shape.SVGPath;

/**
 * The change of a price as one sign: a round disc, green with an arrow up, red with an arrow down, grey
 * with a dash at no change, and behind it the percentage, which then needs no plus or minus. The same
 * sign everywhere a change is shown, so it is read at a glance.
 */
public final class ChangeBadge extends HBox {
    private final SVGPath arrow = new SVGPath();

    /** @param text the label behind the sign; its text is the owner's */
    public ChangeBadge(Label text) {
        super(5);
        Circle disc = new Circle(7.5);
        disc.getStyleClass().add("disc");
        arrow.getStyleClass().add("arrow");
        StackPane badge = new StackPane(disc, arrow);
        badge.getStyleClass().add("change-badge");
        text.setMinWidth(Region.USE_PREF_SIZE);
        getChildren().addAll(badge, text);
        setAlignment(Pos.CENTER_LEFT);
        setMinWidth(Region.USE_PREF_SIZE);
        getStyleClass().add("change-box");
        show(0);
    }

    /** @param direction above zero for up, below for down, zero for no change */
    public void show(int direction) {
        getStyleClass().removeAll("up", "down", "flat");
        getStyleClass().add(direction > 0 ? "up" : direction < 0 ? "down" : "flat");
        arrow.setContent(direction > 0 ? "M-3.2 1.4 L0 -2.2 L3.2 1.4" : direction < 0 ? "M-3.2 -1.4 L0 2.2 L3.2 -1.4" : "M-3 0 L3 0");
    }
}
