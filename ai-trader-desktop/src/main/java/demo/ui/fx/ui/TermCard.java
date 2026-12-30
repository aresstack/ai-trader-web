package demo.ui.fx.ui;

import javafx.animation.PauseTransition;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * The card that explains a term beside the place where it stands. A JavaFX tooltip goes as soon as the mouse leaves
 * its field, so nothing in it could be clicked; this one stays while the mouse is on its way to it and over it.
 */
final class TermCard {
    /** So long the mouse may be between the field and the card. */
    private static final double BRIDGE = 260;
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
            leaveList();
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
        Node list = Terms.listOf(node).orElse(null);
        // Beside the list lies something the user has opened from it: that is what they read.
        if (list != null && Window.getWindows().stream().anyMatch(window -> window instanceof PopupWindow other && other != popup
                && other.getOwnerWindow() == node.getScene().getWindow())) return;
        name.setText(Terms.termOf(node).orElse(""));
        text.setText(explanation);
        more.setVisible(Terms.more() != null);
        if (list == null) CardPlace.show(popup, node);
        else CardPlace.beside(popup, node, list);
    }

    /** A list that opened over a window goes when the user turns to the whole entry, or it would lie on top of it. */
    private void leaveList() {
        Window window = field.getScene() == null ? null : field.getScene().getWindow();
        while (window instanceof PopupWindow list) {
            window = list.getOwnerWindow();
            list.hide();
        }
    }

    /** The card on screen, or null; for tests. */
    static VBox showing() {
        return shared != null && shared.popup.isShowing() ? shared.card : null;
    }
}
