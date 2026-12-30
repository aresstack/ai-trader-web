package demo.ui.fx.research.insight;

import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** A line with more below it, which a click shows and hides. */
final class Fold extends VBox {
    private final IconButton arrow = AdvisorMay.press(new IconButton(InsightIcons.CHEVRON_RIGHT, ""));
    private final Supplier<Region> making;
    private final String name;
    private Region more;
    private Consumer<Boolean> opened = open -> { };

    /**
     * @param name   what is opened, for whoever does not see it: "Kursbild, Demo Chip AG"
     * @param head   stays; takes the width
     * @param beside stands at the right of it; null for nothing
     * @param more   built when it is opened for the first time
     */
    Fold(String name, Region head, Node beside, Supplier<Region> more) {
        this.name = name;
        this.making = more;
        getStyleClass().add("fold");
        setMinWidth(0);
        head.setMinWidth(0);
        HBox.setHgrow(head, Priority.ALWAYS);
        HBox line = new HBox(4, arrow, head);
        if (beside != null) line.getChildren().add(beside);
        line.setAlignment(Pos.TOP_LEFT);
        line.getStyleClass().add("fold-head");
        line.setMinWidth(0);
        arrow.setOnAction(event -> turn());
        // What has a click of its own does not fold the line as well.
        arrow.addEventHandler(MouseEvent.MOUSE_CLICKED, MouseEvent::consume);
        if (beside instanceof ButtonBase) beside.addEventHandler(MouseEvent.MOUSE_CLICKED, MouseEvent::consume);
        line.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress()) turn();
        });
        getChildren().add(line);
        said();
    }

    /** Told when the user has opened or closed it. */
    void onOpened(Consumer<Boolean> listener) {
        opened = listener;
    }

    boolean open() {
        return more != null && more.isVisible();
    }

    private void turn() {
        open(!open());
        opened.accept(open());
    }

    void open(boolean open) {
        if (open && more == null) {
            more = making.get();
            more.getStyleClass().add("fold-more");
            more.managedProperty().bind(more.visibleProperty());
            getChildren().add(more);
        }
        if (more != null) more.setVisible(open);
        said();
    }

    private void said() {
        arrow.setIcon(open() ? Icons.CHEVRON_DOWN : InsightIcons.CHEVRON_RIGHT);
        arrow.setAccessibleText(name);
        arrow.setTooltipText(name + (open() ? ": zuklappen" : ": aufklappen"));
    }
}
