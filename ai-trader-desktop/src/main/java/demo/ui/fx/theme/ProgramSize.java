package demo.ui.fx.theme;

import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

/**
 * How large the whole program is drawn: writing, icons and charts alike, on top of the enlargement that is set in
 * the operating system. JavaFX takes such a size only once, when its toolkit starts, and uses it for every screen;
 * so a new choice takes effect with the next start of the program. As long as nothing is chosen the system decides,
 * for each screen by itself.
 */
public final class ProgramSize {
    private static final Logger LOG = Logger.getLogger(ProgramSize.class.getName());
    /** What the system asks for, in percent. */
    public static final int USUAL = 100;
    /** What can be chosen, in percent of the usual size. */
    public static final List<Integer> CHOICES = List.of(80, 90, USUAL, 110, 125, 150, 175, 200);
    /** In less than this a perspective with a column on either side of its middle no longer fits into the window. */
    static final double LEAST_WIDTH = 1000, LEAST_HEIGHT = 500;
    private static final String CHOSEN = "size", SYSTEM = "system-scale";

    private static volatile int running = USUAL;

    private ProgramSize() {
    }

    /** Whether the size can be chosen on this operating system. */
    public static boolean possible() {
        return property() != null;
    }

    /** What the program will be drawn with from its next start on. */
    public static int chosen() {
        int stored = store().getInt(CHOSEN, USUAL);
        return CHOICES.contains(stored) ? stored : USUAL;
    }

    /** What it is drawn with now. */
    public static int running() {
        return running;
    }

    public static void choose(int percent) {
        if (!CHOICES.contains(percent)) throw new IllegalArgumentException("No size to choose: " + percent);
        store().putInt(CHOSEN, percent);
    }

    /**
     * Hands the chosen size to JavaFX. Has to be called before its toolkit starts.
     *
     * @param system how large the operating system draws on the main screen, 1.5 for 150 %; 0 when it cannot say
     */
    public static void begin(DoubleSupplier system) {
        String property = property();
        int chosen = chosen();
        if (property == null || chosen == USUAL) return;
        double below = systemScale(System.getProperty(property), system.getAsDouble(), store().getDouble(SYSTEM, 1));
        System.setProperty(property, Float.toString((float) (below * chosen / USUAL)));
        running = chosen;
        LOG.info("Drawn at " + chosen + " % on top of the system's " + Math.round(below * 100) + " %.");
    }

    /** Has to be called once the toolkit runs: only now is it known what the screens have room for. */
    public static void started() {
        if (running == USUAL) {
            // For a start with another size where the system cannot be asked beforehand.
            store().putDouble(SYSTEM, Screen.getPrimary().getOutputScaleX());
            return;
        }
        int next = nextTime(running, Screen.getScreens().stream().map(Screen::getBounds).toList());
        if (next == running || chosen() != running) return;
        LOG.log(Level.WARNING, "No screen has room for {0} %, the next start uses {1} %.", new Object[]{running, next});
        choose(next);
    }

    /** Whether this screen keeps enough room at the size. What is not larger than now or than usual always does. */
    public static boolean fits(int percent, Screen screen) {
        return percent <= running || fits(percent, running, screen.getBounds());
    }

    /** @param screen the room there is while the program is drawn at {@code running} percent */
    static boolean fits(int percent, int running, Rectangle2D screen) {
        double shrinks = running / (double) percent;
        return percent <= USUAL || screen.getWidth() * shrinks >= LEAST_WIDTH && screen.getHeight() * shrinks >= LEAST_HEIGHT;
    }

    /** The size itself while one of the screens has room for it, otherwise the largest that one has room for. */
    static int nextTime(int running, Collection<Rectangle2D> screens) {
        return CHOICES.stream().filter(percent -> percent <= running && screens.stream().anyMatch(screen -> fits(percent, running, screen)))
                .max(Integer::compare).orElse(USUAL);
    }

    /**
     * What the size is on top of.
     *
     * @param given      the scale the program was started with, to try how it looks on another screen; or null
     * @param asked      what the system says now; 0 when it cannot be asked
     * @param remembered what it was during the last run with the usual size
     */
    static double systemScale(String given, double asked, double remembered) {
        if (given != null) {
            try {
                double scale = Double.parseDouble(given.strip());
                if (scale > 0) return scale;
            } catch (NumberFormatException otherwise) {
                LOG.fine("Not a plain number: " + given);
            }
        }
        return asked > 0 ? asked : remembered > 0 ? remembered : 1;
    }

    /** The setting of JavaFX for this operating system; null where it has none. */
    private static String property() {
        String system = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return system.startsWith("windows") ? "glass.win.uiScale" : system.startsWith("linux") ? "glass.gtk.uiScale" : null;
    }

    private static Preferences store() {
        return Preferences.userNodeForPackage(ProgramSize.class);
    }
}
