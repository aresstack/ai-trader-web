package demo.ui.fx.window;

/**
 * The title-bar gesture of a central window, like Windows with PowerToys FancyZones: the first
 * mouse button held drags the window; while it is held, the second button toggles the snap zones
 * with each click, and releasing the second button changes nothing. Releasing the first button
 * drops the window: into the zone under the pointer while the zones are shown, otherwise where
 * it is. Escape cancels the drag. Buttons are the logical ones, so a left-handed mouse setting
 * is honoured by the system before the events arrive here. Pure, without a toolkit, for tests.
 */
final class SnapGesture {
    enum Result { IGNORED, DRAG_STARTED, ZONES_SHOWN, ZONES_HIDDEN, DROPPED_IN_ZONE, DROPPED, CANCELLED }

    /** The first button went down on this title bar. Pressed elsewhere, the pointer may come across it as well. */
    private boolean held;
    private boolean dragging;
    private boolean zones;

    boolean dragging() {
        return dragging;
    }

    boolean zonesShown() {
        return zones;
    }

    /** The first button goes down: a fresh gesture; nothing moves until the pointer does. */
    Result primaryPressed() {
        reset();
        held = true;
        return Result.IGNORED;
    }

    /** The pointer moves with the first button held: the drag starts once, then it only moves. */
    Result dragged(boolean primaryDown) {
        if (!held || !primaryDown || dragging) return Result.IGNORED;
        dragging = true;
        return Result.DRAG_STARTED;
    }

    /** The second button goes down while the first is held: the zones toggle; alone it means nothing here. */
    Result secondaryPressed(boolean primaryDown) {
        if (!held || !primaryDown) return Result.IGNORED;
        dragging = true;
        zones = !zones;
        return zones ? Result.ZONES_SHOWN : Result.ZONES_HIDDEN;
    }

    /** The second button comes up: the zones stay as they are, the drag goes on. */
    Result secondaryReleased() {
        return Result.IGNORED;
    }

    /** The first button comes up: the drop, into a zone when the zones are shown. */
    Result primaryReleased() {
        boolean wasDragging = dragging;
        boolean inZone = dragging && zones;
        reset();
        return !wasDragging ? Result.IGNORED : inZone ? Result.DROPPED_IN_ZONE : Result.DROPPED;
    }

    /** Escape during a drag: back to where the window started. */
    Result escape() {
        if (!dragging) return Result.IGNORED;
        reset();
        return Result.CANCELLED;
    }

    void reset() {
        held = false;
        dragging = false;
        zones = false;
    }
}
