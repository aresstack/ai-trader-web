package demo.ui.fx.sound;

import com.aresstack.aitrader.analysis.sound.IndicatorSignal;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Plays the short sounds of the chart's events: the three notes of an indicator's signal, the motif of a
 * recognised pattern. A few notes and silence again, never a lasting sound, and never two at once. It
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
    /** The silence between two rows of notes, and how long a row may wait for its turn before it is left out. */
    private static final int PAUSE = 250;
    private static final int LONGEST_WAIT = 8_000;
    /** How long the same pattern of the same security stays silent after it was heard. */
    private static final long SAME_PATTERN = 15 * 60_000L;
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
    private long busyUntil;
    private final java.util.Map<String, Long> heard = new java.util.concurrent.ConcurrentHashMap<>();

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
        play(sound, direction == IndicatorSignal.Direction.UP ? IndicatorSound.UP : IndicatorSound.DOWN, STEP);
    }

    /** Lets the user hear a sound: first as it sounds for "up", then for "down". */
    public void preview(IndicatorSound sound) {
        play(sound, IndicatorSound.UP, STEP);
        play(sound, IndicatorSound.DOWN, STEP);
    }

    /**
     * Plays a row of notes, one after the other. Whatever is asked for while something still sounds waits
     * its turn, so two rows are never heard at once; what would have to wait too long is left out.
     *
     * @param stepMillis the time from one note to the next
     */
    public void play(IndicatorSound sound, int[] notes, int stepMillis) {
        if (!soundSwitch.on() || notes.length == 0) return;
        scheduler.execute(() -> {
            long now = System.currentTimeMillis();
            long start = Math.max(now, busyUntil);
            if (start - now > LONGEST_WAIT) return;
            busyUntil = start + (long) (notes.length - 1) * stepMillis + RING + PAUSE;
            scheduler.schedule(() -> start(sound, notes, stepMillis), start - now, TimeUnit.MILLISECONDS);
        });
    }

    /**
     * Plays the motif of a pattern, once: the same pattern of the same security, seen again in another
     * window or another interval within a quarter of an hour, stays silent.
     *
     * @param key what makes it the same pattern, e.g. security, pattern and direction
     */
    public void motif(String key, IndicatorSound sound, int[] notes, int stepMillis) {
        long now = System.currentTimeMillis();
        Long before = heard.get(key);
        if (before != null && now - before < SAME_PATTERN) return;
        heard.put(key, now);
        heard.values().removeIf(time -> now - time > SAME_PATTERN);
        play(sound, notes, stepMillis);
    }

    private void start(IndicatorSound sound, int[] notes, int stepMillis) {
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
            for (int i = 0; i < notes.length; i++) {
                int note = notes[i];
                boolean last = i == notes.length - 1;
                scheduler.schedule(() -> {
                    if (out == playing) playing.noteOn(channel, note, VELOCITY);
                }, (long) i * stepMillis, TimeUnit.MILLISECONDS);
                // The notes ring into each other as on a harp and are let go together; a note that comes
                // again is let go just before it is struck anew.
                boolean again = false;
                for (int j = i + 1; j < notes.length; j++) again |= notes[j] == note;
                long off = again ? (long) (i + 1) * stepMillis - 10 : (long) (notes.length - 1) * stepMillis + RING + (last ? 0 : -1);
                scheduler.schedule(() -> {
                    if (out == playing) playing.noteOff(channel, note);
                }, off, TimeUnit.MILLISECONDS);
            }
            if (closing != null) closing.cancel(false);
            closing = scheduler.schedule(this::close, KEEP_OPEN, TimeUnit.MILLISECONDS);
            LOG.log(System.Logger.Level.INFO, "Sound: {0} {1}", sound.label(), java.util.Arrays.toString(notes));
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Sound cannot play: {0}", failure.getMessage());
            close();
        }
    }

    private void close() {
        MidiOut last = out;
        out = null;
        if (last != null) last.close();
    }
}
