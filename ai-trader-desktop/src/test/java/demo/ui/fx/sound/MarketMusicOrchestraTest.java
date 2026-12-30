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

    /**
     * The rule the music must never break again: no tone lies and no tone is struck again and again. Ten
     * minutes of a restless market with everything switched on; what is sent is read as notes with a
     * beginning and an end.
     */
    @Test void nothingEverLiesOrIsStruckAgainAndAgain() {
        music.hear(MarketMusic.Part.CANDLE, true);
        open();
        java.util.Random random = new java.util.Random(3);
        double price = TODAY;
        java.util.Map<String, Integer> began = new java.util.HashMap<>();
        java.util.Map<Integer, int[]> sounding = new java.util.TreeMap<>();
        int beats = 0, read = 0, silent = 0, longestBusy = 0, busy = 0;
        java.util.Map<Integer, Integer> open = new java.util.HashMap<>();
        for (int second = 0; second < 600; second++) {
            price *= 1 + random.nextGaussian() * 0.0006 + 0.004 * Math.sin(second / 40.0) / 40;
            music.price(chart, price);
            for (int i = 0; i < 10; i++) {
                music.beat();
                for (; read < sent.size(); read++) {
                    String[] line = sent.get(read).split(" ");
                    if (line[0].equals("on")) {
                        Integer before = began.put(line[1] + " " + line[2], beats);
                        if (before == null) open.merge(Integer.parseInt(line[1]), 1, Integer::sum);
                    } else if (line[0].equals("off") && began.remove(line[1] + " " + line[2]) != null) {
                        open.merge(Integer.parseInt(line[1]), -1, Integer::sum);
                    }
                }
                for (java.util.Map.Entry<String, Integer> note : began.entrySet()) {
                    assertTrue(beats - note.getValue() <= 21, "a note lies longer than two seconds: channel and note " + note.getKey()
                            + " since beat " + note.getValue());
                }
                boolean any = false;
                for (java.util.Map.Entry<Integer, Integer> channel : open.entrySet()) {
                    if (channel.getValue() <= 0) continue;
                    any = true;
                    sounding.computeIfAbsent(channel.getKey(), key -> new int[1])[0]++;
                }
                if (any) busy++;
                else {
                    silent++;
                    busy = 0;
                }
                longestBusy = Math.max(longestBusy, busy);
                beats++;
            }
            seconds++;
            if (seconds % 60 == 0) music.candles(chart, MINUTES, MINUTES.size(), Duration.ofMinutes(1));
        }
        assertTrue(count("on 0 ") > 100, "the market moved and the melody played: " + count("on 0 "));
        for (java.util.Map.Entry<Integer, int[]> channel : sounding.entrySet()) {
            assertTrue(channel.getValue()[0] < beats * 0.4, "channel " + channel.getKey() + " sounds "
                    + 100 * channel.getValue()[0] / beats + " % of the time");
        }
        assertTrue(silent > beats * 0.35, "silence is part of the piece: only " + 100 * silent / beats + " % of it");
        assertTrue(longestBusy <= 120, "never longer than twelve seconds without a breath: " + longestBusy / 10.0 + " s");
        assertEquals(0, count("on 1 ") + count("on 3 "), "the channels of the old background stay silent");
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
