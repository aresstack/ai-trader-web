package demo.ui.fx.ui;

import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.stage.Popup;
import javafx.stage.Screen;

/** Where a card opens that tells more about what the mouse rests on: {@link TermCard}, {@link InstrumentCard}. */
final class CardPlace {
    private static final double GAP = 2, EDGE = 6;

    private CardPlace() {
    }

    /** Opens the card, or moves an open one, below its anchor; above it where there is no room below. It never leaves the screen. */
    static void show(Popup card, Node anchor) {
        Bounds place = anchor.localToScreen(anchor.getLayoutBounds());
        if (place == null) return;
        if (!card.isShowing()) card.show(anchor, place.getMinX(), place.getMaxY() + GAP);
        // Only now does the card know its size.
        Rectangle2D screen = Screen.getScreensForRectangle(place.getMinX(), place.getMinY(), 1, 1).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        double x = Math.max(screen.getMinX() + EDGE, Math.min(place.getMinX(), screen.getMaxX() - card.getWidth() - EDGE));
        boolean below = place.getMaxY() + GAP + card.getHeight() <= screen.getMaxY() - EDGE;
        card.setX(x);
        card.setY(below ? place.getMaxY() + GAP : place.getMinY() - GAP - card.getHeight());
    }
}
