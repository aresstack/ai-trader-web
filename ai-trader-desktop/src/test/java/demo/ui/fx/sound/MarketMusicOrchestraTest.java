package demo.ui.fx.sound;

import com.aresstack.aitrader.analysis.sound.SoundProfile;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntToDoubleFunction;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The other tracks of the piece, without a sound card: what the player sends for the composer's sentences. */
class MarketMusicOrchestraTest {
    /** Eight years of a steady rise, then two hours of minutes around the last price. */
    private static final List<Candle> DAILY = candles(2000, 86_400, i -> 40 * Math.exp(0.0005 * i) * (1 + 0.004 * Math.sin(i * 0.9)));
    private static final double TODAY = DAILY.getLast().close().doubleValue();
    private static final List<Candle> MINUTES = candles(120, 60, i -> TODAY * (1 + 0.0002 * Math.sin(i * 0.7)));

    private final List<String> sent = new ArrayList<>();
    private long seconds = 600;
    private Preferences store;
    private MarketMusic music;
    private final Object chart = new Object();

    private static List<Candle> candles(int count, long period, IntToDoubleFunction close) {
        List<Candle> candles = new ArrayList<>();
        double before = close.applyAsDouble(0);
        for (int i = 0; i < count; i++) {
            double now = close.applyAsDouble(i);
            candles.add(new Candle(Instant.ofEpochSecond(1_500_000_000L + period * i), BigDecimal.valueOf(before),
                    BigDecimal.valueOf(Math.max(before, now) * 1.0005), BigDecimal.valueOf(Math.min(before, now) * 0.9995),
                    BigDecimal.valueOf(now), 1000L));
            before = now;
        }
        return candles;
    }

    @BeforeEach void setUp() {
        store = Preferences.userRoot().node("aitrader-test-orchestra-" + System.nanoTime());
        music = player();
    }

    private MarketMusic player() {
        return new MarketMusic(new SoundSwitch(store), new VoiceActivity(), () -> new MidiOut() {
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
        }, SoundProfile.calm(), () -> seconds, false);
    }

    @AfterEach void tearDown() throws Exception {
        music.stop(chart);
        store.removeNode();
    }

    private void play(double price, int forSeconds) {
        for (int second = 0; second < forSeconds; second++) {
            music.price(chart, price);
            for (int i = 0; i < 10; i++) music.beat();
            seconds++;
        }
    }

    private void open() {
        music.follow(chart);
        music.candles(chart, MINUTES, MINUTES.size(), Duration.ofMinutes(1));
        music.daily(chart, DAILY, DAILY.size());
    }

    private long count(String start) {
        return sent.stream().filter(line -> line.startsWith(start)).count();
    }

    @Test void theLongCourseGivesTheLeadItsInstrumentAndOpensThePiece() {
        open();
        play(TODAY, 30);
        assertTrue(sent.contains("program 4 89") && sent.contains("program 5 48") && sent.contains("program 6 73")
                && sent.contains("program 7 107") && sent.contains("program 8 115"), "every track has its own colour");
        assertTrue(sent.contains("program 0 24"), "a steady rise plays the nylon guitar: " + sent);
        // The overture runs up on the lead's channel, then the strings walk through the levels, then the home voice rests.
        int overture = sent.indexOf("on 0 60"), levels = sent.indexOf("on 5 36"), home = sent.lastIndexOf("on 4 48");
        assertTrue(overture >= 0 && overture < levels && levels < home, sent.toString());
        assertTrue(count("on 0 ") >= 8, "the long course in time-lapse, a note for every step it rose: " + count("on 0 "));
        assertEquals(count("on 5 "), count("off 5 "), "no sound stands");
        assertEquals(count("on 4 "), count("off 4 "));
        assertTrue(music.hearing().contains("Nylongitarre") && music.hearing().contains("im üblichen Lauf"), music.hearing());
    }

    @Test void theRunningPriceWaitsUntilTheOvertureIsOver() {
        open();
        play(TODAY, 2);
        int before = sent.size();
        // A jump while the overture plays: the melody strikes nothing of its own, and plays again afterwards.
        play(TODAY * 1.01, 1);
        assertFalse(sent.subList(before, sent.size()).stream().anyMatch(line -> line.startsWith("on 0 ") && Integer.parseInt(line.substring(5)) > 90));
        play(TODAY * 1.01, 30);
        long struck = count("on 0 ");
        play(TODAY * 1.012, 2);
        assertTrue(count("on 0 ") > struck, "the price is the melody again");
    }

    @Test void everyTrackCanBeLeftOutAndTheChoiceIsNotWrittenByATest() {
        assertEquals(10, music.voices().size());
        for (String voice : List.of("overture", "levels", "home", "instrument")) music.hear(voice, false);
        assertFalse(music.hears("levels"));
        assertTrue(music.hears("zone"));
        open();
        play(TODAY, 30);
        assertEquals(0, count("on 5 "));
        assertEquals(0, count("on 4 "));
        assertFalse(sent.contains("program 0 24"), "the lead keeps the instrument of the sound");
        assertFalse(music.hearing().contains("Nylongitarre"));
        assertTrue(player().hears("levels"), "another player knows nothing of it");
    }

    @Test void stoppingLetsGoWhatASentenceHolds() {
        open();
        play(TODAY, 9);
        music.stop(chart);
        music.beat();
        assertTrue(count("on 5 ") > 0 || count("on 0 ") > 0, "something was playing");
        for (int channel = 4; channel <= 8; channel++) {
            assertEquals(count("on " + channel + " "), count("off " + channel + " "), "channel " + channel);
        }
        int size = sent.size();
        for (int i = 0; i < 50; i++) music.beat();
        assertFalse(sent.subList(size, sent.size()).stream().anyMatch(line -> line.startsWith("on ")), "nothing comes after");
    }

    @Test void anotherShareBeginsThePieceAnew() {
        open();
        play(TODAY, 30);
        long overtures = count("on 0 60");
        music.restart(chart);
        music.candles(chart, MINUTES, MINUTES.size(), Duration.ofMinutes(1));
        music.daily(chart, DAILY, DAILY.size());
        play(TODAY, 30);
        assertTrue(count("on 0 60") > overtures, "the overture of the new share");
    }
}
