package demo.ui.fx.sound;

import com.aresstack.aitrader.analysis.sound.LongTermCharacter;

import java.util.EnumMap;
import java.util.Map;
import java.util.prefs.Preferences;

/**
 * Which instrument stands for which long-term course of a share. One choice for everything that lets the
 * long-term course be heard, the running music as well as the fingerprint; the user can change it, and it is
 * remembered.
 */
public final class CharacterInstruments {
    private static final String KEY = "music.instrument.";
    private static final CharacterInstruments INSTANCE = new CharacterInstruments(store());

    private final Preferences store;
    private final Map<LongTermCharacter.Kind, MelodyInstrument> chosen = new EnumMap<>(LongTermCharacter.Kind.class);

    /** @param store where the choice is kept; null keeps it until the application closes */
    public CharacterInstruments(Preferences store) {
        this.store = store;
        for (LongTermCharacter.Kind kind : LongTermCharacter.Kind.values()) {
            MelodyInstrument instrument = usual(kind);
            try {
                if (store != null) instrument = MelodyInstrument.valueOf(store.get(KEY + kind.name(), instrument.name()));
            } catch (RuntimeException e) {
                // An unknown name or no store: the usual instrument.
            }
            chosen.put(kind, instrument);
        }
    }

    /** The application's choice. */
    public static CharacterInstruments get() {
        return INSTANCE;
    }

    /**
     * The instrument unless the user chose another: the electric piano the music always had for a steady rise
     * and for a course that says nothing clear, glassy for a steep rise, dark and bowed for a decay, plucked
     * for a course that swings to and fro.
     */
    public static MelodyInstrument usual(LongTermCharacter.Kind kind) {
        return switch (kind) {
            case STEEP_RISE -> MelodyInstrument.VIBRAPHONE;
            case DECAY -> MelodyInstrument.CELLO;
            case PENDULUM -> MelodyInstrument.GUITAR;
            default -> MelodyInstrument.E_PIANO;
        };
    }

    /** The instrument for this course. */
    public synchronized MelodyInstrument of(LongTermCharacter.Kind kind) {
        return chosen.get(kind);
    }

    /** Chooses the instrument for this course; holds at once and is remembered for the next start. */
    public synchronized void choose(LongTermCharacter.Kind kind, MelodyInstrument instrument) {
        chosen.put(kind, instrument);
        try {
            if (store != null) store.put(KEY + kind.name(), instrument.name());
        } catch (RuntimeException e) {
            // The choice then holds until the application closes.
        }
    }

    private static Preferences store() {
        try {
            return Preferences.userNodeForPackage(MarketMusic.class);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
