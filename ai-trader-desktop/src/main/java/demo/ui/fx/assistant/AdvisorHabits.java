package demo.ui.fx.assistant;

import java.util.HashMap;
import java.util.Map;
import java.util.prefs.Preferences;

/**
 * How the user deals with each single advisor: whether its new answers are read aloud by themselves, and
 * whether its conversation is shown as text or in person. With one advisor one only talks, with another one
 * reads, so every advisor keeps its own. New answers are read aloud until the user says otherwise.
 */
public final class AdvisorHabits {
    /** The choice of the view before every advisor had its own; where an advisor has none yet, it starts there. */
    private static final String READING = "assistant.reading";
    private static final String ALOUD = "assistant.aloud";

    private final Preferences kept;
    private final Map<String, Boolean> now = new HashMap<>();

    private AdvisorHabits(Preferences kept) {
        this.kept = kept;
    }

    /** Habits that outlast the program. */
    public static AdvisorHabits kept(Preferences preferences) {
        return new AdvisorHabits(preferences);
    }

    /** Habits of this window only, for tests and previews. */
    public static AdvisorHabits passing() {
        return new AdvisorHabits(null);
    }

    /** Whether new answers of this advisor are read aloud by themselves. */
    public boolean aloud(String advisorId) {
        return get(ALOUD, advisorId, true);
    }

    public void setAloud(String advisorId, boolean on) {
        put(ALOUD, advisorId, on);
    }

    /** Whether this advisor's conversation is shown as text. */
    public boolean reading(String advisorId) {
        return get(READING, advisorId, kept != null && kept.getBoolean(READING, false));
    }

    public void setReading(String advisorId, boolean on) {
        put(READING, advisorId, on);
    }

    private boolean get(String what, String advisorId, boolean otherwise) {
        String key = what + "." + advisorId;
        Boolean known = now.get(key);
        if (known != null) return known;
        return kept == null ? otherwise : kept.getBoolean(key, otherwise);
    }

    private void put(String what, String advisorId, boolean on) {
        String key = what + "." + advisorId;
        now.put(key, on);
        if (kept != null) kept.putBoolean(key, on);
    }
}
