package demo.ui.fx.sound;

import com.aresstack.aitrader.analysis.sound.SoundProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The music without a sound card: what would be sent to the synthesizer is written down instead. */
class MarketMusicTest {
    private final List<String> sent = new ArrayList<>();
    private int opened;
    private boolean noOutput;
    private long seconds = 600;
    private Preferences store;
    private SoundSwitch sounds;
    private VoiceActivity voices;
    private MarketMusic music;
    private final Object chart = new Object();

    private final class Recorder implements MidiOut {
        @Override public void program(int channel, int program) {
            sent.add("program " + channel + " " + program);
        }

        @Override public void noteOn(int channel, int pitch, int velocity) {
            sent.add("on " + channel + " " + pitch);
        }

        @Override public void noteOff(int channel, int pitch) {
            sent.add("off " + channel + " " + pitch);
        }

        @Override public void control(int channel, int controller, int value) {
            sent.add("control " + channel + " " + controller + " " + value);
        }

        @Override public void close() {
            sent.add("close");
        }
    }

    @BeforeEach void setUp() {
        store = Preferences.userRoot().node("aitrader-test-music-" + System.nanoTime());
        sounds = new SoundSwitch(store);
        voices = new VoiceActivity();
        music = new MarketMusic(sounds, voices, () -> {
            if (noOutput) throw new IllegalStateException("Keine Tonausgabe");
            opened++;
            return new Recorder();
        }, SoundProfile.calm(), () -> seconds, false);
    }

    @AfterEach void tearDown() throws Exception {
        music.stop(chart);
        store.removeNode();
    }

    /** One second of music. */
    private void second() {
        for (int i = 0; i < 10; i++) music.beat();
        seconds++;
    }

    private long count(String start) {
        return sent.stream().filter(line -> line.startsWith(start)).count();
    }

    @Test void nothingSoundsUntilAChartAsksForIt() {
        music.price(chart, 26400);
        second();
        assertEquals(0, opened);
        assertFalse(music.follows(chart));
    }

    @Test void theRunningPriceBecomesNotesOverAHeldChord() {
        music.follow(chart);
        music.price(chart, 26400);
        second();
        assertEquals(1, opened);
        assertTrue(sent.contains("program 0 4") && sent.contains("program 1 48") && sent.contains("program 2 46"));
        assertTrue(sent.contains("on 0 72"), "the first price is the centre: " + sent);
        assertEquals(5, count("on 1 "), "the chord of the neutral scale");

        music.price(chart, 26400.4);
        second();
        assertEquals(1, count("on 0 "), "a price on the same step strikes nothing");

        // Without candles a step is two hundredths of a per cent, 5.28 points here.
        music.price(chart, 26406);
        second();
        assertTrue(sent.contains("off 0 72") && sent.contains("on 0 74"), sent.toString());
    }

    @Test void onlyTheNewestPriceOfASecondIsPlayedAndOtherChartsAreIgnored() {
        music.follow(chart);
        music.price(chart, 26400);
        second();
        for (double price : new double[]{26420, 26380, 26406}) music.price(chart, price);
        music.price(new Object(), 30000);
        second();
        assertEquals(2, count("on 0 "));
        assertTrue(sent.contains("on 0 74"));
    }

    @Test void theSwitchOfTheClockSilencesAndTheMusicComesBack() {
        music.follow(chart);
        music.price(chart, 26400);
        second();
        sounds.set(false);
        music.beat();
        assertEquals("close", sent.getLast());
        assertTrue(sent.contains("off 0 72"), "nothing is left sounding");
        assertTrue(music.follows(chart), "the choice stays");

        sent.clear();
        music.price(chart, 26400);
        second();
        assertTrue(sent.isEmpty(), "silent while the sounds are off");

        sounds.set(true);
        music.price(chart, 26401);
        second();
        assertEquals(2, opened);
        assertEquals(1, count("on 0 "));
    }

    @Test void anotherChartTakesOverAndStoppingGivesTheOutputBack() {
        Object other = new Object();
        music.follow(chart);
        music.price(chart, 26400);
        second();
        music.follow(other);
        assertFalse(music.follows(chart));
        music.price(other, 180);
        second();
        assertTrue(sent.contains("off 0 72") && sent.contains("on 0 72"), "the melody starts anew at the centre");

        music.stop(chart);
        assertTrue(music.follows(other), "only the chart that plays can stop the music");
        music.stop(other);
        music.beat();
        assertEquals("close", sent.getLast());
    }

    @Test void theMusicStepsBackForAnAdvisorAndIsSilentForADictation() {
        music.follow(chart);
        music.price(chart, 26400);
        second();
        assertTrue(sent.contains("control 0 7 100"));
        assertEquals(MarketMusic.State.PLAYING, music.state());

        Runnable spoken = voices.beginSpeaking();
        music.beat();
        assertTrue(sent.contains("control 0 7 60") && sent.contains("control 1 7 60"), sent.toString());
        assertEquals(MarketMusic.State.QUIETER, music.state());
        Runnable heard = voices.beginListening();
        music.beat();
        assertTrue(sent.contains("control 0 7 0") && sent.contains("control 2 7 0"));
        assertEquals(MarketMusic.State.MICROPHONE, music.state());
        heard.run();
        heard.run();
        spoken.run();
        assertFalse(voices.speaking() || voices.listening(), "an end counts only once");
        music.beat();
        // Full loudness again, on every track down to the last.
        assertTrue(sent.subList(sent.lastIndexOf("control 0 7 0"), sent.size()).contains("control 3 7 84"));
        assertEquals("control 8 7 108", sent.getLast());
    }

    /** A call keeps its microphone open from the first word to hanging up; the music must not be silent all that time. */
    @Test void aRunningCallMakesTheMusicQuieterNotSilent() {
        music.follow(chart);
        music.price(chart, 26400);
        second();
        Runnable call = voices.beginConversing();
        music.price(chart, 26406);
        second();
        assertTrue(sent.contains("control 0 7 60"), sent.toString());
        assertFalse(sent.contains("control 0 7 0"));
        assertTrue(sent.contains("on 0 74"), "the melody goes on during the call");
        assertEquals(MarketMusic.State.QUIETER, music.state());
        sent.clear();
        call.run();
        music.beat();
        assertEquals(MarketMusic.State.PLAYING, music.state());
        assertTrue(sent.contains("control 0 7 100") && sent.contains("control 2 7 90"), sent.toString());
    }

    @Test void theStateSaysWhyNothingSounds() {
        assertEquals(MarketMusic.State.OFF, music.state());
        List<MarketMusic.State> told = new ArrayList<>();
        music.onChange(() -> told.add(music.state()));
        music.follow(chart);
        music.beat();
        assertEquals(MarketMusic.State.WAITING, music.state(), "no price yet");
        music.price(chart, 26400);
        second();
        assertEquals(MarketMusic.State.PLAYING, music.state());
        for (int i = 0; i < 20; i++) second();
        assertEquals(MarketMusic.State.WAITING, music.state(), "the market went quiet");
        sounds.set(false);
        music.beat();
        assertEquals(MarketMusic.State.SOUNDS_OFF, music.state());
        music.stop(chart);
        music.beat();
        assertEquals(MarketMusic.State.OFF, music.state());
        assertTrue(told.containsAll(List.of(MarketMusic.State.WAITING, MarketMusic.State.PLAYING, MarketMusic.State.SOUNDS_OFF)));
    }

    @Test void aNewCandleLetsTheNoteGoAndMarksItQuietly() {
        music.follow(chart);
        music.price(chart, 26400);
        second();
        second(); // the harp that greeted has ended
        seconds = 660;
        music.price(chart, 26401);
        sent.clear();
        second();
        assertEquals(List.of("off 0 72", "on 2 60", "on 2 67"), sent.subList(0, 3));
        assertEquals(0, count("on 0 "), "the change of candle strikes no melody note");
        second();
        assertTrue(sent.contains("off 2 60") && sent.contains("off 2 67"), "the mark ends by itself");
    }

    @Test void switchingOnIsAnsweredAtOnceEvenWithoutAPrice() {
        music.follow(chart);
        music.beat();
        assertTrue(sent.contains("on 2 60") && sent.contains("on 2 67"), "the harp greets on the music's own way: " + sent);
        assertEquals(0, count("on 0 "), "no melody without a price");
        second();
        assertEquals(MarketMusic.State.WAITING, music.state());
        assertTrue(music.playing());
    }

    private static List<com.aresstack.aitrader.domain.Candle> candles(double scatter) {
        List<com.aresstack.aitrader.domain.Candle> candles = new java.util.ArrayList<>();
        java.util.Random random = new java.util.Random(7);
        double price = 26400;
        for (int i = 0; i < 30; i++) {
            double open = price;
            price *= 1 + random.nextGaussian() * scatter;
            java.math.BigDecimal o = java.math.BigDecimal.valueOf(open), c = java.math.BigDecimal.valueOf(price);
            candles.add(new com.aresstack.aitrader.domain.Candle(java.time.Instant.ofEpochSecond(60L * i), o, o.max(c), o.min(c), c, 0L));
        }
        return candles;
    }

    private int lastExpression() {
        return Integer.parseInt(sent.stream().filter(line -> line.startsWith("control 1 11 ")).reduce((a, b) -> b).orElseThrow().substring(13));
    }

    @Test void theBackgroundIsSilentOnAStillMarketAndSwellsWithTheFluctuation() {
        List<com.aresstack.aitrader.domain.Candle> still = candles(0.00005);
        music.follow(chart);
        music.candles(chart, still, still.size(), java.time.Duration.ofMinutes(1));
        music.price(chart, still.getLast().close().doubleValue());
        for (int i = 0; i < 20; i++) second();
        assertEquals(0, lastExpression(), "a still market has no background");
        assertEquals(0, count("on 3 "), "and no bass");

        List<com.aresstack.aitrader.domain.Candle> restless = candles(0.001);
        music.candles(chart, restless, restless.size(), java.time.Duration.ofMinutes(1));
        for (int i = 0; i < 20; i++) {
            music.price(chart, restless.getLast().close().doubleValue() + i % 2);
            second();
        }
        assertTrue(lastExpression() > 50, "a restless market is heard in the strings: " + lastExpression());
        assertTrue(count("on 3 36") >= 3, "and the bass sounds every four seconds: " + count("on 3 36"));
        assertTrue(count("on 1 36") >= 4, "the strings are bowed anew every four seconds");
    }

    @Test void eachPartCanBeLeftOut() {
        List<com.aresstack.aitrader.domain.Candle> restless = candles(0.001);
        music.hear(MarketMusic.Part.BACKGROUND, false);
        music.hear(MarketMusic.Part.CANDLE, false);
        music.follow(chart);
        music.candles(chart, restless, restless.size(), java.time.Duration.ofMinutes(1));
        music.beat();
        sent.clear();
        for (int i = 0; i < 12; i++) {
            music.price(chart, 26400 + 40 * i);
            seconds += 20;
            second();
        }
        assertTrue(count("on 0 ") > 3, "the melody plays");
        assertEquals(0, count("on 1 "), "no strings");
        assertEquals(0, count("on 3 "), "no bass");
        assertEquals(0, count("on 2 "), "no harp for a new candle");

        music.hear(MarketMusic.Part.MELODY, false);
        music.hear(MarketMusic.Part.BACKGROUND, true);
        sent.clear();
        for (int i = 0; i < 6; i++) {
            music.price(chart, 26900 + 40 * i);
            second();
        }
        assertEquals(0, count("on 0 "), "no melody");
        assertTrue(count("on 1 ") > 0, "the background alone");
    }

    @Test void theLoudnessIsHeardAtOnce() {
        music.follow(chart);
        music.price(chart, 26400);
        second();
        assertTrue(sent.contains("control 0 7 100"), "composed loudness at first: " + sent);
        sent.clear();
        music.volume(40);
        music.beat();
        assertTrue(sent.contains("control 0 7 50") && sent.contains("control 2 7 45"), sent.toString());
        sent.clear();
        music.volume(100);
        music.beat();
        assertTrue(sent.contains("control 0 7 125"), sent.toString());
        music.volume(0);
        music.beat();
        assertTrue(sent.contains("control 0 7 0"), sent.toString());
    }

    @Test void aMarketThatSendsNothingFadesOut() {
        music.follow(chart);
        music.price(chart, 26400);
        second();
        for (int i = 0; i < 40; i++) second();
        assertTrue(sent.contains("off 0 72"), "the held note is let go");
        assertEquals("control 1 11 0", sent.stream().filter(line -> line.startsWith("control 1 11 ")).reduce((a, b) -> b).orElseThrow());
    }

    @Test void withoutASoundOutputTheMusicSaysWhyAndStops() {
        noOutput = true;
        List<String> told = new ArrayList<>();
        music.onChange(() -> told.add(String.valueOf(music.problem())));
        music.follow(chart);
        assertNull(music.problem());
        music.beat();
        assertNotNull(music.problem());
        assertFalse(music.follows(chart));
        assertEquals(List.of("null", "Keine Tonausgabe"), told);
    }
}
