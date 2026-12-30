package demo.ui.fx.panel;

import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.util.Duration;

/** Draws what may change many times a second so that it can still be read: every picture stands a moment. What the user did shows at once. */
final class CalmPicture {
    private static final Duration STANDS = Duration.millis(200);

    private final PauseTransition standing = new PauseTransition(STANDS);
    private final Runnable draw;
    private boolean asked, stopped;

    CalmPicture(Runnable draw) {
        this.draw = draw;
        standing.setOnFinished(event -> {
            if (asked) paint();
        });
    }

    /** Something has changed: draw it, now or as soon as the last picture has stood a moment. */
    void ask() {
        asked = true;
        if (!stopped && standing.getStatus() != Animation.Status.RUNNING) paint();
    }

    /** Something the user did, or a change of the state of the window. */
    void now() {
        standing.stop();
        ask();
    }

    private void paint() {
        asked = false;
        standing.playFromStart();
        draw.run();
    }

    void stop() {
        stopped = true;
        standing.stop();
    }
}
