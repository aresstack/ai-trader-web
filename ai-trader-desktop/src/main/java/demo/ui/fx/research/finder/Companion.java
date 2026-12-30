package demo.ui.fx.research.finder;

import demo.ui.fx.ui.Ui;
import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.stage.Popup;
import javafx.stage.Screen;
import javafx.stage.Window;

/**
 * A card that stands beside the part of a window it belongs to and stays while the user works there: to the right of
 * it, otherwise to the left, and only where neither has room below the button that opened it. It goes when the user
 * turns to something else, with Escape, or by that button.
 */
final class Companion {
    private static final double GAP = 4;

    private final Region owner;
    private final Popup popup = new Popup();
    private final EventHandler<MouseEvent> elsewhere = event -> {
        if (!inside(event.getTarget())) hide();
    };
    private final ChangeListener<Boolean> away = (observable, before, focused) -> {
        if (before && !focused) hide();
    };
    private Scene watched;
    private Window window;

    /**
     * @param owner where a click leaves the card open
     * @param card  what it shows
     */
    Companion(Region owner, Region card) {
        this.owner = owner;
        popup.getContent().add(card);
        popup.setAutoHide(false);
        popup.setHideOnEscape(true);
        popup.setOnHidden(event -> unwatch());
    }

    boolean isShowing() {
        return popup.isShowing();
    }

    Popup popup() {
        return popup;
    }

    /** @param button what opened it: the card stands there when there is no room beside the window */
    void show(Node button, double width, double height) {
        if (owner.getScene() == null || owner.getScene().getWindow() == null) return;
        Bounds place = owner.localToScreen(owner.getLayoutBounds());
        Rectangle2D screen = Screen.getScreensForRectangle(place.getMinX(), place.getMinY(), place.getWidth(), place.getHeight()).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        double right = place.getMaxX() + GAP, left = place.getMinX() - GAP - width;
        double y = Math.max(screen.getMinY(), Math.min(place.getMinY(), screen.getMaxY() - height));
        if (right + width <= screen.getMaxX()) popup.show(owner, right, y);
        else if (left >= screen.getMinX()) popup.show(owner, left, y);
        else Ui.showUnder(popup, button, width, height);
        watch();
    }

    void hide() {
        popup.hide();
    }

    private void watch() {
        unwatch();
        watched = owner.getScene();
        window = watched.getWindow();
        watched.addEventFilter(MouseEvent.MOUSE_PRESSED, elsewhere);
        window.focusedProperty().addListener(away);
    }

    private void unwatch() {
        if (watched != null) watched.removeEventFilter(MouseEvent.MOUSE_PRESSED, elsewhere);
        if (window != null) window.focusedProperty().removeListener(away);
        watched = null;
        window = null;
    }

    private boolean inside(Object target) {
        Node at = target instanceof Node node ? node : null;
        while (at != null && at != owner) at = at.getParent();
        return at != null;
    }
}
