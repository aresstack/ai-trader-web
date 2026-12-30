package demo.ui.fx.ui;

import javafx.animation.PauseTransition;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Screen;
import javafx.util.Duration;

/**
 * The card that explains a term beside the place where it stands. A JavaFX tooltip goes as soon as the mouse leaves
 * its field, so nothing in it could be clicked; this one stays while the mouse is on its way to it and over it.
 */
final class TermCard {
    /** So long the mouse may be between the field and the card. */
    private static final double BRIDGE = 260;
    private static final double GAP = 2, EDGE = 6;
    private static TermCard shared;

    private final Popup popup = new Popup();
    private final Label name = new Label();
    private final Label text = new Label();
    private final Hyperlink more = new Hyperlink("Mehr");
    private final VBox card = new VBox(name, text, more);
    private final PauseTransition opening = new PauseTransition();
    private final PauseTransition closing = new PauseTransition(Duration.millis(BRIDGE));
    private Node field;

    private TermCard() {
        card.getStyleClass().add("term-card");
        name.getStyleClass().add("term-name");
        text.setWrapText(true);
        text.setMaxWidth(340);
        text.setMinHeight(Region.USE_PREF_SIZE);
        more.managedProperty().bind(more.visibleProperty());
        more.setOnAction(event -> {
            String term = Terms.termOf(field).orElse("");
            hide();
            if (Terms.more() != null) Terms.more().accept(term);
        });
        popup.getContent().add(card);
        popup.setAutoHide(true);
        popup.setHideOnEscape(true);
        card.addEventHandler(MouseEvent.MOUSE_ENTERED, event -> closing.stop());
        card.addEventHandler(MouseEvent.MOUSE_EXITED, event -> closing.playFromStart());
        opening.setOnFinished(event -> show());
        closing.setOnFinished(event -> hide());
    }

    private static TermCard get() {
        if (shared == null) shared = new TermCard();
        return shared;
    }

    /** Shows the card when the mouse rests on this node. */
    static void watch(Node node) {
        node.addEventHandler(MouseEvent.MOUSE_ENTERED, event -> entered(node));
        node.addEventHandler(MouseEvent.MOUSE_EXITED, event -> get().left(node));
        // Whoever presses or scrolls works with the field and does not read about it.
        node.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> get().hide());
        node.addEventHandler(ScrollEvent.SCROLL, event -> get().hide());
    }

    static void entered(Node node) {
        get().enter(node);
    }

    private void enter(Node node) {
        closing.stop();
        if (node == field && popup.isShowing()) return;
        hide();
        if (Terms.explanation(node).isEmpty()) return;
        field = node;
        opening.setDuration(Duration.millis(Math.max(1, TooltipDelay.get().millis())));
        opening.playFromStart();
    }

    private void left(Node node) {
        opening.stop();
        if (popup.isShowing()) closing.playFromStart();
    }

    private void hide() {
        opening.stop();
        closing.stop();
        popup.hide();
    }

    private void show() {
        Node node = field;
        String explanation = node == null || node.getScene() == null || node.getScene().getWindow() == null ? null : Terms.explanation(node).orElse(null);
        if (explanation == null) return;
        name.setText(Terms.termOf(node).orElse(""));
        text.setText(explanation);
        more.setVisible(Terms.more() != null);
        Bounds place = node.localToScreen(node.getLayoutBounds());
        if (place == null) return;
        popup.show(node, place.getMinX(), place.getMaxY() + GAP);
        // Only now does the card know its size.
        Rectangle2D screen = Screen.getScreensForRectangle(place.getMinX(), place.getMinY(), 1, 1).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        double x = Math.max(screen.getMinX() + EDGE, Math.min(place.getMinX(), screen.getMaxX() - popup.getWidth() - EDGE));
        boolean below = place.getMaxY() + GAP + popup.getHeight() <= screen.getMaxY() - EDGE;
        popup.setX(x);
        popup.setY(below ? place.getMaxY() + GAP : place.getMinY() - GAP - popup.getHeight());
    }

    /** The card on screen, or null; for tests. */
    static VBox showing() {
        return shared != null && shared.popup.isShowing() ? shared.card : null;
    }
}
