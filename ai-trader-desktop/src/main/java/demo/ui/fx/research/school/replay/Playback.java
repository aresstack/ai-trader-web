package demo.ui.fx.research.school.replay;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.util.Duration;

import java.util.Objects;

/**
 * Lets the past run: one step, one step after the other, or quickly on to the next one worth a look. What a step
 * is, a day of an exercise or a minute of a trading day, is up to the {@link Track}; this class only keeps the
 * time. Whatever shows a course from the past again can use it.
 *
 * <p>Belongs to the JavaFX thread. A step is taken at once when it is asked for, so a click never waits for the clock.
 */
public final class Playback implements AutoCloseable {
    public enum Mode {
        /** Time stands still. */
        STANDING,
        /** One step after the other until somebody stops it. */
        RUNNING,
        /** On to the next step worth a look. */
        SEEKING
    }

    /** What is played. */
    public interface Track {
        /**
         * Goes one step on.
         *
         * @return whether another one can follow; false also when there was none to take
         */
        boolean step();

        /** Whether the step just taken is worth stopping at. */
        default boolean eventful() {
            return false;
        }
    }

    /** Slow enough to stop in time, and fast enough for the eye. */
    private static final Duration RUN = Duration.millis(130), SEEK = Duration.millis(45);

    private final Track track;
    private final ReadOnlyObjectWrapper<Mode> mode = new ReadOnlyObjectWrapper<>(this, "mode", Mode.STANDING);
    private final Timeline clock = new Timeline();
    private Duration run = RUN;
    private Duration seek = SEEK;

    public Playback(Track track) {
        this.track = Objects.requireNonNull(track, "track");
        clock.setCycleCount(Animation.INDEFINITE);
    }

    /** How long a step stays while it runs and while it looks for the next event; counts from the next start on. */
    public Playback pace(Duration run, Duration seek) {
        this.run = Objects.requireNonNull(run, "run");
        this.seek = Objects.requireNonNull(seek, "seek");
        return this;
    }

    public ReadOnlyObjectProperty<Mode> modeProperty() {
        return mode.getReadOnlyProperty();
    }

    public Mode mode() {
        return mode.get();
    }

    public boolean moving() {
        return mode() != Mode.STANDING;
    }

    /** One step; whatever was running stops. */
    public void step() {
        stop();
        track.step();
    }

    /** One step after the other until {@link #stop} or the end. */
    public void run() {
        start(Mode.RUNNING, run);
    }

    /** Quickly on until a step is {@linkplain Track#eventful worth a look}, or to the end. */
    public void seek() {
        start(Mode.SEEKING, seek);
    }

    public void stop() {
        clock.stop();
        mode.set(Mode.STANDING);
    }

    private void start(Mode wanted, Duration pace) {
        clock.stop();
        mode.set(wanted);
        clock.getKeyFrames().setAll(new KeyFrame(pace, event -> tick()));
        clock.playFromStart();
        tick();
    }

    private void tick() {
        Mode now = mode();
        if (now == Mode.STANDING) return;
        boolean more = track.step();
        // Whoever hears of the step may have stopped the clock, or started it anew.
        if (mode() != now) return;
        if (!more || now == Mode.SEEKING && track.eventful()) stop();
    }

    @Override public void close() {
        stop();
    }
}
