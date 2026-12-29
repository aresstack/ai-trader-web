package demo.ui.fx.sound;

import com.aresstack.aitrader.analysis.sound.LongTermCharacter;
import com.aresstack.aitrader.analysis.sound.MarketTonality;
import com.aresstack.aitrader.analysis.sound.MarketUnrest;
import com.aresstack.aitrader.analysis.sound.PriceMelody;
import com.aresstack.aitrader.analysis.sound.SoundProfile;
import com.aresstack.aitrader.analysis.sound.Tonality;
import com.aresstack.aitrader.domain.Candle;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Plays the running price of one chart as music, computed here from fixed rules: the price picks the note of
 * the melody ({@link PriceMelody}), the trend the scale ({@link MarketTonality}), the unrest of the last
 * prices the loudness of a held chord. No model is asked and nothing leaves the computer.
 *
 * <p>What the chart does not show colours the music: the course of the last years ({@link LongTermCharacter})
 * picks the instrument of the melody, the scale and how high it plays. It is fixed per share and changes at
 * most from one day to the next, never while one listens.
 *
 * <p>One chart at a time is followed; following another one lets go of the first. The music is off until a
 * chart asks for it, obeys the {@link SoundSwitch} of the clock, steps back while an advisor speaks or a call
 * is running and is silent while the microphone is open for a dictation. It takes one price a second, the newest; a market that sends nothing
 * for a while fades out.
 *
 * <p>{@link #follow}, {@link #stop}, {@link #price} and {@link #candles} may be called from any thread; the
 * notes are made on the music's own thread.
 */
public final class MarketMusic {
    private static final System.Logger LOG = System.getLogger("demo.ui.fx.sound");
    public static final int DEFAULT_VOLUME = 80;
    private static final String VOLUME_KEY = "music.volume";
    private static final String PART_KEY = "music.part.";
    private static final String LONG_TERM_KEY = "music.longterm";
    private static final MarketMusic INSTANCE = new MarketMusic(SoundSwitch.get(), VoiceActivity.get(), SynthOut::open,
            SoundProfile.calm(), () -> System.currentTimeMillis() / 1000, true, CharacterInstruments.get());

    static {
        try {
            INSTANCE.volume = Math.max(0, Math.min(100,
                    java.util.prefs.Preferences.userNodeForPackage(MarketMusic.class).getInt(VOLUME_KEY, DEFAULT_VOLUME)));
            for (Part part : Part.values()) {
                boolean on = java.util.prefs.Preferences.userNodeForPackage(MarketMusic.class)
                        .getBoolean(PART_KEY + part.name(), part == Part.MELODY);
                if (on) INSTANCE.parts.add(part);
                else INSTANCE.parts.remove(part);
            }
            INSTANCE.longTerm = java.util.prefs.Preferences.userNodeForPackage(MarketMusic.class).getBoolean(LONG_TERM_KEY, true);
        } catch (RuntimeException e) {
            // Without a preferences store the music plays at its usual loudness, the melody alone.
        }
    }

    /** What the music consists of; each part says something about the market and can be heard or left out. */
    public enum Part {
        MELODY("Kurs steigt und fällt (Melodie)"),
        BACKGROUND("Schwankung des Marktes (Streicher und Bass im Hintergrund)"),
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
    private static final int CHORD = 1;
    private static final int MARK = 2;
    private static final int BASS = 3;
    /** Acoustic bass, as in the listening samples. */
    private static final int BASS_PROGRAM = 32;
    /** The bass note: two octaves under middle c, the root of every chord. */
    private static final int BASS_NOTE = 36;
    /** The background starts anew this often: the strings are bowed again, and the bass sounds while the market moves. */
    private static final int PULSE_BEATS = 40;
    private static final int BASS_BEATS = 32;
    /** Below this much unrest the bass stays silent. */
    private static final double BASS_FROM = 0.15;
    private static final int VOLUME = 7;
    private static final int EXPRESSION = 11;
    private static final int REVERB = 91;
    /** Beats a second. */
    private static final int BEATS = 10;
    /** A melody note that nothing follows is let go after this long. */
    private static final int HOLD_BEATS = 6 * BEATS;
    /** On a bowed or blown instrument a note is let go after this long: no tone may stand in the room. */
    private static final int SUSTAINED_HOLD_BEATS = 2 * BEATS;
    /** Without a new price for this long the music fades out. */
    private static final int IDLE_BEATS = 15 * BEATS;
    private static final int MARK_BEATS = 15;
    private static final int[] MARK_NOTES = {60, 67};
    private static final int CHORD_VELOCITY = 60;
    /** How much harder than a candle mark the harp is struck when the music is switched on. */
    private static final int GREETING_EXTRA = 30;
    private static final int[] CHANNEL_VOLUME = {100, 100, 90, 84};

    private final SoundSwitch soundSwitch;
    private final VoiceActivity voices;
    private final Supplier<MidiOut> opener;
    private final SoundProfile profile;
    private final LongSupplier clockSeconds;
    private final boolean ownThread;
    private final CharacterInstruments instruments;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Object lock = new Object();
    /** Set when a chart asks for the music; answered with the harp on the next beat that can play. */
    private volatile boolean greet;

    // Written by the callers, read by the music's thread.
    private volatile Object source;
    private volatile long generation;
    private volatile double latestPrice;
    private volatile long priceSerial;
    private volatile Series series = new Series(List.of(), 0, 60);
    private volatile String problem;
    private volatile State state = State.OFF;
    /** The long-term course of the followed chart's share; null until the chart has it. */
    private volatile LongTermCharacter course;
    private volatile boolean longTerm = true;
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
    private Tonality chord;
    private int held = -1;
    /** How much the market fluctuates, 0 to 1; what the background lets be heard. */
    private double activity;
    private int bassBeats = -1;
    private int pulseBeat;
    private int heldBeats;
    private int markBeats = -1;
    private int beat;
    private int lastPriceBeat;
    private double unrest;
    private double level;
    private double fade = 1;
    private int sentExpression = -1;
    private int sentShare = -1;
    private int sentProgram = -1;
    private int holdBeats = HOLD_BEATS;
    private int octave;
    private volatile int volume = DEFAULT_VOLUME;
    /** The parts that are heard; all of them unless the user chose otherwise. */
    private final java.util.Set<Part> parts = java.util.concurrent.ConcurrentHashMap.newKeySet();
    {
        parts.addAll(List.of(Part.values()));
    }

    private record Series(List<Candle> candles, int closed, long periodSeconds) {
    }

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
        this(soundSwitch, voices, opener, profile, clockSeconds, ownThread, new CharacterInstruments(null));
    }

    MarketMusic(SoundSwitch soundSwitch, VoiceActivity voices, Supplier<MidiOut> opener, SoundProfile profile,
                LongSupplier clockSeconds, boolean ownThread, CharacterInstruments instruments) {
        this.instruments = instruments;
        this.ownThread = ownThread;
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
            course = null;
            problem = null;
            latestPrice = 0;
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
            course = null;
            generation++;
        }
        changed();
    }

    /**
     * The long-term course of the followed chart's share, from its daily candles of the last years. It picks
     * the instrument of the melody, the scale and the register while {@link #longTerm()} is on.
     */
    public void longTerm(Object chart, LongTermCharacter character) {
        if (!follows(chart) || character == null || character.equals(course)) return;
        course = character;
        changed();
    }

    /** Whether the long-term course colours the music. */
    public boolean longTerm() {
        return longTerm;
    }

    /** Turns the colouring by the long-term course on or off; holds at once and is remembered for the next start. */
    public void longTerm(boolean on) {
        longTerm = on;
        changed();
        if (this != INSTANCE) return;
        try {
            java.util.prefs.Preferences.userNodeForPackage(MarketMusic.class).putBoolean(LONG_TERM_KEY, on);
        } catch (RuntimeException e) {
            // The choice then holds until the application closes.
        }
    }

    /** The course that colours the music right now; null while it is off or not known yet. */
    private LongTermCharacter colouring() {
        return longTerm ? course : null;
    }

    /** Whether trend and position of this course can be relied on: not with too short a history. */
    private static boolean reliable(LongTermCharacter character) {
        return character != null && character.reason().measure() != LongTermCharacter.Measure.YEARS_OF_HISTORY;
    }

    private static int octave(LongTermCharacter character) {
        if (!reliable(character)) return 0;
        return character.position() < 1.0 / 3 ? -1 : character.position() > 2.0 / 3 ? 1 : 0;
    }

    /**
     * What of the long-term course is heard and why, one line each, for the tooltip of the button; empty while
     * the colouring is off or no chart is played.
     */
    public String hearing() {
        if (!longTerm || source == null) return "";
        LongTermCharacter character = course;
        if (character == null) return "Langfristiger Verlauf: noch nicht geladen, es spielt das E-Piano.";
        MelodyInstrument instrument = instruments.of(character.kind());
        StringBuilder text = new StringBuilder(instrument.label()).append(": ");
        if (character.kind() != LongTermCharacter.Kind.NEUTRAL) text.append(character.kind().label()).append(", ");
        text.append(character.reason().text());
        if (!reliable(character)) return text.toString();
        text.append('\n').append(switch (character.trend()) {
            case MAJOR -> "Dur: langfristiger Trend aufwärts";
            case MINOR -> "Moll: langfristiger Trend abwärts";
            case NEUTRAL -> "Weder Dur noch Moll: langfristig kein klarer Trend";
        });
        text.append('\n').append(switch (octave(character)) {
            case 1 -> "Hohe Lage: Kurs im oberen Drittel zwischen Tief und Hoch der letzten Jahre";
            case -1 -> "Tiefe Lage: Kurs im unteren Drittel zwischen Tief und Hoch der letzten Jahre";
            default -> "Mittlere Lage: Kurs in der Mitte zwischen Tief und Hoch der letzten Jahre";
        });
        return text.toString();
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
        series = new Series(candles, closed, seconds);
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
            startSerial = seenSerial;
            seenSeries = null;
            unrest = 0;
            fade = 1;
            lastPriceBeat = beat;
        }
        share();
        // The long-term course picks the instrument, the register and the scale; without it the music is as it always was.
        LongTermCharacter character = colouring();
        MelodyInstrument instrument = character == null ? null : instruments.of(character.kind());
        int program = instrument == null ? profile.melodyProgram() : instrument.program();
        if (program != sentProgram) {
            release();
            out.program(MELODY, program);
            sentProgram = program;
        }
        holdBeats = instrument != null && instrument.sustained() ? SUSTAINED_HOLD_BEATS : HOLD_BEATS;
        octave = octave(character);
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
        if (beat % BEATS == 0 && priceSerial != seenSerial && latestPrice > 0) {
            seenSerial = priceSerial;
            lastPriceBeat = beat;
            play(melody.next(latestPrice, clockSeconds.getAsLong() / now.periodSeconds(), usualRange,
                    reliable(character) ? character.trend() : tonality));
        }
        if (!hears(Part.MELODY)) release();
        if (!hears(Part.BACKGROUND) && chord != null) {
            for (int note : profile.chords().get(chord)) out.noteOff(CHORD, note);
            chord = null;
            releaseBass();
        }
        if (beat % BEATS == 0) activity = MarketUnrest.of(now.candles(), now.closed(), now.periodSeconds(), latestPrice);
        if (chord != null && ++pulseBeat >= PULSE_BEATS) pulse();
        if (bassBeats >= 0 && ++bassBeats > BASS_BEATS) releaseBass();
        if (held >= 0 && ++heldBeats > holdBeats) release();
        if (markBeats >= 0 && ++markBeats > MARK_BEATS) releaseMark();
        // The chord swells and fades with the unrest; a market that has gone quiet fades out altogether.
        level += (activity - level) * 0.03;
        fade += ((beat - lastPriceBeat > IDLE_BEATS ? 0 : 1) - fade) * 0.05;
        int expression = (int) Math.round((profile.chordFloor() + profile.chordUnrest() * Math.pow(level, 0.8)) * fade);
        if (chord != null && expression != sentExpression) {
            out.control(CHORD, EXPRESSION, expression);
            sentExpression = expression;
        }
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
        unrest = tone.unrest();
        if (tone.newCandle()) {
            release();
            releaseMark();
            if (hears(Part.CANDLE)) {
                for (int note : MARK_NOTES) out.noteOn(MARK, note, profile.markVelocity());
                markBeats = 0;
            }
        }
        if (hears(Part.BACKGROUND) && tone.tonality() != chord) {
            // The new chord sounds before the old one is let go, so that the strings never break off.
            int[] before = chord == null ? new int[0] : profile.chords().get(chord);
            int[] after = profile.chords().get(tone.tonality());
            if (chord == null) {
                sentExpression = (int) Math.round((profile.chordFloor() + profile.chordUnrest() * Math.pow(level, 0.8)) * fade);
                pulseBeat = 0;
                out.control(CHORD, EXPRESSION, sentExpression);
            }
            for (int note : after) if (!contains(before, note)) out.noteOn(CHORD, note, CHORD_VELOCITY);
            for (int note : before) if (!contains(after, note)) out.noteOff(CHORD, note);
            chord = tone.tonality();
        }
        if (tone.strike() && hears(Part.MELODY)) {
            release();
            int velocity = (int) Math.round(profile.melodyVelocity() + profile.melodyUnrest() * tone.unrest()
                    + (tone.jump() >= 2 ? profile.melodyJump() : 0));
            int pitch = Math.max(0, Math.min(127, tone.pitch() + 12 * octave));
            out.noteOn(MELODY, pitch, Math.min(127, velocity));
            held = pitch;
            heldBeats = 0;
        }
    }

    /**
     * Every four seconds the background begins anew, as in the listening samples: the strings are bowed again,
     * and while the market moves the bass sounds, the harder the more it moves. On a still market neither is heard.
     */
    private void pulse() {
        pulseBeat = 0;
        int[] notes = profile.chords().get(chord);
        for (int note : notes) out.noteOff(CHORD, note);
        for (int note : notes) out.noteOn(CHORD, note, CHORD_VELOCITY);
        releaseBass();
        if (activity > BASS_FROM && fade > 0.5) {
            out.noteOn(BASS, BASS_NOTE, (int) Math.round(30 + 30 * Math.min(1.0, activity * 1.5)));
            bassBeats = 0;
        }
    }

    private void releaseBass() {
        if (bassBeats >= 0) out.noteOff(BASS, BASS_NOTE);
        bassBeats = -1;
    }

    private static boolean contains(int[] notes, int note) {
        for (int each : notes) if (each == note) return true;
        return false;
    }

    private boolean open() {
        try {
            out = opener.get();
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Market music cannot play: {0}", failure.getMessage());
            fail(failure.getMessage());
            return false;
        }
        sentProgram = -1;
        out.program(CHORD, profile.chordProgram());
        out.program(MARK, profile.markProgram());
        out.program(BASS, BASS_PROGRAM);
        out.control(BASS, REVERB, 40);
        out.control(MELODY, REVERB, 70);
        out.control(CHORD, REVERB, 90);
        out.control(MARK, REVERB, 85);
        sentShare = -1;
        sentExpression = -1;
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
        release();
        releaseMark();
        releaseBass();
        if (chord != null) for (int note : profile.chords().get(chord)) out.noteOff(CHORD, note);
        chord = null;
        level = 0;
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
