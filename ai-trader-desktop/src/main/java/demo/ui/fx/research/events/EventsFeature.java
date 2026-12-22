package demo.ui.fx.research.events;

import demo.ui.fx.research.ResearchSetup;

/**
 * Entry point of the feature "S8: Ereigniskalender mit Berichtsterminen". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels and briefing sections through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 */
public final class EventsFeature {
    private EventsFeature() {
    }

    public static void install(ResearchSetup setup) {
        // nothing installed yet
    }
}
