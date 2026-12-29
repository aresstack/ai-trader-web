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
 * Plays WAV data on the Windows default output device, or on the one named by {@link #DEVICE_PROPERTY}, and
 * returns when it has been played.
 *
 * <p>Through Windows' own {@code PlaySound}, not through Java Sound: on a Sound Blaster AE-7 switched to its
 * loudspeaker output, Java Sound's DirectSound lines either refused every format or played into nothing without an
 * error, while everything played through Windows itself was audible (measured over the card's loopback input,
 * 24.12.2026). Java Sound is only the fallback where {@code PlaySound} is not available or fails.
 */
final class Loudspeaker {
    private static final int SND_SYNC = 0x0000;
    private static final int SND_ASYNC = 0x0001;
    /** Waited after the computed end of a sound, for the moment Windows takes to begin playing it. */
    private static final int TAIL_MILLIS = 40;
    private static final java.util.logging.Logger LOG = java.util.logging.Logger.getLogger(Loudspeaker.class.getName());
    private static final int SND_NODEFAULT = 0x0002;
    private static final int SND_MEMORY = 0x0004;

    interface WinMM extends StdCallLibrary {
        boolean PlaySoundW(Pointer sound, Pointer module, int flags);

        int waveOutGetNumDevs();

        int waveOutGetDevCapsW(Pointer device, Pointer caps, int size);

        int waveOutOpen(com.sun.jna.ptr.PointerByReference handle, int device, Pointer format, Pointer callback,
                        Pointer instance, int flags);

        int waveOutPrepareHeader(Pointer handle, Pointer header, int size);

        int waveOutUnprepareHeader(Pointer handle, Pointer header, int size);

        int waveOutWrite(Pointer handle, Pointer header, int size);

        int waveOutReset(Pointer handle);

        int waveOutClose(Pointer handle);
    }

    /**
     * The system property that names the output device the user chose, e.g. "Lautsprecher (Sound Blaster AE-7)";
     * read at every sound, so a change is heard with the next sentence. Empty, or a device that is not there:
     * the Windows default device.
     */
    static final String DEVICE_PROPERTY = "hermes.output.device";
    private static final int WHDR_DONE = 0x1;
    private static final int POINTER = Native.POINTER_SIZE;
    private static final int HEADER_FLAGS = 2 * POINTER + 8;
    private static final int HEADER_SIZE = 4 * POINTER + 16;
    /** The chosen device that is playing now, for {@link #stop}. */
    private static Pointer device;
    /** The device name that was last told to be missing, so the log says it once and not at every sentence. */
    private static volatile String missing = "";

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

    /** The sound Windows is playing from; it has to stay in memory until Windows has been given another or none. */
    private static com.sun.jna.Memory held;
    private static final Object WINDOWS = new Object();

    static void play(byte[] wav) throws Exception {
        int stops = STOPS.get();
        String chosen = System.getProperty(DEVICE_PROPERTY, "").strip();
        if (WINMM != null && !chosen.isEmpty() && playOnDevice(wav, stops, chosen)) return;
        if (STOPS.get() != stops) return;
        if (WINMM != null && playThroughWindows(wav, stops)) return;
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
     * Windows plays the sound by itself ({@code SND_ASYNC}) and this thread waits for as long as the sound is,
     * so that {@link #stop} can end the waiting at once and silence Windows the way its documentation names for
     * exactly this case. Played with {@code SND_SYNC}, whether another thread can stop the sound is not
     * documented; on the first real conversation the voice could not be interrupted.
     *
     * @return false when Windows refused the sound
     */
    private static boolean playThroughWindows(byte[] wav, int stops) throws InterruptedException {
        long millis = millis(wav);
        com.sun.jna.Memory sound = new com.sun.jna.Memory(wav.length);
        sound.write(0, wav, 0, wav.length);
        synchronized (WINDOWS) {
            if (STOPS.get() != stops) return true;
            boolean started = WINMM.PlaySoundW(sound, null,
                    SND_MEMORY | SND_NODEFAULT | (millis < 0 ? SND_SYNC : SND_ASYNC));
            // The sound before this one is over now: Windows ended it when it took the new one.
            held = started && millis >= 0 ? sound : null;
            if (!started || millis < 0) return started;
        }
        long end = System.nanoTime() + (millis + TAIL_MILLIS) * 1_000_000L;
        for (long left; STOPS.get() == stops && (left = end - System.nanoTime()) > 0; ) {
            Thread.sleep(Math.min(10, Math.max(1, left / 1_000_000L)));
        }
        return true;
    }

    /**
     * Plays on the device the user chose instead of the default one, through Windows' wave output, which unlike
     * {@code PlaySound} takes a device. Returns when the sound is over or {@link #stop} was called.
     *
     * @return false when the device is not there or refused the sound: the default device plays it then
     */
    private static boolean playOnDevice(byte[] wav, int stops, String chosen) throws InterruptedException {
        long millis = millis(wav);
        if (millis < 0) return false;
        int length = wav.length - 44;
        if (length <= 0) return true;
        Pointer handle;
        com.sun.jna.Memory data = new com.sun.jna.Memory(length);
        com.sun.jna.Memory header = new com.sun.jna.Memory(HEADER_SIZE);
        try {
            int index = indexOf(devices(), chosen);
            if (index < 0) {
                if (!chosen.equals(missing)) LOG.warning("Ausgabegerät „" + chosen + "“ gibt es gerade nicht, es spielt das Standardgerät");
                missing = chosen;
                return false;
            }
            missing = "";
            com.sun.jna.Memory format = new com.sun.jna.Memory(18);
            format.write(0, wav, 20, 16);
            format.setShort(16, (short) 0);
            data.write(0, wav, 44, length);
            header.clear();
            header.setPointer(0, data);
            header.setInt(POINTER, length);
            synchronized (WINDOWS) {
                if (STOPS.get() != stops) return true;
                com.sun.jna.ptr.PointerByReference opened = new com.sun.jna.ptr.PointerByReference();
                int result = WINMM.waveOutOpen(opened, index, format, null, null, 0);
                if (result != 0) {
                    LOG.warning("Ausgabegerät „" + chosen + "“ nahm den Ton nicht an (waveOutOpen " + result + ")");
                    return false;
                }
                handle = opened.getValue();
                result = WINMM.waveOutPrepareHeader(handle, header, HEADER_SIZE);
                if (result == 0) result = WINMM.waveOutWrite(handle, header, HEADER_SIZE);
                if (result != 0) {
                    WINMM.waveOutReset(handle);
                    WINMM.waveOutUnprepareHeader(handle, header, HEADER_SIZE);
                    WINMM.waveOutClose(handle);
                    LOG.warning("Ausgabegerät „" + chosen + "“ nahm den Ton nicht an (Fehler " + result + ")");
                    return false;
                }
                device = handle;
            }
        } catch (RuntimeException | LinkageError unavailable) {
            LOG.warning("Ausgabegerät „" + chosen + "“ ließ sich nicht ansprechen: " + unavailable);
            return false;
        }
        try {
            // Over when Windows says so; the clock only ends the waiting on a device that never does.
            long end = System.nanoTime() + (millis + 2_000) * 1_000_000L;
            while (STOPS.get() == stops && (header.getInt(HEADER_FLAGS) & WHDR_DONE) == 0 && System.nanoTime() < end) {
                Thread.sleep(5);
            }
        } finally {
            synchronized (WINDOWS) {
                device = null;
                WINMM.waveOutReset(handle);
                WINMM.waveOutUnprepareHeader(handle, header, HEADER_SIZE);
                WINMM.waveOutClose(handle);
            }
        }
        return true;
    }

    /** The names of the output devices as Windows' wave output knows them, cut by Windows to 31 letters. */
    static java.util.List<String> devices() {
        java.util.List<String> names = new java.util.ArrayList<>();
        if (WINMM == null) return names;
        int count = WINMM.waveOutGetNumDevs();
        for (int i = 0; i < count; i++) {
            com.sun.jna.Memory caps = new com.sun.jna.Memory(84);
            caps.clear();
            names.add(WINMM.waveOutGetDevCapsW(Pointer.createConstant(i), caps, 84) == 0 ? caps.getWideString(8) : "");
        }
        return names;
    }

    /**
     * @param names  device names, possibly cut to 31 letters
     * @param chosen the full name the user chose
     * @return the device the chosen name begins with, the longest such name first; -1 when there is none
     */
    static int indexOf(java.util.List<String> names, String chosen) {
        int found = -1;
        String wanted = chosen.strip().toLowerCase(java.util.Locale.ROOT);
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i).strip().toLowerCase(java.util.Locale.ROOT);
            if (name.isEmpty() || !wanted.startsWith(name)) continue;
            if (found < 0 || name.length() > names.get(found).strip().length()) found = i;
        }
        return found;
    }

    /** How long a 16-bit PCM WAV with the usual header of 44 bytes plays; -1 when that cannot be told. */
    static long millis(byte[] wav) {
        if (wav.length < 44 || wav[0] != 'R' || wav[8] != 'W') return -1;
        long bytesPerSecond = (wav[28] & 0xffL) | (wav[29] & 0xffL) << 8 | (wav[30] & 0xffL) << 16 | (wav[31] & 0xffL) << 24;
        return bytesPerSecond <= 0 ? -1 : (wav.length - 44) * 1000L / bytesPerSecond;
    }

    /**
     * Falls silent in the middle of the sound: the {@link #play} that is running on another thread returns at
     * once, and Windows is asked for no sound at all, which ends the one it is playing.
     */
    static void stop() {
        STOPS.incrementAndGet();
        if (WINMM != null) {
            long asked = System.nanoTime();
            try {
                synchronized (WINDOWS) {
                    WINMM.PlaySoundW(null, null, 0);
                    held = null;
                    if (device != null) WINMM.waveOutReset(device);
                }
            } catch (RuntimeException | LinkageError unavailable) {
                // The sound then plays to its end; nothing after it is played.
                LOG.warning("Lautsprecher ließ sich nicht stoppen: " + unavailable);
            }
            LOG.info("Lautsprecher gestoppt, Windows brauchte dafür "
                    + (System.nanoTime() - asked) / 1_000_000 + " ms");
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
