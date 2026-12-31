package demo.ui.fx.window;

import com.aresstack.aitrader.adapter.windows.NativeWindowSupport;
import com.aresstack.aitrader.adapter.windows.WindowsNativeWindows;
import javafx.stage.Stage;

import java.util.Optional;

/**
 * The desktop's door to the native window integration. On Windows with the preview flag the
 * undecorated stages (main window, undocked panels) become standard windows for the system
 * and are moved through the system's own move loop, so Windows Snap and PowerToys FancyZones
 * work as with any other application; the title bar, themes and layout stay exactly as they
 * are. Anywhere else, or without the flag, everything stays with the JavaFX handling.
 */
public final class NativeWindows {
    private static final System.Logger LOG = System.getLogger("demo.ui.fx.window.native");
    private static final Object HANDLE = new Object();
    private static volatile NativeWindowSupport support;

    private NativeWindows() {
    }

    private static NativeWindowSupport support() {
        NativeWindowSupport current = support;
        if (current == null) {
            synchronized (NativeWindows.class) {
                if (support == null) {
                    support = WindowsNativeWindows.detect();
                    LOG.log(System.Logger.Level.INFO, support.available() ? "Native Windows window integration active."
                            : "Native window integration off: " + support.unavailableReason());
                }
                current = support;
            }
        }
        return current;
    }

    /** For tests: replace the detected implementation. */
    static void use(NativeWindowSupport value) {
        support = value;
    }

    public static boolean available() {
        return support().available();
    }

    public static String unavailableReason() {
        return support().unavailableReason();
    }

    /** How large the user has Windows draw on the main screen, 1.5 for 150 %; 0 when that is not known here. */
    public static double mainScreenScale() {
        return available() ? support().mainScreenScale() : 0;
    }

    /**
     * Lets another process bring its window to the front. Windows allows that only to the program in use, which can
     * pass it on; a program the user has just started is that one.
     */
    public static void letComeUp(long process) {
        if (available()) support().letComeUp(process);
    }

    /** The identity Windows files the program's task bar button under; changing it loses pinned buttons. */
    public static final String PROCESS_IDENTITY = "aresstack.AiTrader";

    /**
     * Call once before the first window: on Windows the program then has its own task bar button
     * with its own icon instead of sharing one with everything else that runs on Java.
     */
    public static boolean identifyProcess() {
        boolean done = available() && support().identifyProcess(PROCESS_IDENTITY);
        if (available()) LOG.log(System.Logger.Level.INFO, "Task bar identity {0}: {1}.", PROCESS_IDENTITY, done ? "set" : "not set");
        return done;
    }

    /**
     * Call once after the stage is showing: find its native window by a momentarily unique
     * title, make it a standard window and remember the handle on the stage.
     *
     * @return the handle, 0 when the integration is off or the window was not found
     */
    public static long attach(Stage stage) {
        if (stage == null || !available() || !stage.isShowing()) return 0;
        String original = stage.getTitle() == null ? "" : stage.getTitle();
        // JavaFX applies a title synchronously; an invisible separator and a nonce make it unique for the lookup.
        String token = original + "⁣" + Long.toHexString(System.nanoTime());
        long hwnd;
        try {
            stage.setTitle(token);
            hwnd = support().findWindow(token);
        } finally {
            stage.setTitle(original);
        }
        if (hwnd == 0) {
            LOG.log(System.Logger.Level.WARNING, "Native window of stage \"{0}\" not found.", original);
            return 0;
        }
        boolean standard = support().makeStandardWindow(hwnd);
        stage.getProperties().put(HANDLE, hwnd);
        // The icon goes on the window and its class through Windows too: the task bar must not depend on one path alone.
        NativeWindowSupport.IconState icon = support().applyIcon(hwnd, demo.ui.fx.ui.AppIcon.pictures());
        LOG.log(System.Logger.Level.INFO, "Stage \"{0}\" icon: window had one before {1}, set on window {2}, set on class {3}.", original,
                icon.hadIconBefore(), icon.windowIconSet(), icon.classIconSet());
        LOG.log(System.Logger.Level.INFO, "Stage \"{0}\" attached to native window; standard styles {1}.", original, standard ? "applied" : "not applied");
        return hwnd;
    }

    public static Optional<Long> handle(Stage stage) {
        Object value = stage == null ? null : stage.getProperties().get(HANDLE);
        return value instanceof Long hwnd && hwnd != 0 ? Optional.of(hwnd) : Optional.empty();
    }

    /**
     * Hand the drag to the system, which comes back when the user lets go. Call it from the mouse event itself: what
     * {@code Platform.runLater} starts has to be over on Windows before the next task gets its turn, so from there the whole
     * program would stand still as long as the user holds the window.
     *
     * @return whether the system moved the window
     */
    public static boolean beginMove(Stage stage) {
        Optional<Long> hwnd = handle(stage);
        return hwnd.isPresent() && support().beginMove(hwnd.get());
    }
}
