package demo.ui.fx.chart;

import javafx.scene.Parent;

/**
 * Paints a canvas at most once per frame. Whatever changes the picture only asks for a pass;
 * the pass itself runs in the next layout phase, so ten changes between two frames (a burst of
 * mouse movements, candles plus indicators plus markers of one update) cost one pass.
 *
 * <p>The node is unmanaged and has no bounds: asking it for a layout pass reaches the window's
 * frame without making the panes around the canvas lay themselves out again. A snapshot or an
 * explicit {@code layout()} of any ancestor runs a pending pass as well.
 */
final class FramePaint extends Parent {
    private final Runnable paint;

    FramePaint(Runnable paint) {
        this.paint = paint;
        setManaged(false);
        setMouseTransparent(true);
    }

    /** Ask for a pass in the next frame; without a window the owner paints when it is read. */
    void request() {
        requestLayout();
    }

    @Override protected void layoutChildren() {
        paint.run();
    }
}
