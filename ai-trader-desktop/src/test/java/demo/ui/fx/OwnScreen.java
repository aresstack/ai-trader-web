package demo.ui.fx;

import com.sun.jna.Library;
import com.sun.jna.Native;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * Gives every Java that runs tests a virtual screen of its own. On one screen two windows take the keyboard and the mouse
 * from each other, so tests of the interface had to run one after the other; with a screen each they run side by side.
 * Only where the build asks for several at once ({@code AITRADER_FX_SCREENS}, Linux with Xvfb), elsewhere nothing changes.
 */
public final class OwnScreen implements LauncherSessionListener {
    private interface C extends Library {
        int setenv(String name, String value, int overwrite);
    }

    /** The screen closes once this Java has ended: a window that loses its screen before that ends Java with an error. */
    private static final String SCREEN = "Xvfb -displayfd 1 -screen 0 1920x1080x24 -nolisten tcp & screen=$!; tail --pid=$0 -f /dev/null; kill $screen";

    private Process screen;

    @Override public void launcherSessionOpened(LauncherSession session) {
        if (!Boolean.getBoolean("aitrader.fx.own-screen") || screen != null) return;
        try {
            screen = new ProcessBuilder("sh", "-c", SCREEN, String.valueOf(ProcessHandle.current().pid()))
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            // Xvfb takes a free number by itself and names it once windows can come.
            String number = screen.inputReader().readLine();
            if (number == null || number.isBlank()) throw new IOException("Xvfb did not start");
            // JavaFX asks the C library for the screen, which does not know what Java's own copy of the environment says.
            if (Native.load("c", C.class).setenv("DISPLAY", ":" + number.strip(), 1) != 0) throw new IOException("DISPLAY not set");
        } catch (IOException failure) {
            throw new UncheckedIOException("No screen for the tests", failure);
        }
    }
}
