package demo.ui.fx.chart;

import demo.ui.fx.ui.OnScreen;
import javafx.scene.Parent;

/**
 * Paints a canvas at most once per frame. Whatever changes the picture only asks for a pass;
 * the pass itself runs in the next layout phase, so ten changes between two frames (a burst of
 * mouse movements, candles plus indicators plus markers of one update) cost one pass.
 *
 * <p>The node is unmanaged and has no bounds: asking it for a layout pass reaches the window's
 * frame without making the panes around the canvas lay themselves out again. A snapshot or an
 * explicit {@code layout()} of any ancestor runs a pending pass as well.
 *
 * <p>While nobody can see the canvas, in a tab that is not chosen or in a perspective in the background, nothing is
 * painted, however many prices arrive. The pass that is due then runs in the frame in which the canvas is seen again.
 */
final class FramePaint extends Parent {
    private final Runnable paint;
    /** There while a pass waits for the canvas to be seen again. */
    private OnScreen hidden;
    /**
     * The second way to the next frame. A layout request only reaches the window while every node
     * above still counts as laid out; one that was marked during a layout pass and not visited
     * again swallows it, and the pass would wait for whatever lays that node out next. The timer
     * runs at the start of the next frame in any case.
     */
    private final javafx.animation.AnimationTimer nextFrame = new javafx.animation.AnimationTimer() {
        @Override public void handle(long now) {
            stop();
            paintIfSeen();
        }
    };

    FramePaint(Runnable paint) {
        this.paint = paint;
        setManaged(false);
        setMouseTransparent(true);
    }

    /** Ask for a pass in the next frame; without a window the owner paints when it is read. */
    void request() {
        if (OnScreen.hidden(this)) {
            paintWhenSeen();
            return;
        }
        requestLayout();
        if (getScene() != null) nextFrame.start();
    }

    @Override protected void layoutChildren() {
        paintIfSeen();
    }

    private void paintIfSeen() {
        if (OnScreen.hidden(this)) paintWhenSeen();
        else paint.run();
    }

    private void paintWhenSeen() {
        if (hidden != null) return;
        hidden = OnScreen.follow(this, seen -> {
            if (!seen) return;
            hidden.close();
            hidden = null;
            request();
        });
    }
}
