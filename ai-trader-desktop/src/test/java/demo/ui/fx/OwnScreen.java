package demo.ui.fx;

import com.sun.jna.Library;
import com.sun.jna.Native;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Gives every Java that runs tests a virtual screen of its own. On one screen two windows take the keyboard and the mouse
 * from each other, so tests of the interface had to run one after the other; with a screen each they run side by side.
 * Only where the build asks for several at once ({@code AITRADER_FX_SCREENS}, Linux with Xvfb), elsewhere nothing changes.
 *
 * <p>JavaFX unpacks its native libraries into a folder of the user when it first needs them. On a fresh machine the first
 * Javas do so in the same moment, take a half-written file for a wrong one and delete it, and the test that was about to load
 * it ends with an {@code UnsatisfiedLinkError}. So each has a folder of its own for them, too.
 */
public final class OwnScreen implements LauncherSessionListener {
    private interface C extends Library {
        int setenv(String name, String value, int overwrite);
    }

    /** Closes the screen and removes the libraries once this Java has ended: a window that loses its screen before that ends Java with an error. */
    private static final String SCREEN = "Xvfb -displayfd 1 -screen 0 1920x1080x24 -nolisten tcp & screen=$!; tail --pid=$0 -f /dev/null; kill $screen; rm -rf \"$1\"";

    private Process screen;

    @Override public void launcherSessionOpened(LauncherSession session) {
        if (!Boolean.getBoolean("aitrader.fx.own-screen") || screen != null) return;
        try {
            Path libraries = Files.createTempDirectory("javafx");
            System.setProperty("javafx.cachedir", libraries.toString());
            screen = new ProcessBuilder("sh", "-c", SCREEN, String.valueOf(ProcessHandle.current().pid()), libraries.toString())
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
