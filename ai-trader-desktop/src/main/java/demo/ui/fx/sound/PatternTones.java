package demo.ui.fx.sound;

import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.sound.PatternMotif;

import java.util.Optional;
import java.util.prefs.Preferences;

/**
 * Which sound each family of patterns has. Chosen once for all charts and remembered; a family without a
 * sound is silent, which is how every family starts.
 */
public final class PatternTones {
    private static final PatternTones INSTANCE = new PatternTones(Preferences.userNodeForPackage(PatternTones.class));
    private static final String KEY = "pattern.sound.";
    /** Milliseconds from one note of a formation's motif to the next, and of a candle's accent. */
    public static final int MOTIF_STEP = 170;
    public static final int ACCENT_STEP = 90;

    private final Preferences store;

    public PatternTones(Preferences store) {
        this.store = store;
    }

    /** The application's choice. */
    public static PatternTones get() {
        return INSTANCE;
    }

    /** The sound of a family; empty while it has none. */
    public Optional<IndicatorSound> sound(PatternMotif.Family family) {
        try {
            return IndicatorSound.parse(store.get(KEY + family.name(), ""));
        } catch (RuntimeException failure) {
            return Optional.empty();
        }
    }

    /** Gives a family its sound; null takes it away. */
    public void sound(PatternMotif.Family family, IndicatorSound sound) {
        try {
            if (sound == null) store.remove(KEY + family.name());
            else store.put(KEY + family.name(), sound.id());
        } catch (RuntimeException failure) {
            // Without a preferences store the choice cannot be kept.
        }
    }

    /** Whether any family has a sound. */
    public boolean any() {
        for (PatternMotif.Family family : PatternMotif.Family.values()) if (sound(family).isPresent()) return true;
        return false;
    }

    /** Lets the user hear a family's motif with a sound: as it sounds upwards, then downwards, where it has both. */
    public static void preview(PatternMotif.Family family, IndicatorSound sound) {
        int step = family == PatternMotif.Family.CANDLE ? ACCENT_STEP : MOTIF_STEP;
        if (family != PatternMotif.Family.TOP) {
            IndicatorSounds.get().play(sound, PatternMotif.notes(family, PatternDirection.BULLISH, 80), step);
        }
        if (family != PatternMotif.Family.BOTTOM) {
            IndicatorSounds.get().play(sound, PatternMotif.notes(family, PatternDirection.BEARISH, 80), step);
        }
    }
}
