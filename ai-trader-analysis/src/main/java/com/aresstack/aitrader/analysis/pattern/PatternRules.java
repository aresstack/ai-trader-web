package com.aresstack.aitrader.analysis.pattern;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The tolerances the application recognises patterns with. There is one set for everything: a pattern in
 * the chart, a hit in a search, an alarm and the measured track record have to mean the same shape. The
 * user changes it in the settings; whoever shows or stores patterns listens and looks again.
 */
public final class PatternRules {
    private static final Logger LOG = Logger.getLogger(PatternRules.class.getName());
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile PatternSettings inForce = PatternSettings.defaults();

    private PatternRules() {
    }

    public static PatternSettings inForce() {
        return inForce;
    }

    /** From now on these hold. Tells the listeners when something has changed by it. */
    public static void use(PatternSettings settings) {
        Objects.requireNonNull(settings, "settings");
        synchronized (PatternRules.class) {
            if (settings.equals(inForce)) return;
            inForce = settings;
        }
        for (Runnable listener : LISTENERS) {
            try {
                listener.run();
            } catch (RuntimeException failure) {
                // One window that cannot follow must not keep the others from it.
                LOG.log(Level.WARNING, "Ein Fenster konnte die geänderten Toleranzen der Muster nicht übernehmen.", failure);
            }
        }
    }

    /**
     * Calls the listener after every change, on the thread that made it.
     *
     * @return ends it
     */
    public static Runnable observe(Runnable listener) {
        LISTENERS.add(listener);
        return () -> LISTENERS.remove(listener);
    }
}
