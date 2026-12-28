package demo.ui.fx.header;

import java.util.logging.Level;
import java.util.logging.Logger;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.LineEvent;
import javax.sound.sampled.LineUnavailableException;

/**
 * One stroke of a church bell, computed here instead of played from a recording: the partials of a cast bell
 * (hum, prime, minor third, fifth, octave and the higher ones) each fade at their own pace, the high ones
 * first, which is what makes the stroke sound like bronze rather than like a beep.
 */
public final class BellSound {
    private static final Logger LOG = Logger.getLogger(BellSound.class.getName());
    static final float SAMPLE_RATE = 44_100f;
    private static final double SECONDS = 6.0;
    /** The prime of the bell, a g below middle c. */
    private static final double PRIME_HZ = 196.0;
    /** Frequency relative to the prime, loudness, and the seconds after which the partial has faded to 1/e. */
    private static final double[][] PARTIALS = {
            {0.5, 0.55, 3.2},
            {1.0, 1.00, 2.2},
            {1.2, 0.70, 1.5},
            {1.5, 0.35, 1.1},
            {2.0, 0.80, 0.9},
            {2.5, 0.30, 0.6},
            {3.0, 0.35, 0.45},
            {4.0, 0.25, 0.3},
            {5.33, 0.15, 0.2},
    };
    private static final double PEAK = 0.45;

    private static byte[] stroke;
    private static Clip ringing;

    private BellSound() {
    }

    /** The stroke as 16 bit mono samples, little endian. */
    static synchronized byte[] samples() {
        if (stroke != null) return stroke;
        int count = (int) (SECONDS * SAMPLE_RATE);
        double[] wave = new double[count];
        double loudest = 0;
        for (int i = 0; i < count; i++) {
            double t = i / SAMPLE_RATE;
            double value = 0;
            for (double[] partial : PARTIALS) {
                value += partial[1] * Math.exp(-t / partial[2]) * Math.sin(2 * Math.PI * PRIME_HZ * partial[0] * t);
            }
            // The clapper needs a few milliseconds to set the bell going, and the end must not click.
            double attack = Math.min(1.0, t / 0.004);
            double release = Math.min(1.0, (SECONDS - t) / 0.3);
            wave[i] = value * attack * release;
            loudest = Math.max(loudest, Math.abs(wave[i]));
        }
        byte[] bytes = new byte[count * 2];
        for (int i = 0; i < count; i++) {
            int sample = (int) Math.round(wave[i] / loudest * PEAK * Short.MAX_VALUE);
            bytes[2 * i] = (byte) sample;
            bytes[2 * i + 1] = (byte) (sample >> 8);
        }
        stroke = bytes;
        return bytes;
    }

    /** Strikes the bell once. Returns at once; a computer without sound output stays silent. */
    public static void strike() {
        Thread thread = new Thread(BellSound::play, "bell");
        thread.setDaemon(true);
        thread.start();
    }

    /** Cuts off a stroke that is still sounding. */
    public static void silence() {
        Clip clip;
        synchronized (BellSound.class) {
            clip = ringing;
            ringing = null;
        }
        if (clip != null) {
            try {
                clip.stop();
            } catch (RuntimeException e) {
                LOG.log(Level.FINE, "The bell could not be stopped", e);
            }
        }
    }

    private static void play() {
        try {
            byte[] bytes = samples();
            Clip clip = AudioSystem.getClip();
            clip.addLineListener(event -> {
                if (event.getType() == LineEvent.Type.STOP) {
                    clip.close();
                    synchronized (BellSound.class) {
                        if (ringing == clip) ringing = null;
                    }
                }
            });
            clip.open(new AudioFormat(SAMPLE_RATE, 16, 1, true, false), bytes, 0, bytes.length);
            synchronized (BellSound.class) {
                ringing = clip;
            }
            clip.start();
        } catch (LineUnavailableException | RuntimeException e) {
            LOG.log(Level.FINE, "No sound output for the bell", e);
        }
    }
}
