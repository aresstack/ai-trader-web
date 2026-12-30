package demo.ui.fx;

import demo.ui.fx.present.AdvisorMay;
import javafx.application.Platform;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.function.Supplier;

/**
 * Keeps the order button in reach while the ticket is higher than its window: as long as the row with the button is
 * below the lower edge, this bar stands there with the same button, what the order comes to, and what speaks against
 * it. It lies over the ticket instead of taking room from it, so nothing moves under the user's hand.
 */
final class SendBar extends VBox {
    private final ScrollPane scroll;
    private final Region row;
    private final Supplier<Button> main;
    private final Button press = new Button();

    /**
     * @param row  the row of the ticket with the buttons
     * @param main the one of them the user needs at the moment
     */
    SendBar(ScrollPane scroll, Region row, Supplier<Button> main, ObservableValue<String> total, ObservableValue<String> message) {
        super(4);
        this.scroll = scroll;
        this.row = row;
        this.main = main;
        getStyleClass().add("send-bar");
        setMaxHeight(USE_PREF_SIZE);
        press.setId("order-send-in-reach");
        press.setMinWidth(USE_PREF_SIZE);
        press.setTooltip(new Tooltip());
        press.setOnAction(event -> main.get().fire());
        Label sum = new Label();
        sum.setId("order-total-in-reach");
        sum.textProperty().bind(total);
        Label problem = new Label();
        problem.setWrapText(true);
        problem.getStyleClass().add("caption");
        problem.textProperty().bind(message);
        problem.visibleProperty().bind(problem.textProperty().isNotEmpty());
        problem.managedProperty().bind(problem.visibleProperty());
        HBox line = new HBox(10, press, sum);
        line.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(problem, line);
        scroll.addEventFilter(KeyEvent.KEY_RELEASED, event -> {
            if (event.getCode() == KeyCode.TAB && event.getTarget() instanceof Node field) reveal(field);
        });
        scroll.heightProperty().addListener((observable, before, now) -> place());
        row.localToSceneTransformProperty().addListener((observable, before, now) -> place());
        place();
    }

    /** Scrolls down as far as it takes to see all of this part of the ticket, below the edge or behind this bar. */
    void reveal(Node part) {
        Platform.runLater(() -> {
            Region ticket = (Region) scroll.getContent();
            ticket.applyCss();
            ticket.layout();
            double room = scroll.getViewportBounds().getHeight(), hidden = ticket.getHeight() - room;
            double wanted = ticket.sceneToLocal(part.localToScene(part.getLayoutBounds())).getMaxY() - room + (isVisible() ? getHeight() : 0);
            if (hidden > 0 && wanted > scroll.getVvalue() * hidden) scroll.setVvalue(Math.min(1, wanted / hidden));
        });
    }

    /** To be called when the buttons of the ticket have changed: their names, or which of them are there. */
    void place() {
        boolean below = row.getScene() != null && shown() && scroll.sceneToLocal(row.localToScene(row.getLayoutBounds())).getMaxY() > scroll.getHeight();
        if (below) {
            Button now = main.get();
            press.setText(now.getText());
            press.setDisable(now.isDisable());
            press.getTooltip().setText(now.getTooltip() == null ? "" : now.getTooltip().getText());
        }
        // Who points at "Übungsorder senden" means the one in sight.
        for (Node button : row.getChildrenUnmodifiable()) {
            if (button instanceof Button out) AdvisorMay.read(out, below ? out.getText() + " (weiter unten)" : null);
        }
        setVisible(below);
    }

    private boolean shown() {
        for (Node step = row; step != null && step != scroll; step = step.getParent()) if (!step.isVisible()) return false;
        return true;
    }
}
