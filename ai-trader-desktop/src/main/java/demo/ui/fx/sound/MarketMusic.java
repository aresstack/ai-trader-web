package demo.ui.fx.sound;

import com.aresstack.aitrader.analysis.sound.MarketTonality;
import com.aresstack.aitrader.analysis.sound.PriceMelody;
import com.aresstack.aitrader.analysis.sound.SoundProfile;
import com.aresstack.aitrader.analysis.sound.Tonality;
import com.aresstack.aitrader.analysis.sound.orchestra.Composer;
import com.aresstack.aitrader.analysis.sound.orchestra.EventSources;
import com.aresstack.aitrader.analysis.sound.orchestra.LeadInstrument;
import com.aresstack.aitrader.analysis.sound.orchestra.Manner;
import com.aresstack.aitrader.analysis.sound.orchestra.Sentence;
import com.aresstack.aitrader.analysis.sound.orchestra.Track;
import com.aresstack.aitrader.analysis.sound.orchestra.Voicing;
import com.aresstack.aitrader.domain.Candle;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Plays the running price of one chart as music, computed here from fixed rules: the price picks the note of
 * the melody ({@link PriceMelody}) and the trend the scale ({@link MarketTonality}). Nothing lies under it:
 * no tone is held or struck again and again in the background. Around that lead voice the {@link Composer} places the other tracks
 * of the piece, each reserved for one kind of information and silent until it has something to say: the
 * walk through the time levels, the ending of a phrase at home or away, the events. No model is asked and
 * nothing leaves the computer.
 *
 * <p>One chart at a time is followed; following another one lets go of the first. The music is off until a
 * chart asks for it, obeys the {@link SoundSwitch} of the clock, steps back while an advisor speaks or a call
 * is running and is silent while the microphone is open for a dictation. It takes one price a second, the newest.
 *
 * <p>{@link #follow}, {@link #stop}, {@link #price} and {@link #candles} may be called from any thread; the
 * notes are made on the music's own thread.
 */
public final class MarketMusic {
    private static final System.Logger LOG = System.getLogger("demo.ui.fx.sound");
    public static final int DEFAULT_VOLUME = 80;
    private static final String VOLUME_KEY = "music.volume";
    private static final String PART_KEY = "music.part.";
    private static final String VOICE_KEY = "music.voice.";
    private static final MarketMusic INSTANCE = new MarketMusic(SoundSwitch.get(), VoiceActivity.get(), SynthOut::open,
            SoundProfile.calm(), () -> System.currentTimeMillis() / 1000);

    static {
        try {
            INSTANCE.volume = Math.max(0, Math.min(100,
                    java.util.prefs.Preferences.userNodeForPackage(MarketMusic.class).getInt(VOLUME_KEY, DEFAULT_VOLUME)));
            // The former background of strings and bass is gone for good, and so is its remembered choice.
            java.util.prefs.Preferences.userNodeForPackage(MarketMusic.class).remove(PART_KEY + "BACKGROUND");
            for (Part part : Part.values()) {
                boolean on = java.util.prefs.Preferences.userNodeForPackage(MarketMusic.class)
                        .getBoolean(PART_KEY + part.name(), part == Part.MELODY);
                if (on) INSTANCE.parts.add(part);
                else INSTANCE.parts.remove(part);
            }
            for (Composer.Choice choice : INSTANCE.composer.choices()) {
                if (!java.util.prefs.Preferences.userNodeForPackage(MarketMusic.class).getBoolean(VOICE_KEY + choice.id(), true)) {
                    INSTANCE.silenced.add(choice.id());
                }
            }
        } catch (RuntimeException e) {
            // Without a preferences store the music plays at its usual loudness, the melody alone.
        }
    }

    /** What the music consists of; each part says something about the market and can be heard or left out. */
    public enum Part {
        MELODY("Kurs steigt und fällt (Melodie)"),
        CANDLE("Neue Kerze beginnt (Harfe)");

        private final String text;

        Part(String text) {
            this.text = text;
        }

        /** In words for the user: what one hears from it. */
        public String text() {
            return text;
        }
    }


    private static final int MELODY = 0;
    private static final int MARK = 2;
    private static final int HOME = 4;
    private static final int LEVELS = 5;
    private static final int WITNESS = 6;
    private static final int FORMATION = 7;
    private static final int THRESHOLD = 8;
    /** A phrase of the melody ends when no note follows for this long. */
    private static final int PHRASE_PAUSE_BEATS = 40;
    /**
     * How long a melody note sounds, on every instrument: a third of a second as a rule, short and dry in a
     * squeezed market, twice as long on the break-out of it. No note of the melody is held until the next.
     */
    private static final int USUAL_BEATS = 3, NARROW_BEATS = 1, WIDE_BEATS = 6;
    /** The room around the melody for these three manners. */
    private static final int USUAL_REVERB = 40, NARROW_REVERB = 8, WIDE_REVERB = 90;
    /** How much of its strike the melody keeps while a sentence of the other tracks sounds. */
    private static final double UNDER_A_SENTENCE = 0.7;
    private static final int VOLUME = 7;
    private static final int REVERB = 91;
    /** Beats a second. */
    private static final int BEATS = 10;
    /** Without a new price for this long the market counts as silent: the piece waits. */
    private static final int IDLE_BEATS = 15 * BEATS;
    private static final int MARK_BEATS = 15;
    private static final int[] MARK_NOTES = {60, 67};
    /** How much harder than a candle mark the harp is struck when the music is switched on. */
    private static final int GREETING_EXTRA = 30;
    /** Loudness per channel; channels 1 and 3 are free. */
    private static final int[] CHANNEL_VOLUME = {100, 0, 90, 0, 84, 76, 92, 100, 108};

    private final SoundSwitch soundSwitch;
    private final VoiceActivity voices;
    private final Supplier<MidiOut> opener;
    private final SoundProfile profile;
    private final LongSupplier clockSeconds;
    private final boolean ownThread;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Object lock = new Object();
    /** Set when a chart asks for the music; answered with the harp on the next beat that can play. */
    private volatile boolean greet;

    // Written by the callers, read by the music's thread.
    private volatile Object source;
    private volatile long generation;
    private volatile double latestPrice;
    private volatile long priceSerial;
    private volatile Series series = new Series(List.of(), 0, 60, 60);
    private volatile Days days = Days.NONE;
    private volatile String problem;
    private volatile State state = State.OFF;
    private ScheduledExecutorService scheduler;
    private ScheduledFuture<?> running;

    // Only touched on the music's thread (or by a test calling beat() itself).
    private MidiOut out;
    private PriceMelody melody;
    private long playedGeneration = -1;
    private long seenSerial;
    private long startSerial;
    private Series seenSeries;
    private Tonality tonality = Tonality.NEUTRAL;
    private double usualRange;
    private int held = -1;
    private int heldBeats;
    private int markBeats = -1;
    private int beat;
    private int lastPriceBeat;
    private int sentShare = -1;
    private volatile int volume = DEFAULT_VOLUME;
    /** The parts that are heard; all of them unless the user chose otherwise. */
    private final java.util.Set<Part> parts = java.util.concurrent.ConcurrentHashMap.newKeySet();
    {
        parts.addAll(List.of(Part.values()));
    }

    /** @param periodSeconds the candle of the melody, one to five minutes; {@code realSeconds} the chart's own */
    private record Series(List<Candle> candles, int closed, long periodSeconds, long realSeconds) {
    }

    /** The daily candles of the last years, the long course behind the chart. */
    private record Days(List<Candle> candles, int closed) {
        static final Days NONE = new Days(List.of(), 0);
    }

    /** A note of a sentence that is still to be struck (velocity above 0) or let go (0). */
    private record Due(int beat, int channel, int pitch, int velocity) {
    }

    // The other tracks of the piece.
    private final java.util.Set<String> silenced = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Composer composer = new Composer(EventSources.standard(), id -> !silenced.contains(id));
    private final Executor analyst;
    private final java.util.concurrent.atomic.AtomicBoolean analysing = new java.util.concurrent.atomic.AtomicBoolean();
    private final List<Due> due = new ArrayList<>();
    private Series analysedSeries;
    private Days analysedDays;
    private int leadOwnedUntil;
    private int sentProgram = -1;
    private int sentReverb = -1;
    private int phraseNotes;
    private int phraseDirection;
    private int lastStruck = -1;
    private int lastStrikeBeat;

    /**
     * @param opener       opens the sound output; may throw {@link IllegalStateException} with a message for the user
     * @param clockSeconds the time in seconds, from which the running candle is told
     */
    public MarketMusic(SoundSwitch soundSwitch, VoiceActivity voices, Supplier<MidiOut> opener, SoundProfile profile,
                       LongSupplier clockSeconds) {
        this(soundSwitch, voices, opener, profile, clockSeconds, true);
    }

    /** @param ownThread false in tests, which call {@link #beat()} themselves */
    MarketMusic(SoundSwitch soundSwitch, VoiceActivity voices, Supplier<MidiOut> opener, SoundProfile profile,
                LongSupplier clockSeconds, boolean ownThread) {
        this.ownThread = ownThread;
        if (ownThread) {
            // The pattern recognition takes its time; the notes must not wait for it.
            this.analyst = Executors.newSingleThreadExecutor(task -> {
                Thread thread = new Thread(task, "market-music-analysis");
                thread.setDaemon(true);
                return thread;
            });
        } else {
            this.analyst = Runnable::run;
        }
        this.soundSwitch = soundSwitch;
        this.voices = voices;
        this.opener = opener;
        this.profile = profile;
        this.clockSeconds = clockSeconds;
    }

    /** The application's music. */
    public static MarketMusic get() {
        return INSTANCE;
    }

    /** Whether this chart is the one being played. */
    public boolean follows(Object chart) {
        return chart != null && source == chart;
    }

    /** What the music is doing or waiting for. */
    public enum State {
        OFF("aus"),
        SOUNDS_OFF("Die Töne sind an der Uhr ausgeschaltet."),
        WAITING("Eingeschaltet, aber es kommt gerade kein Kurs. Sie spielt mit dem nächsten Kurs."),
        PLAYING("Spielt."),
        QUIETER("Leiser, solange ein Berater spricht oder ein Anruf läuft."),
        MICROPHONE("Stumm, solange das Mikrofon für ein Diktat offen ist.");

        private final String text;

        State(String text) {
            this.text = text;
        }

        /** In words for the user. */
        public String text() {
            return text;
        }
    }

    /** What the music is doing right now; shown at the button and written to the log at every change. */
    public State state() {
        return state;
    }

    /** Why the music cannot play, in words for the user; null while nothing is wrong. */
    public String problem() {
        return problem;
    }

    /** Tells the listener when another chart is followed, the music stops or a problem appears; on any thread. */
    public Runnable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Whether any chart is being played. */
    public boolean playing() {
        return source != null;
    }

    /** Plays this chart from now on, and no other. */
    public void follow(Object chart) {
        synchronized (lock) {
            source = chart;
            problem = null;
            latestPrice = 0;
            days = Days.NONE;
            generation++;
            greet = true;
            if (ownThread && running == null) {
                if (scheduler == null) {
                    scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
                        Thread thread = new Thread(task, "market-music");
                        thread.setDaemon(true);
                        return thread;
                    });
                }
                running = scheduler.scheduleAtFixedRate(this::safeBeat, 0, 1000 / BEATS, TimeUnit.MILLISECONDS);
            }
        }
        changed();
    }

    /** Stops the music if this chart is the one being played. */
    public void stop(Object chart) {
        synchronized (lock) {
            if (source != chart) return;
            source = null;
            generation++;
        }
        changed();
    }

    /** The chart shows another instrument: the melody starts anew. */
    public void restart(Object chart) {
        synchronized (lock) {
            if (source != chart) return;
            latestPrice = 0;
            days = Days.NONE;
            generation++;
        }
    }

    /** A price of the followed chart; prices of other charts are ignored. */
    public void price(Object chart, double price) {
        if (!follows(chart) || !(price > 0)) return;
        latestPrice = price;
        priceSerial++;
    }

    /**
     * The candles of the followed chart, for trend and usual range.
     *
     * @param closed how many of them are closed
     * @param period the length of one candle
     */
    public void candles(Object chart, List<Candle> candles, int closed, Duration period) {
        if (!follows(chart)) return;
        // The melody starts anew with every candle, but no more often than once a minute and at least every five.
        long seconds = Math.max(60, Math.min(300, period == null ? 60 : period.getSeconds()));
        series = new Series(candles, closed, seconds, period == null ? 60 : Math.max(1, period.getSeconds()));
    }

    /**
     * The daily candles of the last years of the followed chart's share: the long course that gives the
     * piece its lead instrument, its overture, the long time levels and the levels of support and resistance.
     * Without them the music plays from the chart's own candles alone.
     *
     * @param closed how many of them are closed
     */
    public void daily(Object chart, List<Candle> candles, int closed) {
        if (!follows(chart) || candles == null) return;
        days = new Days(candles, closed);
    }

    private void safeBeat() {
        try {
            beat();
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Market music stopped", failure);
            fail("Die Musik wurde nach einem Fehler beendet: " + failure.getMessage());
        }
    }

    /** One tenth of a second of music. */
    void beat() {
        Object playing = source;
        if (playing == null) {
            silence();
            state(State.OFF);
            synchronized (lock) {
                if (source == null && running != null) {
                    running.cancel(false);
                    running = null;
                }
            }
            return;
        }
        if (!soundSwitch.on()) {
            silence();
            state(State.SOUNDS_OFF);
            return;
        }
        if (out == null && !open()) return;
        if (playedGeneration != generation) {
            releaseAll();
            playedGeneration = generation;
            melody = new PriceMelody(profile);
            composer.reset();
            analysedSeries = null;
            analysedDays = null;
            phraseNotes = 0;
            lastStruck = -1;
            startSerial = seenSerial;
            seenSeries = null;
            lastPriceBeat = beat;
        }
        share();
        if (greet) {
            // Switched on: the harp answers at once, on the way every note of the music takes.
            greet = false;
            releaseMark();
            for (int note : MARK_NOTES) out.noteOn(MARK, note, Math.min(127, profile.markVelocity() + GREETING_EXTRA));
            markBeats = 0;
            LOG.log(System.Logger.Level.INFO, "Market music: switched on, greeting played");
        }
        Series now = series;
        if (now != seenSeries) {
            // Trend and usual range change only when a candle closes.
            if (seenSeries == null || now.closed() != seenSeries.closed() || now.candles().size() != seenSeries.candles().size()) {
                tonality = MarketTonality.of(now.candles(), now.closed());
                usualRange = MarketTonality.usualRange(now.candles(), now.closed());
            }
            seenSeries = now;
        }
        analyse(now);
        if (beat % BEATS == 0 && priceSerial != seenSerial && latestPrice > 0) {
            seenSerial = priceSerial;
            lastPriceBeat = beat;
            play(melody.next(latestPrice, clockSeconds.getAsLong() / now.periodSeconds(), usualRange, tonality));
        }
        // Once a second the composer looks at the running price: seams and events become sentences.
        if (beat % BEATS == 0 && latestPrice > 0 && beat - lastPriceBeat <= IDLE_BEATS) composer.tick(latestPrice, beat * 100L);
        Sentence sentence = composer.next(beat * 100L);
        if (sentence != null) begin(sentence);
        sound();
        if (phraseNotes > 0 && beat - lastStrikeBeat > PHRASE_PAUSE_BEATS) {
            // No note for a while: the phrase is over, and its ending says where the price stands.
            if (phraseNotes >= 2) composer.phraseEnded(lastStruck, beat * 100L);
            phraseNotes = 0;
            phraseDirection = 0;
        }
        if (!hears(Part.MELODY)) release();
        if (held >= 0 && beat >= leadOwnedUntil && ++heldBeats > holdBeats()) release();
        if (markBeats >= 0 && ++markBeats > MARK_BEATS) releaseMark();
        beat++;
        state(voices.listening() ? State.MICROPHONE
                : beat - lastPriceBeat > IDLE_BEATS || seenSerial == startSerial ? State.WAITING
                : voices.speaking() || voices.conversing() ? State.QUIETER : State.PLAYING);
    }

    private void state(State now) {
        if (now == state) return;
        state = now;
        LOG.log(System.Logger.Level.INFO, "Market music: {0}", now);
        changed();
    }

    private void play(PriceMelody.Tone tone) {
        if (tone.newCandle()) {
            release();
            releaseMark();
            if (hears(Part.CANDLE)) {
                for (int note : MARK_NOTES) out.noteOn(MARK, note, profile.markVelocity());
                markBeats = 0;
            }
        }
        if (tone.strike() && hears(Part.MELODY) && beat >= leadOwnedUntil) {
            release();
            lead();
            int velocity = (int) Math.round(profile.melodyVelocity() + profile.melodyUnrest() * tone.unrest()
                    + (tone.jump() >= 2 ? profile.melodyJump() : 0));
            // Under a sentence of the other tracks the melody steps back; breaking out of a squeeze it plays out.
            if (composer.sounding(beat * 100L)) velocity = (int) Math.round(velocity * UNDER_A_SENTENCE);
            else if (manner() == Manner.WIDE) velocity += 12;
            out.noteOn(MELODY, tone.pitch(), Math.max(1, Math.min(127, velocity)));
            held = tone.pitch();
            heldBeats = 0;
            // A phrase ends where the melody turns after at least three notes one way.
            int direction = lastStruck < 0 ? 0 : Integer.signum(tone.pitch() - lastStruck);
            if (phraseNotes >= 3 && direction != 0 && phraseDirection != 0 && direction != phraseDirection) {
                composer.phraseEnded(lastStruck, beat * 100L);
                phraseNotes = 0;
            }
            phraseNotes++;
            if (direction != 0) phraseDirection = direction;
            lastStruck = tone.pitch();
            lastStrikeBeat = beat;
        }
    }

    /** The analysis of the closed candles, apart from the playing; one at a time, the newest state next. */
    private void analyse(Series now) {
        Days course = days;
        if ((now == analysedSeries && course.equals(analysedDays)) || now.candles().isEmpty()) return;
        if (analysedSeries != null && course.equals(analysedDays) && now.closed() == analysedSeries.closed()
                && now.candles().size() == analysedSeries.candles().size()) {
            analysedSeries = now;
            return;
        }
        if (!analysing.compareAndSet(false, true)) return;
        analysedSeries = now;
        analysedDays = course;
        long asked = generation;
        Composer.Analysis before = composer.analysis();
        analyst.execute(() -> {
            try {
                Composer.Analysis result = Composer.analyse(now.candles(), now.closed(), now.realSeconds(),
                        course.candles(), course.closed(), before);
                if (generation == asked) composer.take(result);
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Market music: analysis failed", failure);
            } finally {
                analysing.set(false);
            }
        });
    }

    /** A sentence begins: its notes are struck and let go on the beats to come. */
    private void begin(Sentence sentence) {
        LOG.log(System.Logger.Level.INFO, "Market music: {0}", sentence.name());
        for (com.aresstack.aitrader.analysis.sound.orchestra.Tone tone : sentence.tones()) {
            int channel = switch (tone.track()) {
                case LEAD -> MELODY;
                case HOME -> HOME;
                case LEVELS -> LEVELS;
                case WITNESS -> WITNESS;
                case FORMATION -> FORMATION;
                case THRESHOLD -> THRESHOLD;
            };
            int on = beat + (int) Math.round(tone.at() / 100.0);
            due.add(new Due(on, channel, tone.pitch(), tone.velocity()));
            // The end is rounded as a point in time, not as a length: otherwise it could fall behind the next
            // strike of the same note and cut that one off.
            int off = beat + (int) Math.round((tone.at() + tone.length()) / 100.0);
            due.add(new Due(Math.max(on + 1, off), channel, tone.pitch(), 0));
        }
        if (sentence.uses(Track.LEAD)) {
            // The overture plays on the lead instrument; the running price waits until it is over.
            release();
            lead();
            leadOwnedUntil = beat + sentence.length() / 100 + 3;
        }
    }

    /** Strikes and lets go what is due on this beat. */
    private void sound() {
        if (due.isEmpty()) return;
        for (java.util.Iterator<Due> each = due.iterator(); each.hasNext(); ) {
            Due note = each.next();
            if (note.beat() > beat) continue;
            if (note.velocity() == 0) out.noteOff(note.channel(), note.pitch());
            else out.noteOn(note.channel(), note.pitch(), note.velocity());
            each.remove();
        }
    }

    /** The lead voice's instrument and its manner of playing, sent when they change. */
    private void lead() {
        int program = hears(Composer.INSTRUMENT) ? composer.lead().program() : profile.melodyProgram();
        if (program != sentProgram) {
            out.program(MELODY, program);
            sentProgram = program;
        }
        Manner manner = manner();
        int reverb = manner == Manner.NARROW ? NARROW_REVERB : manner == Manner.WIDE ? WIDE_REVERB : USUAL_REVERB;
        if (reverb != sentReverb) {
            out.control(MELODY, REVERB, reverb);
            sentReverb = reverb;
        }
    }

    private Manner manner() {
        return hears(Composer.MANNER) ? composer.manner() : Manner.USUAL;
    }

    /** How long a melody note that nothing follows is held. */
    private int holdBeats() {
        Manner manner = manner();
        return manner == Manner.NARROW ? NARROW_BEATS : manner == Manner.WIDE ? WIDE_BEATS : USUAL_BEATS;
    }

    private boolean open() {
        try {
            out = opener.get();
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Market music cannot play: {0}", failure.getMessage());
            fail(failure.getMessage());
            return false;
        }
        out.program(MELODY, profile.melodyProgram());
        out.program(MARK, profile.markProgram());
        out.program(HOME, Voicing.HOME_PROGRAM);
        out.program(LEVELS, Voicing.LEVELS_PROGRAM);
        out.program(WITNESS, Voicing.WITNESS_PROGRAM);
        out.program(FORMATION, Voicing.FORMATION_PROGRAM);
        out.program(THRESHOLD, Voicing.THRESHOLD_PROGRAM);
        out.control(HOME, REVERB, 85);
        out.control(LEVELS, REVERB, 80);
        out.control(WITNESS, REVERB, 40);
        out.control(FORMATION, REVERB, 30);
        out.control(THRESHOLD, REVERB, 20);
        sentProgram = profile.melodyProgram();
        sentReverb = USUAL_REVERB;
        out.control(MELODY, REVERB, USUAL_REVERB);
        out.control(MARK, REVERB, 85);
        sentShare = -1;
        return true;
    }

    /** Full loudness, the share that stays while an advisor speaks or a call runs, or nothing during a dictation. */
    private void share() {
        int share = voices.listening() ? 0
                : voices.speaking() || voices.conversing() ? (int) Math.round(100 * profile.spokenShare()) : 100;
        int loudness = volume;
        int sending = share * 1000 + loudness;
        if (sending == sentShare) return;
        for (int channel = 0; channel < CHANNEL_VOLUME.length; channel++) {
            if (CHANNEL_VOLUME[channel] == 0) continue;
            out.control(channel, VOLUME, Math.min(127, CHANNEL_VOLUME[channel] * share / 100 * loudness / DEFAULT_VOLUME));
        }
        sentShare = sending;
    }

    /** Whether this part of the music is heard. */
    public boolean hears(Part part) {
        return parts.contains(part);
    }

    /** Turns a part of the music on or off; holds at once and is remembered for the next start. */
    public void hear(Part part, boolean on) {
        if (on) parts.add(part);
        else parts.remove(part);
        if (this != INSTANCE) return;
        try {
            java.util.prefs.Preferences.userNodeForPackage(MarketMusic.class).putBoolean(PART_KEY + part.name(), on);
        } catch (RuntimeException e) {
            // The choice then holds until the application closes.
        }
    }

    /** The other parts of the piece that can be heard or left out: the fixed ones, then one per kind of event. */
    public List<Composer.Choice> voices() {
        return composer.choices();
    }

    /** Whether that part, by its id, is heard. */
    public boolean hears(String voice) {
        return !silenced.contains(voice);
    }

    /** Turns one of {@link #voices()} on or off; holds at once and is remembered for the next start. */
    public void hear(String voice, boolean on) {
        if (on) silenced.remove(voice);
        else silenced.add(voice);
        if (this != INSTANCE) return;
        try {
            java.util.prefs.Preferences.userNodeForPackage(MarketMusic.class).putBoolean(VOICE_KEY + voice, on);
        } catch (RuntimeException e) {
            // The choice then holds until the application closes.
        }
    }

    /** What the piece rests on right now, in a few lines for the tooltip: instrument, time levels, where the price stands. */
    public String hearing() {
        return source == null ? "" : composer.describe();
    }

    /** How loud the music plays, 0 to 100; {@value #DEFAULT_VOLUME} is the loudness it was composed for. */
    public int volume() {
        return volume;
    }

    /** Sets the loudness; heard at once while the music plays, and remembered for the next start. */
    public void volume(int value) {
        volume = Math.max(0, Math.min(100, value));
        if (this != INSTANCE) return;
        try {
            java.util.prefs.Preferences.userNodeForPackage(MarketMusic.class).putInt(VOLUME_KEY, volume);
        } catch (RuntimeException e) {
            // The loudness then holds until the application closes.
        }
    }

    private void release() {
        if (held >= 0) out.noteOff(MELODY, held);
        held = -1;
    }

    private void releaseMark() {
        if (markBeats >= 0) for (int note : MARK_NOTES) out.noteOff(MARK, note);
        markBeats = -1;
    }

    private void releaseAll() {
        // What a sentence still holds is let go, what it has not struck yet stays unsaid.
        // Only a note whose end comes before its next strike is sounding.
        java.util.Map<Integer, Due> next = new java.util.HashMap<>();
        for (Due note : due) {
            next.merge(note.channel() * 128 + note.pitch(), note, (first, other) -> other.beat() < first.beat() ? other : first);
        }
        for (Due note : next.values()) if (note.velocity() == 0) out.noteOff(note.channel(), note.pitch());
        due.clear();
        leadOwnedUntil = 0;
        release();
        releaseMark();
    }

    /** Nothing sounds and the sound output is given back. */
    private void silence() {
        if (out == null) return;
        releaseAll();
        out.close();
        out = null;
        playedGeneration = -1;
    }

    private void fail(String message) {
        synchronized (lock) {
            problem = message;
            source = null;
            generation++;
        }
        changed();
    }

    private void changed() {
        for (Runnable listener : new ArrayList<>(listeners)) listener.run();
    }
}
