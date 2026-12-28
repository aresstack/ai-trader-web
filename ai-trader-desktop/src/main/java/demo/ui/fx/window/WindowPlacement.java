package demo.ui.fx.window;

import java.util.List;
import java.util.Optional;

/**
 * Where the main window was when it was last used: its place and size while not maximized, and
 * whether it was maximized.
 */
public record WindowPlacement(double x, double y, double width, double height, boolean maximized) {
    /** Smallest size worth restoring; anything below is a broken record. */
    public static final double MIN_WIDTH = 400;
    public static final double MIN_HEIGHT = 300;
    /** The strip at the top of the window by which the user moves it. */
    private static final double GRIP_HEIGHT = 32;
    /** How much of that strip has to lie on a screen so the window can be seen and grabbed. */
    private static final double VISIBLE_WIDTH = 160;
    private static final double VISIBLE_HEIGHT = 16;

    /** The usable area of one screen. */
    public record Area(double x, double y, double width, double height) { }

    /**
     * This placement if the window can still be seen and moved on the screens of today. A screen
     * that was unplugged or rearranged must never leave the window out of sight; then there is no
     * answer and the caller starts with its default place.
     */
    public Optional<WindowPlacement> onScreens(List<Area> screens) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(width) || !Double.isFinite(height)) {
            return Optional.empty();
        }
        if (width < MIN_WIDTH || height < MIN_HEIGHT) return Optional.empty();
        for (Area screen : screens) {
            double visibleWidth = Math.min(x + width, screen.x() + screen.width()) - Math.max(x, screen.x());
            double visibleHeight = Math.min(y + GRIP_HEIGHT, screen.y() + screen.height()) - Math.max(y, screen.y());
            if (visibleWidth >= VISIBLE_WIDTH && visibleHeight >= VISIBLE_HEIGHT) return Optional.of(this);
        }
        return Optional.empty();
    }
}
