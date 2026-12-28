package demo.ui.fx.sound;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.prefs.Preferences;

/**
 * The one switch for every sound the application makes by itself: the bell of the clock, and whatever is
 * added later (music, sounds for chart patterns). The small bell in the title bar clock turns it on and off,
 * and the choice is remembered for the next start.
 *
 * <p>A new source of sound does two things: it asks {@link #on()} before it starts to play, and it
 * registers with {@link #onChange} to fall silent at once when the switch goes off (and, if it plays
 * continuously, to resume when it goes on again). Spoken answers of the advisors are a conversation the user
 * started and do not follow this switch.
 */
public final class SoundSwitch {
    private static final String KEY = "sound.on";
    private static final SoundSwitch INSTANCE = new SoundSwitch(Preferences.userNodeForPackage(SoundSwitch.class));

    private final Preferences store;
    private final List<Consumer<Boolean>> listeners = new CopyOnWriteArrayList<>();
    private volatile boolean on;

    /** @param store where the choice is remembered */
    public SoundSwitch(Preferences store) {
        this.store = store;
        boolean stored = true;
        try {
            stored = store.getBoolean(KEY, true);
        } catch (RuntimeException e) {
            // Without a preferences store the application starts with sound.
        }
        on = stored;
    }

    /** The application's switch. */
    public static SoundSwitch get() {
        return INSTANCE;
    }

    /** Whether the application may make sounds. May be asked from any thread. */
    public boolean on() {
        return on;
    }

    /** Turns all sounds on or off, remembers it and tells every source. */
    public void set(boolean on) {
        if (this.on == on) return;
        this.on = on;
        try {
            store.putBoolean(KEY, on);
        } catch (RuntimeException e) {
            // The choice then holds until the application closes.
        }
        for (Consumer<Boolean> listener : listeners) listener.accept(on);
    }

    public void toggle() {
        set(!on);
    }

    /**
     * Tells the listener every time the switch changes, on the thread that changed it (the clock changes it
     * on the JavaFX thread). The returned handle ends the subscription.
     */
    public Runnable onChange(Consumer<Boolean> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
