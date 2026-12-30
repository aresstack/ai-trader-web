package demo.ui.fx.ui;

import javafx.animation.PauseTransition;
import javafx.scene.Node;
import javafx.scene.input.MouseEvent;
import javafx.util.Duration;

import java.util.HashSet;
import java.util.Set;

/**
 * Opens something while the mouse rests on it and closes it when the mouse has left: a card under a title, a folded
 * box. It opens after the wait every tooltip of the application has, stays while the mouse is on the place that opened
 * it or on what it opened, and bridges the short way between the two.
 */
public final class HoverIntent {
    /** Long enough to cross from the place that opens to what it opened. */
    private static final Duration BRIDGE = Duration.millis(250);

    private final Runnable open;
    private final Runnable close;
    private final PauseTransition opening = new PauseTransition();
    private final PauseTransition closing = new PauseTransition(BRIDGE);
    /** The watched places the mouse is on right now. */
    private final Set<Node> under = new HashSet<>();
    private boolean opened;

    /**
     * @param open  the mouse has come to rest
     * @param close the mouse has left, or somebody pressed; only called after {@code open}
     */
    public HoverIntent(Runnable open, Runnable close) {
        this.open = open;
        this.close = close;
        opening.setOnFinished(event -> {
            opened = true;
            open.run();
        });
        closing.setOnFinished(event -> {
            if (under.isEmpty()) shut();
        });
    }

    /** Resting here opens. */
    public HoverIntent opens(Node place) {
        place.addEventHandler(MouseEvent.MOUSE_ENTERED, event -> {
            under.add(place);
            closing.stop();
            if (opened) return;
            opening.setDuration(Duration.millis(Math.max(1, TooltipDelay.get().millis())));
            opening.playFromStart();
        });
        place.addEventHandler(MouseEvent.MOUSE_EXITED, event -> {
            opening.stop();
            left(place);
        });
        goneWith(place);
        return this;
    }

    /** Being here keeps open what the other place has opened. */
    public HoverIntent keeps(Node place) {
        place.addEventHandler(MouseEvent.MOUSE_ENTERED, event -> {
            under.add(place);
            closing.stop();
        });
        place.addEventHandler(MouseEvent.MOUSE_EXITED, event -> left(place));
        goneWith(place);
        return this;
    }

    /** A place that leaves the window takes the mouse with it without a word. */
    private void goneWith(Node place) {
        place.sceneProperty().addListener((observable, before, scene) -> {
            if (scene != null || !under.contains(place)) return;
            opening.stop();
            left(place);
        });
    }

    private void left(Node place) {
        under.remove(place);
        if (opened && under.isEmpty()) closing.playFromStart();
    }

    /** Closes at once, also while the mouse is still there: whoever presses does something else now. */
    public void shut() {
        opening.stop();
        closing.stop();
        if (!opened) return;
        opened = false;
        close.run();
    }

    /** Whether it is open because the mouse is there. */
    public boolean isOpen() {
        return opened;
    }
}
