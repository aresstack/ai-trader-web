package demo.ui.fx.window;

import com.aresstack.aitrader.application.workspace.WindowPlacement;
import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Window;

import java.util.List;
import java.util.Optional;

/** Places on the screens there are right now, for windows that stand beside the main window. */
public final class ScreenPlaces {
    /** A window that comes up outside takes so much of the screen at most, however large the one was that it came from. */
    private static final double MOST_WIDTH = 0.6, MOST_HEIGHT = 0.8;
    /** Where there is no room beside a window, the new one lies over it by this much further right and down. */
    private static final double OFFSET = 36;
    /** The pointer holds a new window by its title bar, so far from its corner. */
    private static final double GRIP_X = 60, GRIP_Y = 16;

    private ScreenPlaces() {
    }

    /** The usable areas of all screens. */
    public static List<WindowPlacement.Area> screens() {
        return Screen.getScreens().stream().map(Screen::getVisualBounds)
                .map(area -> new WindowPlacement.Area(area.getMinX(), area.getMinY(), area.getWidth(), area.getHeight())).toList();
    }

    /** The place if a window can be seen and grabbed there; its screen may have been unplugged since. */
    static Optional<WindowPlacement> seen(WindowPlacement place) {
        return Optional.ofNullable(place).flatMap(stored -> stored.onScreens(screens(), DockWidget.MIN_WIDTH, DockWidget.MIN_HEIGHT));
    }

    /** A window of this size with its title bar under the pointer, all of it on the screen the pointer is on. */
    public static WindowPlacement at(double x, double y, double width, double height) {
        Rectangle2D screen = screenAt(x, y).getVisualBounds();
        return within(screen, x - GRIP_X, y - GRIP_Y, Math.min(width, MOST_WIDTH * screen.getWidth()), Math.min(height, MOST_HEIGHT * screen.getHeight()));
    }

    /** A window as large as the open one: to its right, else to its left, else over it with both title bars to be seen. */
    public static WindowPlacement beside(WindowPlacement open) {
        Rectangle2D screen = screenAt(open.x() + open.width() / 2, open.y() + open.height() / 2).getVisualBounds();
        double right = open.x() + open.width(), left = open.x() - open.width();
        if (right + open.width() <= screen.getMaxX()) return within(screen, right, open.y(), open.width(), open.height());
        if (left >= screen.getMinX()) return within(screen, left, open.y(), open.width(), open.height());
        return within(screen, open.x() + OFFSET, open.y() + OFFSET, open.width(), open.height());
    }

    /** A window of this size in the middle of the screen the given window is on; null for the first screen. */
    static WindowPlacement middle(Window near, double width, double height) {
        Rectangle2D screen = (near == null ? Screen.getPrimary() : screenAt(near.getX() + near.getWidth() / 2, near.getY() + near.getHeight() / 2)).getVisualBounds();
        return within(screen, screen.getMinX() + (screen.getWidth() - width) / 2, screen.getMinY() + (screen.getHeight() - height) / 2, width, height);
    }

    /** The screen at this point; the first one for a point outside of all. */
    static Screen screenAt(double x, double y) {
        return Screen.getScreensForRectangle(x, y, 1, 1).stream().findFirst().orElse(Screen.getPrimary());
    }

    private static WindowPlacement within(Rectangle2D screen, double x, double y, double width, double height) {
        double w = Math.min(width, screen.getWidth()), h = Math.min(height, screen.getHeight());
        return new WindowPlacement(Math.max(screen.getMinX(), Math.min(x, screen.getMaxX() - w)), Math.max(screen.getMinY(), Math.min(y, screen.getMaxY() - h)), w, h, false);
    }
}
