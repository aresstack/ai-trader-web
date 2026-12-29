package com.aresstack.hermes.speech;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.win32.StdCallLibrary;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Plays WAV data on the Windows default output device and returns when it has been played.
 *
 * <p>Through Windows' own {@code PlaySound}, not through Java Sound: on a Sound Blaster AE-7 switched to its
 * loudspeaker output, Java Sound's DirectSound lines either refused every format or played into nothing without an
 * error, while everything played through Windows itself was audible (measured over the card's loopback input,
 * 24.12.2026). Java Sound is only the fallback where {@code PlaySound} is not available or fails.
 */
final class Loudspeaker {
    private static final int SND_SYNC = 0x0000;
    private static final int SND_NODEFAULT = 0x0002;
    private static final int SND_MEMORY = 0x0004;

    interface WinMM extends StdCallLibrary {
        boolean PlaySoundW(byte[] sound, Pointer module, int flags);
    }

    private static final WinMM WINMM = load();

    private Loudspeaker() {
    }

    private static WinMM load() {
        try {
            return System.getProperty("os.name", "").startsWith("Windows") ? Native.load("winmm", WinMM.class) : null;
        } catch (LinkageError unavailable) {
            return null;
        }
    }

    /** How often {@link #stop} was called; whoever plays several sounds in a row ends when it has changed. */
    private static final java.util.concurrent.atomic.AtomicInteger STOPS = new java.util.concurrent.atomic.AtomicInteger();
    /** The Java Sound line that is playing, when Windows' own way is not available. */
    private static volatile SourceDataLine playing;

    static void play(byte[] wav) throws Exception {
        int stops = STOPS.get();
        if (WINMM != null && WINMM.PlaySoundW(wav, null, SND_MEMORY | SND_SYNC | SND_NODEFAULT)) return;
        if (STOPS.get() != stops) return; // stopped, not failed: nothing to play another way
        try (AudioInputStream audio = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav))) {
            AudioFormat format = audio.getFormat();
            try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
                line.open(format);
                line.start();
                playing = line;
                byte[] buffer = new byte[8192];
                for (int read; STOPS.get() == stops && (read = audio.read(buffer)) > 0; ) line.write(buffer, 0, read);
                if (STOPS.get() == stops) line.drain();
            } finally {
                playing = null;
            }
        }
    }

    /**
     * Falls silent in the middle of the sound: the {@link #play} that is running on another thread returns at
     * once. Without a flag that lets a running sound finish, {@code PlaySound} stops whatever this process is
     * playing, so asking it for no sound at all is how Windows is told to be quiet.
     */
    static void stop() {
        STOPS.incrementAndGet();
        if (WINMM != null) {
            try {
                WINMM.PlaySoundW(null, null, 0);
            } catch (RuntimeException | LinkageError unavailable) {
                // The sound then plays to its end; nothing after it is played.
            }
        }
        SourceDataLine line = playing;
        if (line != null) {
            try {
                line.stop();
                line.flush();
            } catch (RuntimeException closed) {
                // It has just ended by itself.
            }
        }
    }

    /** See {@link #stop}: an utterance remembers this when it begins and is over once it has changed. */
    static int stops() {
        return STOPS.get();
    }

    /** The average level speech is raised to: about -12 dB below full scale, as loud as speech on the radio. */
    static final double TARGET_LEVEL = 0.25;

    /**
     * The same 16-bit WAV made as loud as it can be without distorting. The Piper voices come out of the model far
     * below full scale (the user: "viel zu leise"), and raising only the loudest sample to the limit changes little,
     * because a few short peaks stand far above the rest of the speech. So the average level is raised to
     * {@link #TARGET_LEVEL} and the peaks that would then exceed full scale are rounded off softly instead of cut:
     * above full scale there is nothing a sound card could play, a hard cut there is what makes speech rattle.
     * Near silence is raised at most twentyfold, so it does not become noise.
     */
    static byte[] loud(byte[] wav) {
        int samples = (wav.length - 44) / 2;
        if (samples <= 0) return wav;
        double energy = 0;
        for (int i = 0; i < samples; i++) {
            double value = sample(wav, i) / 32768.0;
            energy += value * value;
        }
        double level = Math.sqrt(energy / samples);
        if (level <= 0) return wav;
        double gain = Math.min(20.0, TARGET_LEVEL / level);
        if (gain <= 1.05) return wav;
        byte[] result = wav.clone();
        for (int i = 0; i < samples; i++) {
            int value = (int) Math.round(soft(sample(wav, i) / 32768.0 * gain) * 32767);
            result[44 + 2 * i] = (byte) value;
            result[45 + 2 * i] = (byte) (value >> 8);
        }
        return result;
    }

    /** Unchanged up to half of full scale, then bent so that it approaches full scale without ever reaching it. */
    static double soft(double value) {
        double size = Math.abs(value);
        if (size <= 0.5) return value;
        return Math.signum(value) * (0.5 + 0.5 * Math.tanh((size - 0.5) / 0.5));
    }

    private static short sample(byte[] wav, int index) {
        return (short) ((wav[44 + 2 * index] & 0xff) | (wav[45 + 2 * index] << 8));
    }

    /** A short tone that tells the user the microphone is open now. */
    static void cue() {
        try {
            play(tone(880, 140));
        } catch (Exception noLoudspeaker) {
            // Listening works without the tone.
        }
    }

    /** A sine tone as 16-bit mono WAV at 22.05 kHz, faded in and out so it does not click. */
    static byte[] tone(int hertz, int millis) {
        int rate = 22050, samples = rate * millis / 1000;
        ByteBuffer wav = ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN);
        wav.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(36 + samples * 2);
        wav.put(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '}).putInt(16);
        wav.putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2);
        wav.putShort((short) 2).putShort((short) 16);
        wav.put(new byte[]{'d', 'a', 't', 'a'}).putInt(samples * 2);
        for (int i = 0; i < samples; i++) {
            double fade = Math.min(1.0, Math.min(i, samples - i) / (rate * 0.01));
            wav.putShort((short) (Math.sin(2 * Math.PI * hertz * i / rate) * 14000 * fade));
        }
        return wav.array();
    }
}
