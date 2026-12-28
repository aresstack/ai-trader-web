package demo.ui.fx;

import javafx.application.ConditionalFeature;
import javafx.application.Platform;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Notes in the diagnostic log whenever the interface does not react: a background thread asks
 * the UI thread for a sign of life several times a second; when the answer takes longer than a
 * 150 milliseconds, the log gets the duration and what the UI thread was doing at that
 * moment. So a sluggish interface on the user's machine can be traced to its cause afterwards
 * instead of being guessed at.
 */
public final class UiStallWatch {
    private static final Logger LOG = Logger.getLogger(UiStallWatch.class.getName());
    private static final long LIMIT_MILLIS = 150;
    private static final long PAUSE_MILLIS = 200;
    private static final int FRAMES = 30;
    private static volatile Thread uiThread;
    private static boolean started;

    private UiStallWatch() {
    }

    public static synchronized void start() {
        if (started) return;
        started = true;
        Platform.runLater(() -> {
            uiThread = Thread.currentThread();
            // Without graphics card acceleration every repaint is computed by the processor: worth knowing when the interface feels slow.
            LOG.info("Rendering: " + (Platform.isSupported(ConditionalFeature.SCENE3D) ? "graphics card" : "software, no graphics card acceleration"));
        });
        Thread watch = new Thread(UiStallWatch::watch, "ui-stall-watch");
        watch.setDaemon(true);
        watch.start();
    }

    private static void watch() {
        try {
            while (true) {
                CountDownLatch answered = new CountDownLatch(1);
                long asked = System.nanoTime();
                Platform.runLater(answered::countDown);
                if (!answered.await(LIMIT_MILLIS, TimeUnit.MILLISECONDS)) {
                    Thread thread = uiThread;
                    StackTraceElement[] busyIn = thread == null ? new StackTraceElement[0] : thread.getStackTrace();
                    answered.await();
                    LOG.log(Level.WARNING, describe((System.nanoTime() - asked) / 1_000_000, busyIn));
                }
                Thread.sleep(PAUSE_MILLIS);
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (IllegalStateException toolkitGone) {
            // The application is closing.
        }
    }

    static String describe(long millis, StackTraceElement[] busyIn) {
        StringBuilder text = new StringBuilder("Interface did not react for ").append(millis).append(" ms; the UI thread was in:");
        for (int i = 0; i < Math.min(FRAMES, busyIn.length); i++) text.append(System.lineSeparator()).append("    at ").append(busyIn[i]);
        if (busyIn.length > FRAMES) text.append(System.lineSeparator()).append("    … ").append(busyIn.length - FRAMES).append(" more");
        return text.toString();
    }
}
