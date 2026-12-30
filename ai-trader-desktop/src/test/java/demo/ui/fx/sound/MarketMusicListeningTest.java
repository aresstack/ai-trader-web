package demo.ui.fx.sound;

import com.aresstack.aitrader.analysis.sound.SoundProfile;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.sound.midi.MidiChannel;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Synthesizer;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.prefs.Preferences;

/**
 * Not a check but a listening sample: the music exactly as the application plays it, with Java's own
 * instruments, on simulated prices of a still and of a moving market, written as WAV files. Run with
 * {@code AITRADER_LISTEN=<folder>}.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_LISTEN", matches = ".+")
class MarketMusicListeningTest {
    private static final AudioFormat FORMAT = new AudioFormat(44_100f, 16, 2, true, false);

    @Test void rendersAStillAndAMovingMarket() throws Exception {
        File folder = new File(System.getenv("AITRADER_LISTEN"));
        folder.mkdirs();
        render(new File(folder, "ruhig.wav"), 0.00006, true);
        render(new File(folder, "bewegt.wav"), 0.0006, true);
        render(new File(folder, "erst-ruhig-dann-bewegt.wav"), -1, true);
        render(new File(folder, "bewegt-ohne-harfe.wav"), 0.0006, false);
    }

    /**
     * The whole piece on a designed share: years of a steady rise, and two and a half minutes of a day on
     * which the price has come down to the level it last turned up at, falls through it and comes back. Beside the sound, a list of every note with its time and track is written, for a picture.
     * With {@code AITRADER_SOUNDFONT=<file.sf2>} the instruments of that file play instead of Java's own.
     */
    @Test void rendersTheOrchestra() throws Exception {
        File folder = new File(System.getenv("AITRADER_LISTEN"));
        folder.mkdirs();
        Random random = new Random(5);
        List<Candle> daily = new ArrayList<>();
        double price = 40;
        for (int i = 0; i < 2000; i++) {
            double before = price;
            price = 40 * Math.exp(0.0006 * i + 0.005 * Math.sin(i / 23.0) + 0.003 * Math.sin(i / 7.0)) * (1 + random.nextGaussian() * 0.002);
            daily.add(new Candle(Instant.ofEpochSecond(1_500_000_000L + 86_400L * i), BigDecimal.valueOf(before),
                    BigDecimal.valueOf(Math.max(before, price) * (1.001 + 0.003 * random.nextDouble())),
                    BigDecimal.valueOf(Math.min(before, price) * (0.999 - 0.003 * random.nextDouble())),
                    BigDecimal.valueOf(price), 1_000_000L));
        }
        // The level the share last turned up at, as the program itself finds it in the daily candles.
        com.aresstack.aitrader.analysis.reference.PriceZone support = new com.aresstack.aitrader.analysis.reference.ReferenceAnalysis()
                .zones(daily).stream().filter(zone -> zone.kind() == com.aresstack.aitrader.analysis.reference.PriceZone.Kind.SUPPORT)
                .max(java.util.Comparator.comparingDouble(com.aresstack.aitrader.analysis.reference.PriceZone::high)).orElseThrow();
        // Today the share has come down towards that level for two hours and stands a little above it.
        double above = support.high() * 1.0025;
        List<Candle> minutes = new ArrayList<>();
        double minute = price;
        for (int i = 0; i < 120; i++) {
            double before = minute;
            minute = (price + (above - price) * Math.pow((i + 1) / 120.0, 0.7)) * (1 + 0.0006 * Math.sin(i * 0.5)) * (1 + random.nextGaussian() * 0.0003);
            if (i == 119) minute = above;
            minutes.add(new Candle(Instant.ofEpochSecond(60L * i), BigDecimal.valueOf(before),
                    BigDecimal.valueOf(Math.max(before, minute) * (1.0001 + 0.0004 * random.nextDouble())),
                    BigDecimal.valueOf(Math.min(before, minute) * (0.9999 - 0.0004 * random.nextDouble())), BigDecimal.valueOf(minute), 1000L));
        }
        com.aresstack.aitrader.analysis.sound.orchestra.Composer.Analysis known = com.aresstack.aitrader.analysis.sound.orchestra.Composer
                .analyse(minutes, minutes.size(), 60, daily, daily.size(), null);
        double today = above;
        // Where the price goes, second by second: at ease, down to the level, along it, through it, and back.
        double[][] way = {{0, above}, {35, above * 1.0003}, {55, support.high()}, {75, support.middle()}, {92, support.low() * 0.9965},
                {100, support.low() * 0.997}, {130, above * 0.9995}, {150, above}};
        Preferences store = Preferences.userRoot().node("aitrader-listen-" + System.nanoTime());
        Synthesizer synthesizer = MidiSystem.getSynthesizer();
        AudioInputStream computed = (AudioInputStream) synthesizer.getClass()
                .getMethod("openStream", AudioFormat.class, Map.class).invoke(synthesizer, FORMAT, null);
        String font = System.getenv("AITRADER_SOUNDFONT");
        if (font != null && !font.isBlank()) {
            if (synthesizer.getDefaultSoundbank() != null) synthesizer.unloadAllInstruments(synthesizer.getDefaultSoundbank());
            synthesizer.loadAllInstruments(MidiSystem.getSoundbank(new File(font)));
        }
        MidiChannel[] channels = synthesizer.getChannels();
        int[] tenth = {0};
        StringBuilder notes = new StringBuilder("zehntel;spur;ton;staerke\n");
        MidiOut out = new MidiOut() {
            @Override public void program(int channel, int program) { channels[channel].programChange(program); }
            @Override public void noteOn(int channel, int pitch, int velocity) {
                channels[channel].noteOn(pitch, velocity);
                notes.append(tenth[0]).append(';').append(channel).append(';').append(pitch).append(';').append(velocity).append('\n');
            }
            @Override public void noteOff(int channel, int pitch) {
                channels[channel].noteOff(pitch);
                notes.append(tenth[0]).append(';').append(channel).append(';').append(pitch).append(";0\n");
            }
            @Override public void control(int channel, int controller, int value) { channels[channel].controlChange(controller, value); }
            @Override public void close() { }
        };
        long[] clock = {7200};
        Object chart = new Object();
        try {
            MarketMusic music = new MarketMusic(new SoundSwitch(store), new VoiceActivity(), () -> out,
                    SoundProfile.calm(), () -> clock[0], false);
            // As the application plays it when nothing was chosen: the melody and the tracks, no harp at a new candle.
            music.hear(MarketMusic.Part.CANDLE, false);
            music.follow(chart);
            music.candles(chart, List.copyOf(minutes), minutes.size(), Duration.ofMinutes(1));
            music.daily(chart, List.copyOf(daily), daily.size());
            ByteArrayOutputStream sound = new ByteArrayOutputStream();
            byte[] beat = new byte[4410 * 4];
            StringBuilder prices = new StringBuilder("sekunde;kurs\n");
            double open = today, high = today, low = today, now = today;
            for (int second = 0; second < 156; second++) {
                int leg = 0;
                while (leg < way.length - 2 && second >= way[leg + 1][0]) leg++;
                double share = Math.min(1, (second - way[leg][0]) / (way[leg + 1][0] - way[leg][0]));
                now = (way[leg][1] + (way[leg + 1][1] - way[leg][1]) * share) * (1 + random.nextGaussian() * 0.00025);
                high = Math.max(high, now);
                low = Math.min(low, now);
                prices.append(second).append(';').append(now).append('\n');
                music.price(chart, now);
                for (int i = 0; i < 10; i++) {
                    music.beat();
                    tenth[0]++;
                    int read = 0;
                    while (read < beat.length) read += computed.read(beat, read, beat.length - read);
                    sound.write(beat, 0, read);
                }
                clock[0]++;
                if (clock[0] % 60 == 0) {
                    // The minute of the fall and the minute of the break trade far more than the minutes before.
                    minutes.add(new Candle(Instant.ofEpochSecond(clock[0]), BigDecimal.valueOf(open), BigDecimal.valueOf(high),
                            BigDecimal.valueOf(low), BigDecimal.valueOf(now), 2600L));
                    open = high = low = now;
                    music.candles(chart, List.copyOf(minutes), minutes.size(), Duration.ofMinutes(1));
                }
            }
            byte[] bytes = sound.toByteArray();
            AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(bytes), FORMAT, bytes.length / 4),
                    AudioFileFormat.Type.WAVE, new File(folder, "orchester.wav"));
            java.nio.file.Files.writeString(new File(folder, "orchester-toene.csv").toPath(), notes);
            java.nio.file.Files.writeString(new File(folder, "orchester-kurs.csv").toPath(), prices
                    + "\n# schluss gestern;" + daily.getLast().close() + "\n# marke;" + support.low() + ";" + support.high() + ";" + support.touches() + ";" + support.lastTouch()
                    + "\n# korridor;" + Math.exp(known.corridor().middle() - known.corridor().halfWidth()) + ";"
                    + Math.exp(known.corridor().middle() + known.corridor().halfWidth())
                    + "\n# beschreibung;" + music.hearing().replace('\n', '|') + "\n");
        } finally {
            synthesizer.close();
            store.removeNode();
        }
    }

    /** @param scatter scatter of the minute returns; negative: still for a minute, then moving */
    private static void render(File file, double scatter, boolean all) throws Exception {
        Preferences store = Preferences.userRoot().node("aitrader-listen-" + System.nanoTime());
        Synthesizer synthesizer = MidiSystem.getSynthesizer();
        AudioInputStream computed = (AudioInputStream) synthesizer.getClass()
                .getMethod("openStream", AudioFormat.class, Map.class).invoke(synthesizer, FORMAT, null);
        MidiChannel[] channels = synthesizer.getChannels();
        MidiOut out = new MidiOut() {
            @Override public void program(int channel, int program) { channels[channel].programChange(program); }
            @Override public void noteOn(int channel, int pitch, int velocity) { channels[channel].noteOn(pitch, velocity); }
            @Override public void noteOff(int channel, int pitch) { channels[channel].noteOff(pitch); }
            @Override public void control(int channel, int controller, int value) { channels[channel].controlChange(controller, value); }
            @Override public void close() { }
        };
        long[] clock = {600};
        Object chart = new Object();
        try {
            MarketMusic music = new MarketMusic(new SoundSwitch(store), new VoiceActivity(), () -> out,
                    SoundProfile.calm(), () -> clock[0], false);
            if (!all) music.hear(MarketMusic.Part.CANDLE, false);
            Random random = new Random(11);
            List<Candle> candles = new ArrayList<>();
            double price = 26480;
            double first = scatter < 0 ? 0.00006 : scatter;
            for (int i = 0; i < 30; i++) price = candle(candles, price, first, random, i);
            music.follow(chart);
            music.candles(chart, List.copyOf(candles), candles.size(), Duration.ofMinutes(1));
            ByteArrayOutputStream sound = new ByteArrayOutputStream();
            byte[] beat = new byte[4410 * 4];
            int seconds = 150;
            double open = price, high = price, low = price;
            for (int second = 0; second < seconds; second++) {
                double now = scatter < 0 ? (second < 60 ? 0.00006 : 0.0007) : scatter;
                // About forty prices make a minute: the scatter of one price is the minute's divided by the root of 60.
                price *= 1 + random.nextGaussian() * now / Math.sqrt(60);
                high = Math.max(high, price);
                low = Math.min(low, price);
                music.price(chart, price);
                for (int i = 0; i < 10; i++) {
                    music.beat();
                    int read = 0;
                    while (read < beat.length) read += computed.read(beat, read, beat.length - read);
                    sound.write(beat, 0, read);
                }
                clock[0]++;
                if (clock[0] % 60 == 0) {
                    candles.add(new Candle(Instant.ofEpochSecond(clock[0]), BigDecimal.valueOf(open), BigDecimal.valueOf(high),
                            BigDecimal.valueOf(low), BigDecimal.valueOf(price), 0L));
                    open = high = low = price;
                    music.candles(chart, List.copyOf(candles), candles.size(), Duration.ofMinutes(1));
                }
            }
            byte[] bytes = sound.toByteArray();
            AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(bytes), FORMAT, bytes.length / 4),
                    AudioFileFormat.Type.WAVE, file);
        } finally {
            synthesizer.close();
            store.removeNode();
        }
    }

    private static double candle(List<Candle> candles, double price, double scatter, Random random, int index) {
        double close = price * (1 + random.nextGaussian() * scatter);
        double high = Math.max(price, close) * (1 + scatter / 2), low = Math.min(price, close) * (1 - scatter / 2);
        candles.add(new Candle(Instant.ofEpochSecond(60L * index), BigDecimal.valueOf(price), BigDecimal.valueOf(high),
                BigDecimal.valueOf(low), BigDecimal.valueOf(close), 0L));
        return close;
    }
}
