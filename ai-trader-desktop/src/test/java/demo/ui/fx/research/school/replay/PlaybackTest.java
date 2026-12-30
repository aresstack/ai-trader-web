package demo.ui.fx.research.school.replay;

import javafx.application.Platform;
import javafx.util.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PlaybackTest {
    /** Counts its steps; every seventh is worth a look, after the last none follows. */
    private static final class Steps implements Playback.Track {
        private final int last;
        private int taken;

        private Steps(int last) {
            this.last = last;
        }

        @Override public boolean step() {
            if (taken < last) taken++;
            return taken < last;
        }

        @Override public boolean eventful() {
            return taken % 7 == 0;
        }
    }

    private static Playback playback(Steps steps) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test of this JVM started the toolkit.
        }
        return onFx(() -> new Playback(steps).pace(Duration.millis(5), Duration.millis(2)));
    }

    @Test void runsToTheEndAndTakesTheFirstStepAtOnce() throws Exception {
        Steps steps = new Steps(12);
        Playback playback = playback(steps);
        List<Playback.Mode> modes = new ArrayList<>();
        assertEquals(1, onFx(() -> {
            playback.modeProperty().addListener((observable, before, now) -> modes.add(now));
            playback.run();
            return steps.taken;
        }));
        await("the end", () -> onFx(() -> !playback.moving()));
        assertEquals(12, steps.taken);
        assertEquals(List.of(Playback.Mode.RUNNING, Playback.Mode.STANDING), modes);
    }

    @Test void seeksTheNextStepWorthALook() throws Exception {
        Steps steps = new Steps(100);
        Playback playback = playback(steps);
        for (int expected : new int[] {7, 14}) {
            onFx(() -> {
                playback.seek();
                return null;
            });
            await("the next event", () -> onFx(() -> !playback.moving()));
            assertEquals(expected, steps.taken);
        }
    }

    @Test void aSingleStepStopsWhateverRuns() throws Exception {
        Steps steps = new Steps(1_000);
        Playback playback = playback(steps);
        int taken = onFx(() -> {
            playback.run();
            playback.step();
            assertFalse(playback.moving());
            return steps.taken;
        });
        Thread.sleep(60);
        assertEquals(2, taken);
        assertEquals(2, steps.taken);
        onFx(() -> {
            playback.close();
            return null;
        });
    }
}
