package demo.ui.fx;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A program that is closed leaves the memory, with all its windows. One listener that stays with a setting is enough to keep
 * it, and then a test that opens the program ten times spends its time on collecting garbage.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ClosedProgramTest {
    @Test @Timeout(300) void aClosedProgramIsForgotten(@TempDir Path home) throws Exception {
        WeakReference<?> first = openedAndClosed(home.resolve("first"));
        // The last program that ran is still known to the thread's handler for errors, so a second one takes its place.
        openedAndClosed(home.resolve("second"));
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (first.get() != null && System.nanoTime() < until) {
            System.gc();
            Thread.sleep(500);
        }
        assertNull(first.get(), "something that outlives the program still holds on to it");
    }

    private static WeakReference<?> openedAndClosed(Path home) throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            return new WeakReference<>(desk.services());
        }
    }
}
