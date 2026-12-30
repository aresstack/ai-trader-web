package demo.ui.fx.trading;

import demo.ui.fx.toolwindow.Icons;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** One of the numbered steps of a plan. A tick takes the place of the number once nothing is left to do in it. */
final class PlanStep extends HBox {
    private static final PseudoClass DONE = PseudoClass.getPseudoClass("done"), OPEN = PseudoClass.getPseudoClass("open");
    /** All names take the same room, so that what is entered lines up. */
    private static final double NAME_WIDTH = 74;

    private final int number;
    private final Label badge = new Label();
    private final Label name = new Label();

    PlanStep(int number, String title, Node content) {
        super(8);
        this.number = number;
        getStyleClass().add("plan-step");
        setAlignment(Pos.TOP_LEFT);
        badge.getStyleClass().add("plan-step-badge");
        badge.setAlignment(Pos.CENTER);
        badge.setMinSize(20, 20);
        badge.setPrefSize(20, 20);
        badge.setMaxSize(20, 20);
        badge.setTooltip(new Tooltip(title));
        name.setText(title);
        name.getStyleClass().add("plan-step-name");
        name.setMinWidth(NAME_WIDTH);
        name.setPrefWidth(NAME_WIDTH);
        HBox head = new HBox(6, badge, name);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setMinWidth(Region.USE_PREF_SIZE);
        head.setMinHeight(demo.ui.fx.ui.Ui.CONTROL_HEIGHT);
        head.setMaxHeight(demo.ui.fx.ui.Ui.CONTROL_HEIGHT);
        HBox.setHgrow(content, Priority.ALWAYS);
        getChildren().addAll(head, content);
        show(false, false);
    }

    /** @param open whether this is the first step in which something is missing */
    void show(boolean done, boolean open) {
        badge.setText(done ? null : String.valueOf(number));
        badge.setGraphic(done ? Icons.of(Icons.CHECK, 11) : null);
        badge.setContentDisplay(done ? ContentDisplay.GRAPHIC_ONLY : ContentDisplay.TEXT_ONLY);
        pseudoClassStateChanged(DONE, done);
        pseudoClassStateChanged(OPEN, open && !done);
    }

    /** Without room for the name the number has to do. */
    void narrow(boolean narrow) {
        if (name.isManaged() == !narrow) return;
        name.setVisible(!narrow);
        name.setManaged(!narrow);
    }
}
