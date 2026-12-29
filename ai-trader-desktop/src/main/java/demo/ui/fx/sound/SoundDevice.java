package demo.ui.fx.sound;

import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Line;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import java.util.prefs.Preferences;

/**
 * The device the application plays its sounds on: the one the computer uses by default, or one the user chose
 * in the settings. The choice is remembered by the device's name and holds at once for everything that plays
 * through {@link SoundOutput}. While the chosen device is not there (unplugged, switched off), the default
 * device plays, and {@link #missing()} says so.
 *
 * <p>The advisors' voice is played by the speech library; it is told the choice through the system property
 * {@value #VOICE_PROPERTY}.
 */
public final class SoundDevice {
    /** Read by the speech library before it plays; empty for the default device. */
    public static final String VOICE_PROPERTY = "hermes.output.device";
    private static final String KEY = "sound.device";
    private static final SoundDevice INSTANCE =
            new SoundDevice(Preferences.userNodeForPackage(SoundDevice.class), SoundDevice::present);

    private final Preferences store;
    private final Supplier<List<String>> devices;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile String chosen;

    /**
     * @param store   where the choice is remembered
     * @param devices the names of the devices that are there now
     */
    public SoundDevice(Preferences store, Supplier<List<String>> devices) {
        this.store = store;
        this.devices = devices;
        String stored = "";
        try {
            stored = store.get(KEY, "");
        } catch (RuntimeException e) {
            // Without a preferences store the default device plays.
        }
        chosen = stored;
        tellVoice();
    }

    /** The application's setting. */
    public static SoundDevice get() {
        return INSTANCE;
    }

    /** The name of the chosen device; empty for the computer's default device. */
    public String chosen() {
        return chosen;
    }

    /** The names of the devices that are there now, without the default entry. */
    public List<String> available() {
        try {
            return List.copyOf(devices.get());
        } catch (RuntimeException | LinkageError failure) {
            return List.of();
        }
    }

    /** Whether a device is chosen that is not there now, so that the default device plays instead. */
    public boolean missing() {
        String name = chosen;
        return !name.isEmpty() && !available().contains(name);
    }

    /** Chooses a device by name (empty or null: the default device), remembers it and tells every player. */
    public void choose(String name) {
        String next = name == null ? "" : name;
        if (next.equals(chosen)) return;
        chosen = next;
        try {
            store.put(KEY, next);
        } catch (RuntimeException e) {
            // The choice then holds until the application closes.
        }
        tellVoice();
        for (Runnable listener : listeners) listener.run();
    }

    /** Tells the listener when another device is chosen, on the thread that chose. */
    public Runnable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void tellVoice() {
        try {
            if (this != INSTANCE && INSTANCE != null) return; // a setting made for a test does not steer the voice
            System.setProperty(VOICE_PROPERTY, chosen);
        } catch (RuntimeException e) {
            // The voice then keeps the default device.
        }
    }

    /** The playback devices of this computer, by the names the system shows. */
    private static List<String> present() {
        if (WaveOut.onWindows()) return WaveOut.devices(javaNames());
        return javaNames();
    }

    /** The playback devices Java Sound knows, without its own entry for the default device. */
    static List<String> javaNames() {
        List<String> names = new ArrayList<>();
        Line.Info playback = new Line.Info(SourceDataLine.class);
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            try {
                if (!AudioSystem.getMixer(info).isLineSupported(playback)) continue;
            } catch (RuntimeException unusable) {
                continue;
            }
            String name = info.getName();
            if (name != null && !name.isBlank() && !names.contains(name)) names.add(name);
        }
        return names;
    }
}
