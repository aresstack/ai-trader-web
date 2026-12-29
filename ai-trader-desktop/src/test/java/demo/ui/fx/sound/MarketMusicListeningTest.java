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
        render(new File(folder, "ruhig-alles.wav"), 0.00006, true);
        render(new File(folder, "bewegt-alles.wav"), 0.0006, true);
        render(new File(folder, "erst-ruhig-dann-bewegt-alles.wav"), -1, true);
        render(new File(folder, "bewegt-nur-melodie.wav"), 0.0006, false);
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
            if (!all) {
                music.hear(MarketMusic.Part.BACKGROUND, false);
                music.hear(MarketMusic.Part.CANDLE, false);
            }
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
