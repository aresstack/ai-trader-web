package demo.ui.fx.sound;

import com.aresstack.aitrader.analysis.sound.IndicatorSignal;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Plays the short sound of an indicator's signal: three notes and silence again, never a lasting sound. It
 * obeys the {@link SoundSwitch} of the clock, is as loud as the market music is set (the slider at the note),
 * steps back while an advisor speaks and is silent while the microphone is open. It does not need the market
 * music to be on, and plays through the same output as every sound of the application.
 *
 * <p>{@link #play} may be called from any thread; the notes are made on this class's own thread. The sound
 * output is opened for a signal and given back a few seconds after the last one.
 */
public final class IndicatorSounds {
    private static final System.Logger LOG = System.getLogger("demo.ui.fx.sound");
    private static final IndicatorSounds INSTANCE = new IndicatorSounds(SoundSwitch.get(), VoiceActivity.get(), SynthOut::open,
            () -> MarketMusic.get().volume());
    private static final int VOLUME = 7;
    private static final int REVERB = 91;
    private static final int CHANNELS = 8;
    private static final int VELOCITY = 96;
    /** Milliseconds from one note to the next, how long the notes ring, and how long the output stays open after them. */
    static final int STEP = 140;
    static final int RING = 900;
    private static final int KEEP_OPEN = 30_000;
    /** The share of the loudness that stays while an advisor speaks or a call runs. */
    private static final double SPOKEN_SHARE = 0.6;

    private final SoundSwitch soundSwitch;
    private final VoiceActivity voices;
    private final Supplier<MidiOut> opener;
    private final IntSupplier volume;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "indicator-sounds");
        thread.setDaemon(true);
        return thread;
    });

    // Only touched on the scheduler's thread.
    private MidiOut out;
    private int nextChannel;
    private ScheduledFuture<?> closing;

    /**
     * @param opener opens the sound output; may throw {@link IllegalStateException}
     * @param volume the loudness, 0 to 100, where {@link MarketMusic#DEFAULT_VOLUME} is the usual one
     */
    public IndicatorSounds(SoundSwitch soundSwitch, VoiceActivity voices, Supplier<MidiOut> opener, IntSupplier volume) {
        this.soundSwitch = soundSwitch;
        this.voices = voices;
        this.opener = opener;
        this.volume = volume;
        soundSwitch.onChange(on -> {
            if (!on) scheduler.execute(this::close);
        });
    }

    /** The application's indicator sounds. */
    public static IndicatorSounds get() {
        return INSTANCE;
    }

    /** Plays the sound for a signal in this direction, unless the sounds are off or the microphone is open. */
    public void play(IndicatorSound sound, IndicatorSignal.Direction direction) {
        play(sound, direction, 0);
    }

    /** Lets the user hear a sound: first as it sounds for "up", then for "down". */
    public void preview(IndicatorSound sound) {
        play(sound, IndicatorSignal.Direction.UP, 0);
        play(sound, IndicatorSignal.Direction.DOWN, RING + 3 * STEP);
    }

    private void play(IndicatorSound sound, IndicatorSignal.Direction direction, int afterMillis) {
        if (!soundSwitch.on()) return;
        scheduler.schedule(() -> start(sound, direction), afterMillis, TimeUnit.MILLISECONDS);
    }

    private void start(IndicatorSound sound, IndicatorSignal.Direction direction) {
        try {
            if (!soundSwitch.on() || voices.listening()) return;
            if (out == null) out = opener.get();
            MidiOut playing = out;
            int channel = nextChannel;
            nextChannel = (nextChannel + 1) % CHANNELS;
            double share = voices.speaking() || voices.conversing() ? SPOKEN_SHARE : 1;
            playing.program(channel, sound.program());
            playing.control(channel, VOLUME, (int) Math.min(127, Math.round(100 * share * volume.getAsInt() / MarketMusic.DEFAULT_VOLUME)));
            playing.control(channel, REVERB, 70);
            int[] notes = direction == IndicatorSignal.Direction.UP ? IndicatorSound.UP : IndicatorSound.DOWN;
            for (int i = 0; i < notes.length; i++) {
                int note = notes[i];
                scheduler.schedule(() -> {
                    if (out == playing) playing.noteOn(channel, note, VELOCITY);
                }, (long) i * STEP, TimeUnit.MILLISECONDS);
                scheduler.schedule(() -> {
                    if (out == playing) playing.noteOff(channel, note);
                }, (long) (notes.length - 1) * STEP + RING, TimeUnit.MILLISECONDS);
            }
            if (closing != null) closing.cancel(false);
            closing = scheduler.schedule(this::close, KEEP_OPEN, TimeUnit.MILLISECONDS);
            LOG.log(System.Logger.Level.INFO, "Indicator sound: {0} {1}", sound.label(), direction);
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Indicator sound cannot play: {0}", failure.getMessage());
            close();
        }
    }

    private void close() {
        MidiOut last = out;
        out = null;
        if (last != null) last.close();
    }
}
