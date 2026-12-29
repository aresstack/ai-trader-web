package demo.ui.fx.sound;

import com.aresstack.aitrader.analysis.sound.IndicatorSignal;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The indicator sounds without a sound card: what would be sent to the synthesizer is written down instead. */
class IndicatorSoundsTest {
    private final List<String> sent = new CopyOnWriteArrayList<>();

    private final class Recorder implements MidiOut {
        @Override public void program(int channel, int program) {
            sent.add("program " + program);
        }

        @Override public void noteOn(int channel, int pitch, int velocity) {
            sent.add("on " + pitch);
        }

        @Override public void noteOff(int channel, int pitch) {
            sent.add("off " + pitch);
        }

        @Override public void control(int channel, int controller, int value) {
            if (controller == 7) sent.add("volume " + value);
        }

        @Override public void close() {
            sent.add("close");
        }
    }

    @Test void threeNotesUpOrDownAndSilenceWhileTheSoundsAreOff() throws Exception {
        SoundSwitch sounds = new SoundSwitch(Preferences.userRoot().node("aitrader-test-indicator-sounds-" + System.nanoTime()));
        VoiceActivity voices = new VoiceActivity();
        IndicatorSounds player = new IndicatorSounds(sounds, voices, Recorder::new, () -> 40);
        sounds.set(false);
        player.play(IndicatorSound.HARP, IndicatorSignal.Direction.UP);
        Thread.sleep(300);
        assertTrue(sent.isEmpty(), "nothing while the sounds are off at the clock: " + sent);

        sounds.set(true);
        player.play(IndicatorSound.HARP, IndicatorSignal.Direction.UP);
        Thread.sleep(3L * IndicatorSounds.STEP + IndicatorSounds.RING + 400);
        assertEquals(List.of("program 46", "volume 50", "on 72", "on 76", "on 79", "off 72", "off 76", "off 79"), sent,
                "rising, at half the usual loudness, and let go again");

        sent.clear();
        player.play(IndicatorSound.FLUTE, IndicatorSignal.Direction.DOWN);
        Thread.sleep(3L * IndicatorSounds.STEP + 200);
        assertEquals(List.of("program 73", "volume 50", "on 67", "on 63", "on 60"), sent, "falling for the signal downwards");

        // Switching the sounds off at the clock ends it at once.
        sounds.set(false);
        Thread.sleep(200);
        assertEquals("close", sent.getLast());

        // Two motifs never sound at once, and the same pattern seen again stays silent.
        sent.clear();
        sounds.set(true);
        player.motif("adidas|double-top", IndicatorSound.PIANO, new int[] {60, 64}, 50);
        player.motif("adidas|double-top", IndicatorSound.PIANO, new int[] {60, 64}, 50);
        player.motif("adidas|hammer", IndicatorSound.MARIMBA, new int[] {72, 79}, 50);
        Thread.sleep(2L * (50 + IndicatorSounds.RING) + 900);
        assertEquals(List.of("program 0", "volume 50", "on 60", "on 64", "off 60", "off 64",
                "program 12", "volume 50", "on 72", "on 79", "off 72", "off 79"), sent, "one after the other, the repeated one left out");

        sent.clear();
        Runnable done = voices.beginListening();
        player.play(IndicatorSound.HARP, IndicatorSignal.Direction.UP);
        Thread.sleep(300);
        assertTrue(sent.isEmpty(), "silent while the microphone is open: " + sent);
        done.run();
    }
}
