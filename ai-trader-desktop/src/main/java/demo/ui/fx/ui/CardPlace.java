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
        Rectangle2D screen = screen(place);
        double x = Math.max(screen.getMinX() + EDGE, Math.min(place.getMinX(), screen.getMaxX() - card.getWidth() - EDGE));
        boolean below = place.getMaxY() + GAP + card.getHeight() <= screen.getMaxY() - EDGE;
        card.setX(x);
        card.setY(below ? place.getMaxY() + GAP : place.getMinY() - GAP - card.getHeight());
    }

    /** Opens the card for one entry on the right of its list, or on the left where the screen ends there; level with the entry. */
    static void beside(Popup card, Node entry, Node list) {
        Bounds place = entry.localToScreen(entry.getLayoutBounds()), whole = list.localToScreen(list.getLayoutBounds());
        if (place == null || whole == null) return;
        if (!card.isShowing()) card.show(entry, whole.getMaxX() + GAP, place.getMinY());
        Rectangle2D screen = screen(place);
        boolean right = whole.getMaxX() + GAP + card.getWidth() <= screen.getMaxX() - EDGE;
        card.setX(right ? whole.getMaxX() + GAP : Math.max(screen.getMinX() + EDGE, whole.getMinX() - GAP - card.getWidth()));
        card.setY(Math.max(screen.getMinY() + EDGE, Math.min(place.getMinY(), screen.getMaxY() - card.getHeight() - EDGE)));
    }

    private static Rectangle2D screen(Bounds place) {
        return Screen.getScreensForRectangle(place.getMinX(), place.getMinY(), 1, 1).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
    }
}
