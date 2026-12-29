package demo.ui.fx.sound;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/**
 * Where the application's own sounds (the bell of the clock, the market music) leave the computer: 16 bit
 * samples, little endian, played in the order they are written.
 *
 * <p>On Windows this is the device Windows itself plays through by default, reached the way the advisors'
 * voice reaches it ({@code winmm}). Java Sound is not used there: on Angelo's computer its lines opened
 * without an error and played into a device nobody listens to ("Steam Streaming Speakers") while Windows'
 * default was the Sound Blaster (looked up in the running program, 29.12.2026). Elsewhere, and where
 * {@code winmm} refuses, Java Sound's default line is used.
 */
public interface SoundOutput extends AutoCloseable {
    System.Logger LOG = System.getLogger("demo.ui.fx.sound");

    /** Plays these samples after the ones written before; waits while the output has enough to play. */
    void write(byte[] samples, int offset, int length);

    /** Throws away what has not been played yet. */
    void silence();

    /** Lets the written samples play to their end. */
    void drain();

    /** In words for the log: which way the sound takes. */
    String name();

    @Override
    void close();

    /**
     * @throws IllegalStateException when the computer has no sound output
     */
    static SoundOutput open(float sampleRate, int channels) {
        String device = SoundDevice.get().chosen();
        if (WaveOut.onWindows()) {
            try {
                return new WaveOut(sampleRate, channels, device);
            } catch (RuntimeException | LinkageError failure) {
                LOG.log(System.Logger.Level.WARNING,
                        "Sound: Windows'' sound output could not be opened ({0}), trying Java Sound", failure.toString());
            }
        }
        return new JavaLine(sampleRate, channels, device);
    }

    /** A line of Java Sound: the chosen device's, or the default one. */
    final class JavaLine implements SoundOutput {
        private final SourceDataLine line;
        private final String name;

        JavaLine(float sampleRate, int channels, String device) {
            AudioFormat format = new AudioFormat(sampleRate, 16, channels, true, false);
            javax.sound.sampled.Mixer.Info chosen = null;
            if (device != null && !device.isEmpty()) {
                for (javax.sound.sampled.Mixer.Info info : AudioSystem.getMixerInfo()) {
                    if (device.equals(info.getName())) chosen = info;
                }
            }
            SourceDataLine opened = null;
            String way = null;
            if (chosen != null) {
                try {
                    opened = AudioSystem.getSourceDataLine(format, chosen);
                    opened.open(format, (int) (sampleRate / 5) * 2 * channels);
                    way = "Java Sound, \"" + device + "\"";
                } catch (Exception failure) {
                    opened = null;
                }
            }
            if (opened == null) {
                try {
                    opened = AudioSystem.getSourceDataLine(format);
                    opened.open(format, (int) (sampleRate / 5) * 2 * channels);
                } catch (Exception failure) {
                    throw new IllegalStateException("Keine Tonausgabe: " + failure.getMessage(), failure);
                }
                String mixer;
                try {
                    mixer = AudioSystem.getMixer(null).getMixerInfo().getName();
                } catch (RuntimeException unknown) {
                    mixer = "unknown";
                }
                way = "Java Sound, default output \"" + mixer + "\""
                        + (device == null || device.isEmpty() ? "" : ", because \"" + device + "\" is not usable");
            }
            line = opened;
            line.start();
            name = way;
        }

        @Override
        public void write(byte[] samples, int offset, int length) {
            line.write(samples, offset, length);
        }

        @Override
        public void silence() {
            line.flush();
        }

        @Override
        public void drain() {
            line.drain();
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void close() {
            try {
                line.stop();
                line.close();
            } catch (RuntimeException alreadyGone) {
                // Nothing left to close.
            }
        }
    }
}
