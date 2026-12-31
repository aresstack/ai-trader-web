package demo.ui.fx.window;

import demo.ui.fx.window.SnapGesture.Result;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SnapGestureTest {
    @Test void theSecondButtonTogglesTheZonesAndItsReleaseKeepsThem() {
        SnapGesture gesture = new SnapGesture();
        assertEquals(Result.IGNORED, gesture.primaryPressed());
        assertEquals(Result.DRAG_STARTED, gesture.dragged(true));
        assertEquals(Result.IGNORED, gesture.dragged(true), "later moves only move");
        assertEquals(Result.ZONES_SHOWN, gesture.secondaryPressed(true), "first click: zones on");
        assertEquals(Result.IGNORED, gesture.secondaryReleased());
        assertTrue(gesture.zonesShown(), "the zones stay after the second button is released");
        assertTrue(gesture.dragging(), "and the drag goes on");
        assertEquals(Result.ZONES_HIDDEN, gesture.secondaryPressed(true), "second click: zones off");
        assertEquals(Result.IGNORED, gesture.secondaryReleased());
        assertTrue(gesture.dragging(), "hiding the zones does not end the drag");
        assertEquals(Result.ZONES_SHOWN, gesture.secondaryPressed(true), "third click: on again");
        assertEquals(Result.DROPPED_IN_ZONE, gesture.primaryReleased(), "released with the zones shown: snap");
        assertFalse(gesture.dragging());
        assertFalse(gesture.zonesShown());
    }

    @Test void withoutTheZonesTheDropIsAPlainMove() {
        SnapGesture gesture = new SnapGesture();
        gesture.primaryPressed();
        gesture.dragged(true);
        gesture.secondaryPressed(true);
        gesture.secondaryPressed(true);
        assertEquals(Result.DROPPED, gesture.primaryReleased());
    }

    @Test void theSecondButtonBeforeTheFirstMoveStartsTheDrag() {
        SnapGesture gesture = new SnapGesture();
        gesture.primaryPressed();
        assertEquals(Result.ZONES_SHOWN, gesture.secondaryPressed(true));
        assertTrue(gesture.dragging());
        assertEquals(Result.IGNORED, gesture.dragged(true), "the drag is already running");
    }

    @Test void theSecondButtonAloneAndADragWithoutTheFirstButtonMeanNothing() {
        SnapGesture gesture = new SnapGesture();
        assertEquals(Result.IGNORED, gesture.secondaryPressed(false));
        assertFalse(gesture.dragging());
        assertEquals(Result.IGNORED, gesture.dragged(false));
        assertEquals(Result.IGNORED, gesture.primaryReleased(), "a click without a drag");
    }

    @Test void aDragThatBeganElsewhereMovesNothing() {
        SnapGesture gesture = new SnapGesture();
        assertEquals(Result.IGNORED, gesture.dragged(true), "the button went down in another window");
        assertEquals(Result.IGNORED, gesture.secondaryPressed(true));
        assertFalse(gesture.dragging());
        assertEquals(Result.IGNORED, gesture.primaryReleased());
        gesture.primaryPressed();
        gesture.dragged(true);
        gesture.primaryReleased();
        assertEquals(Result.IGNORED, gesture.dragged(true), "nor after the window was let go");
    }

    @Test void escapeCancelsOnlyARunningDrag() {
        SnapGesture gesture = new SnapGesture();
        assertEquals(Result.IGNORED, gesture.escape());
        gesture.primaryPressed();
        gesture.dragged(true);
        gesture.secondaryPressed(true);
        assertEquals(Result.CANCELLED, gesture.escape());
        assertFalse(gesture.zonesShown());
        assertEquals(Result.IGNORED, gesture.primaryReleased(), "the release after a cancel drops nothing");
    }
}
